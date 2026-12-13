(ns coeditor.ws.router
  (:require [coeditor.service.documents :as svc-docs]
            [coeditor.service.conflicts :as svc-conflicts]
            [coeditor.service.submit :as svc-submit]
            [coeditor.ws.registry :as registry]
            [coeditor.ws.events :as events]
            [coeditor.util.ids :as ids]
            [clojure.tools.logging :as log]))

(defonce ctx (atom nil))
(defonce ^:private published-versions (atom {}))

(defn- publish-group-events-once! [document-id result user-id ds]
  (let [version (:version result)
        publish? (locking published-versions
                   (let [previous (get @published-versions document-id 0)]
                     (when (> version previous)
                       (swap! published-versions assoc document-id version)
                       true)))]
    (when publish?
      (events/document-updated document-id version (:content result) user-id)
      (when (seq (:created_conflict_ids result))
        (let [confs (svc-conflicts/list-conflicts ds document-id nil)]
          (events/conflict-created document-id confs))))))

(defn init! [c] (reset! ctx c))

(defn- ok-response [request-id payload]
  {:type "response" :request_id request-id :status "ok" :payload payload})

(defn- err-response [request-id code message]
  {:type "response" :request_id request-id :status "error"
   :error {:code code :message message}})

(defn dispatch [connection-id {:keys [type request_id payload]}]
  (let [{:keys [ds queue-submit-fn]} @ctx
        user-id (get-in (registry/connection-info connection-id) [:user_id])]
    (case type
      "document.list"
      (ok-response request_id {:documents (svc-docs/list-documents ds)})

      "document.create"
      (let [doc (svc-docs/create-document ds (:title payload))]
        (ok-response request_id {:document doc}))

      "document.open"
      (let [document-id (:document_id payload)
            result (svc-docs/open-document ds document-id connection-id user-id)]
        (registry/set-document! connection-id document-id)
        (events/participant-joined document-id user-id)
        (ok-response request_id result))

      "document.close"
      (let [document-id (:document_id payload)]
        (svc-docs/close-document ds document-id connection-id)
        (registry/set-document! connection-id nil)
        (events/participant-left document-id user-id)
        (ok-response request_id {}))

      "document.rename"
      (let [updated (svc-docs/rename-document ds (:document_id payload) (:title payload))]
        (ok-response request_id {:document updated}))

      "document.delete"
      (do (svc-docs/delete-document ds (:document_id payload))
          (ok-response request_id {}))

      "document.submit_changes"
      (let [queued-result (svc-submit/submit-changes! queue-submit-fn @ctx
                                                       (assoc payload :user_id user-id))
            result @queued-result]
        (when (instance? Throwable result)
          (throw result))
        (publish-group-events-once! (:document_id payload) result user-id ds)
        (ok-response request_id result))

      "conflict.list"
      (let [confs (svc-conflicts/list-conflicts ds (:document_id payload) (:status payload))]
        (ok-response request_id {:conflicts confs}))

      "conflict.resolve"
        (let [document-id (:document_id payload)
              conflict-id (:conflict_id payload)
              resolution-text (:resolution_text payload)
              result (svc-conflicts/resolve-conflict! ds document-id conflict-id
                                                      resolution-text user-id)]
          (when (= "resolved" (:result result))
            ;; Сначала обновляем текст документа у всех подписчиков.
            (events/document-updated document-id
                                     (:version result)
                                     (:content result)
                                     user-id)
        
            ;; Затем сообщаем о разрешении конфликта.
            (events/conflict-resolved document-id
                                      conflict-id
                                      (:version result)
                                      resolution-text
                                      user-id))
          (ok-response request_id result))

      (err-response request_id "invalid_operation" (str "Неизвестный тип команды: " type)))))
