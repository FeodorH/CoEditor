(ns coeditor.transport.bot
  "Клиент к боту. Бот выполняет анализ операций, автослияние независимых
   и возвращает конфликтные группы (unresolved)."
  (:require [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.util.ids :as ids]))

(defn call-bot!
  "Синхронно вызывает бота. Возвращает :result при status=ok,
   бросает ex-info при status=error или ошибке связи."
  [conn request]
  (let [request-id (ids/new-request-id)
        payload (assoc request :request_id request-id)
        line (json/generate-string payload)]
    (try
      (let [response-line (ndjson/call! conn line)
            resp (json/parse-string response-line true)]
        (when-not (= (:request_id resp) request-id)
          (throw (ex-info "Несовпадение request_id в ответе бота"
                          {:expected request-id :actual (:request_id resp)})))
        (case (:status resp)
          "ok"    (:result resp)
          "error" (throw (ex-info (str "Ошибка бота: " (get-in resp [:error :code]))
                                  {:error-code (get-in resp [:error :code])
                                   :details (get-in resp [:error :details])}))
          (throw (ex-info "Неизвестный статус в ответе бота" {:status (:status resp)}))))
      (catch clojure.lang.ExceptionInfo e
        (throw e))
      (catch Exception e
        (log/error e "Ошибка при вызове бота")
        (throw (ex-info "Ошибка связи с ботом" {:request-id request-id} e))))))