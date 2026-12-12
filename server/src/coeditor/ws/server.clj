(ns coeditor.ws.server
  (:require [org.httpkit.server :as http]
            [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.ws.registry :as registry]
            [coeditor.util.ids :as ids]
            [coeditor.ws.router :as router]))

(defn- send! [channel msg]
  (http/send! channel (json/generate-string msg)))

(defn- handle-message [channel connection-id text]
  (let [msg (try (json/parse-string text true)
                 (catch Exception e
                   (log/warn "Невалидный JSON от" connection-id)
                   nil))]
    (when msg
      (let [response (try
                       (router/dispatch connection-id msg)
                       (catch clojure.lang.ExceptionInfo e
                         (let [data (ex-data e)
                               code (if (:error-code data)
                                      (name (:error-code data))
                                      (.getMessage e))]
                           {:type "response"
                            :request_id (:request_id msg)
                            :status "error"
                            :error {:code code
                                    :message (.getMessage e)}}))
                       (catch Exception e
                         (log/error e "Ошибка обработки сообщения от" connection-id)
                         {:type "response"
                          :request_id (:request_id msg)
                          :status "error"
                          :error {:code "internal_error"
                                  :message "Внутренняя ошибка сервера"}}))]
        (when response
          (send! channel response))))))

(defn ws-handler [req]
  (http/as-channel req
                   {:on-open (fn [channel]
                               (let [connection-id (ids/new-connection-id)
                                     user-id (ids/new-user-id)]
                                 (registry/register-connection! connection-id channel user-id)
                                 (send! channel {:type "connection.established"
                                                 :payload {:user_id user-id
                                                           :connection_id connection-id}})
                                 (log/info "Клиент подключился:" connection-id user-id)))
                    :on-receive (fn [channel text]
                                  ;; Найти connection-id по channel — нужно хранить обратный маппинг
                                  ;; Пока для простоты: connection-id генерируется при on-open и
                                  ;; передаётся в реестр; но on-receive получает только channel.
                                  ;; Решение: хранить channel в реестре по connection-id, и искать.
                                  ;; Проще: использовать (http/websocket? ...), но нужен маппинг.
                                  ;; Для простоты: ищем в реестре connection по channel.
                                  (let [cid (->> @registry/state
                                                 :connections
                                                 (filter (fn [[_ v]] (= (:channel v) channel)))
                                                 ffirst)]
                                    (when cid
                                      (handle-message channel cid text))))
                    :on-close (fn [channel status]
                                (let [cid (->> @registry/state
                                               :connections
                                               (filter (fn [[_ v]] (= (:channel v) channel)))
                                               ffirst)]
                                  (when cid
                                    (registry/unregister-connection! cid))))}))

(defn start! [port]
  (log/info "Запуск WebSocket-сервера на порту" port)
  (http/run-server ws-handler {:port port}))