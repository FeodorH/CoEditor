(ns coeditor.ws.router
  (:require [clojure.tools.logging :as log]
  			[coeditor.db.documents :as docs]
            [coeditor.realtime.state :as state]
            [coeditor.ws.registry :as registry]
            [coeditor.ws.events :as events]
            [clojure.string :as str]))
(defonce ctx (atom nil))
(defn init! [context] (reset! ctx context))
(defn- ok [request-id payload] {:type "response" :request_id request-id :status "ok" :payload payload})
(defn- err [request-id code message] {:type "response" :request_id request-id :status "error" :error {:code code :message message}})
(defn- require-session! [connection-id]
  (or (:nickname (registry/connection-info connection-id))
      (throw (ex-info "Сначала необходимо выбрать ник" {:error-code :session_required}))))
(defn- color-for [nickname]
  (nth ["#64748b" "#0f766e" "#7c3aed" "#c2410c" "#0369a1" "#be123c" "#4d7c0f"]
       (mod (hash nickname) 7)))
(defn- participant-list [document-id]
  (->> (state/participants document-id) (mapv #(select-keys % [:nickname :anchor :head :color]))))
(defn- close-current! [connection-id]
  (when-let [doc-id (registry/clear-document! connection-id)]
    (when-let [nickname (:nickname (registry/connection-info connection-id))]
      (state/remove-participant! doc-id nickname)
      (events/presence! doc-id "presence.leave" {:document_id doc-id :nickname nickname}))))
(defn- open-document! [ds connection-id nickname document-id]
  (close-current! connection-id)
  (let [doc (state/load-document! ds document-id)
        participant {:nickname nickname :anchor 0 :head 0 :color (color-for nickname)}]
    (registry/set-document! connection-id (:id doc))
    (state/add-participant! (:id doc) nickname participant)
    (events/presence! (:id doc) "presence.join" {:document_id (:id doc) :participant participant})
    {:document {:id (:id doc) :title (:title doc) :content (:content doc) :version (:db-version doc)}
     :revision (:revision doc)
     :participants (participant-list (:id doc))}))
(defn dispatch [connection-id message]
  (let [{:keys [ds]} @ctx
        request-id (:request_id message)
        payload (or (:payload message) {})
        type (let [v (:type message)] (if (keyword? v) (name v) v))]
    (try
      (case type
        "session.join"
        (ok request-id {:nickname (registry/join-session! connection-id (:nickname payload))})

        "document.list"
        (do (require-session! connection-id) (ok request-id {:documents (docs/list-all ds)}))

        "document.create"
        (do (require-session! connection-id)
            (let [title (str/trim (str (:title payload)))]
              (when (empty? title) (throw (ex-info "Название документа не может быть пустым" {:error-code :invalid_title})))
              (ok request-id {:document (docs/create! ds title)})))

        "document.open"
        (let [nickname (require-session! connection-id)
              result (open-document! ds connection-id nickname (:document_id payload))]
          (ok request-id result))

        "document.close"
        (do (require-session! connection-id) (close-current! connection-id) (ok request-id {}))

        "document.rename"
        (do (require-session! connection-id)
            (let [title (str/trim (str (:title payload)))
                  _ (when (empty? title) (throw (ex-info "Название документа не может быть пустым" {:error-code :invalid_title})))
                  updated (docs/rename! ds (state/normalize-id (:document_id payload)) title)]
              (when-not updated (throw (ex-info "Документ не найден" {:error-code :document_not_found})))
              (ok request-id {:document updated})))

        "document.delete"
        (do (require-session! connection-id)
            (let [id (state/normalize-id (:document_id payload))]
              (doseq [cid (registry/subscribers id)]
                (when-let [nick (:nickname (registry/connection-info cid))]
                  (state/remove-participant! id nick))
                (registry/clear-document! cid))
              (docs/delete! ds id)
              (state/remove-document! id)
              (ok request-id {})))

        "document.edit"
        (let [nickname (require-session! connection-id)
              document-id (state/normalize-id (:document_id payload))
              _ (when-not (= document-id (:document-id (registry/connection-info connection-id)))
                  (throw (ex-info "Документ не открыт в этом соединении" {:error-code :document_not_open})))
              _ (when-not (and (string? (:op_id payload)) (seq (:op_id payload)))
                  (throw (ex-info "op_id обязателен" {:error-code :invalid_operation})))
              result (state/apply-operation! document-id payload nickname)]
          (when-not (:duplicate result) (events/operation! document-id result))
          (ok request-id {:revision (:revision result) :op_id (:op_id result)}))

        "presence.cursor"
        (let [nickname (require-session! connection-id)
              document-id (state/normalize-id (:document_id payload))
              _ (when-not (= document-id (:document-id (registry/connection-info connection-id)))
                  (throw (ex-info "Документ не открыт в этом соединении" {:error-code :document_not_open})))
              base (long (or (:revision payload) 0))
              _ (when-not (and (integer? (:revision payload))
                               (integer? (:anchor payload))
                               (integer? (:head payload))
                               (not (neg? base)))
                  (throw (ex-info "Некорректная ревизия или координаты курсора" {:error-code :invalid_cursor})))
              doc (get @state/documents document-id)
              history (filter #(> (:revision %) base) (:history doc))
              _ (when (> base (:revision doc)) (throw (ex-info "Некорректная ревизия курсора" {:error-code :invalid_revision})))
              anchor (reduce (fn [p op] (state/transform-cursor-position p op)) (long (or (:anchor payload) 0)) history)
              head (reduce (fn [p op] (state/transform-cursor-position p op)) (long (or (:head payload) 0)) history)
              max-position (.length ^String (:content doc))
              _ (when (or (neg? anchor) (neg? head) (> anchor max-position) (> head max-position))
                  (throw (ex-info "Координаты курсора вне документа" {:error-code :invalid_cursor})))
              participant (merge (get-in doc [:participants nickname]) {:anchor anchor :head head})]
          (state/add-participant! document-id nickname participant)
          (events/cursor! document-id {:document_id document-id :nickname nickname :anchor anchor :head head :revision (:revision doc) :color (:color participant)})
          (ok request-id {:revision (:revision doc)}))

        (err request-id "unknown_command" (str "Неизвестная команда: " type)))
      (catch clojure.lang.ExceptionInfo e
        (let [data (ex-data e)] (err request-id (name (or (:error-code data) :request_error)) (.getMessage e))))
      (catch Exception e
          (log/error e "Ошибка обработки WebSocket-команды:"
                     type
                     "connection:" connection-id
                     "payload:" payload)
          (err request-id "internal_error" "Внутренняя ошибка сервера"))
)))
