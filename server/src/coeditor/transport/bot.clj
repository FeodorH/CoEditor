(ns coeditor.transport.bot
  "Клиент к боту. Отправляет батч с результатом воркера,
   получает решения по конфликтам.
   При таймауте или ошибке связи — возвращает :unresolved для всех конфликтов
   (эскалация человеку), не бросает исключение."
  (:require [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.util.ids :as ids]))

(defn- build-request
  "Собирает запрос к боту: весь батч + результат воркера."
  [{:keys [document_id base_version text operations]} worker-result request-id]
  {:request_id request-id
   :document_id document_id
   :base_version base_version
   :text text
   :operations operations
   :worker_result worker-result})

(defn- parse-response
  [request-id response-line expected-conflict-ids]
  (let [resp (json/parse-string response-line true)]
    (when-not (= (:request_id resp) request-id)
      (throw (ex-info "Несовпадение request_id в ответе бота"
                      {:expected request-id :actual (:request_id resp)})))
    (let [resolved (into {} (map (juxt :conflict_id :text) (:resolved resp)))
          unresolved (set (:unresolved resp))
          missing (remove #(or (contains? resolved %) (contains? unresolved %))
                          expected-conflict-ids)]
      (when (seq missing)
        (log/warn "Бот не вернул решение для конфликтов:" missing))
      {:resolved resolved
       :unresolved (into unresolved missing)})))

(defn call-bot!
  [conn request worker-result conflict-ids]
  (let [request-id (ids/new-request-id)
        payload (build-request request worker-result request-id)
        line (json/generate-string payload)]
    (try
      (log/info "BOT: отправка запроса:" request-id)
      (let [response-line (ndjson/call! conn line)]   ; <--- только ОДИН вызов
        (parse-response request-id response-line conflict-ids))
      (catch Exception e
        (log/error e "Ошибка при вызове бота — все конфликты эскалируются человеку")
        {:resolved {}
         :unresolved (set conflict-ids)}))))