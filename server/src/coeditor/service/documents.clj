(ns coeditor.service.documents
  (:require [coeditor.db.documents :as docs]
            [coeditor.db.conflicts :as conflicts]
            [coeditor.db.subscriptions :as subs]
            [clojure.tools.logging :as log]))

(defn list-documents [ds]
  (docs/list-all ds))

(defn create-document [ds title]
  (docs/create! ds title))

(defn open-document [ds document-id connection-id user-id]
  (let [doc (docs/get-by-id ds document-id)]
    (when-not doc
      (throw (ex-info "document_not_found" {:document_id document-id})))
    (subs/subscribe! ds connection-id document-id user-id)
    (let [conflicts-list (conflicts/list-by-document ds document-id "escalated_to_human")
          participants (mapv (fn [s] {:user_id (:user_id s)
                                      :connection_id (:connection_id s)})
                             (subs/list-by-document ds document-id))]
      {:document doc
       :conflicts conflicts-list
       :participants participants})))

(defn close-document [ds document-id connection-id]
  (subs/unsubscribe! ds connection-id document-id))

(defn rename-document [ds document-id new-title]
  (let [updated (docs/rename! ds document-id new-title)]
    (when-not updated
      (throw (ex-info "document_not_found" {:document_id document-id})))
    updated))

(defn delete-document [ds document-id]
  (docs/delete! ds document-id))