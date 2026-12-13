(ns coeditor.transport.worker
  "Клиент к Prolog Worker. Формирует запросы по контракту (NDJSON),
   парсит ответы, преобразует ошибки воркера в доменные исключения."
  (:require [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.util.ids :as ids]))

;; ============================================================
;; Ошибки воркера (раздел 6 контракта)
;; ============================================================

(def error-codes
  "Множество кодов ошибок, которые может вернуть воркер."
  #{:invalid_request
    :invalid_input
    :position_out_of_range
    :group_too_large
    :merge_failed
    :internal_error
    :protocol_error})

(defn- worker-error->ex
  "Преобразует ошибку воркера в ex-info с полем :error-code."
  [{:keys [code details]} request-id]
  (let [code-kw (keyword code)]
    (when-not (error-codes code-kw)
      (log/warn "Воркер вернул неизвестный код ошибки:" code))
    (ex-info (str "Ошибка воркера: " code)
             {:error-code code-kw
              :request-id request-id
              :details details})))

;; ============================================================
;; Формирование запроса (раздел 3 контракта)
;; ============================================================

(defn- build-request
  "Собирает запрос к воркеру.
   operations — операции в формате клиента (без user_id/document_id/base_version),
   сервер добавляет их сам (раздел 6 клиентского контракта)."
  [{:keys [document_id base_version text operations user_id]} request-id]
  {:request_id request-id
   :document_id document_id
   :base_version base_version
   :text text
   :operations (mapv (fn [op]
                       (assoc op
                              :document_id document_id
                              :base_version base_version
                              :user_id user_id))
                     operations)})

;; ============================================================
;; Парсинг ответа (раздел 4 контракта)
;; ============================================================

(defn- parse-response
  "Парсит ответ воркера. Возвращает result при status=ok,
   бросает ex-info при status=error."
  [request-id response-line]
  (let [resp (json/parse-string response-line true)]
    (when-not (= (:request_id resp) request-id)
      (throw (ex-info "Несовпадение request_id в ответе воркера"
                      {:expected request-id
                       :actual (:request_id resp)})))
    (case (:status resp)
      "ok"    (:result resp)
      "error" (throw (worker-error->ex (:error resp) request-id))
      (throw (ex-info "Неизвестный статус в ответе воркера"
                      {:status (:status resp) :request-id request-id})))))

;; ============================================================
;; Основной вызов
;; ============================================================

(defn call-worker!
  "Синхронно вызывает воркер. Возвращает result (map) при успехе,
   бросает ex-info при ошибке воркера или транспорта.
   conn — соединение, созданное через ndjson/connect."
  [conn request]
  (let [request-id (ids/new-request-id)
        _ (log/debug "Отправка запроса в воркер:" request-id)
        payload (build-request request request-id)
        line (json/generate-string payload)]
    (try
      (let [response-line (ndjson/call! conn line)
            result (parse-response request-id response-line)]
        (log/debug "Воркер ответил успешно:" request-id)
        result)
      (catch clojure.lang.ExceptionInfo e
        ;; Пробрасываем доменные ошибки как есть
        (throw e))
      (catch Exception e
        (log/error e "Ошибка при вызове воркера")
        (throw (ex-info "Ошибка связи с воркером"
                        {:request-id request-id}
                        e))))))