(ns coeditor.ws.server
  (:require [org.httpkit.server :as http]
            [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.ws.registry :as registry]
            [coeditor.ws.router :as router]
            [coeditor.ws.events :as events]
            [coeditor.realtime.state :as state]
            [coeditor.util.ids :as ids]))
(defn- send! [channel message] (http/send! channel (json/generate-string message)))
(defn- handle-message [channel connection-id raw]
  (try
    (let [message (json/parse-string raw true)
            _ (log/info "WS IN:" connection-id
                        (select-keys message [:type :request_id]))
            response (router/dispatch connection-id message)]
        (when response
          (log/info "WS OUT:" connection-id
                    (select-keys response [:type :request_id :status]))
          (send! channel response)))
    (catch Exception e
      (log/warn e "Ошибка разбора/обработки WebSocket сообщения" connection-id)
      (send! channel {:type "response" :request_id nil :status "error"
                      :error {:code "invalid_message" :message "Некорректное сообщение"}}))))
(defn ws-handler [request]
  (http/as-channel request
    {:on-open (fn [channel]
                (let [connection-id (ids/new-connection-id)]
                  (registry/register-connection! connection-id channel)
                  (send! channel {:type "connection.established"
                                  :payload {:connection_id connection-id}})
                  (log/info "WebSocket подключён:" connection-id)))
     :on-receive (fn [channel raw]
                   (when-let [cid (->> (:connections @registry/state)
                                       (filter (fn [[_ v]] (identical? (:channel v) channel)))
                                       ffirst)]
                     (handle-message channel cid raw)))
     :on-close (fn [channel status]
                 (when-let [cid (->> (:connections @registry/state)
                                     (filter (fn [[_ v]] (identical? (:channel v) channel)))
                                     ffirst)]
                   (let [info (registry/unregister-connection! cid)]
                     (when-let [document-id (:document-id info)]
                       (when-let [nickname (:nickname info)]
                         (try
                           (state/remove-participant! document-id nickname)
                           (events/presence! document-id "presence.leave"
                                             {:document_id document-id :nickname nickname})
                           (catch Exception e (log/warn e "Ошибка удаления участника"))))))
                   (log/info "WebSocket отключён:" cid "status" status)))}))
(defn start! [port]
  (log/info "Запуск WebSocket сервера на порту" port)
  (http/run-server ws-handler {:port port}))
