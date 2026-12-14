(ns coeditor.service.conflicts
  (:require [coeditor.db.conflicts :as conflicts]
            [coeditor.db.documents :as docs]
            [coeditor.db.core :as db]
            [coeditor.util.text :as text]
            [clojure.tools.logging :as log]))

(defn list-conflicts [ds document-id status]
  (conflicts/list-by-document ds document-id status))

(defn get-unresolved-conflict [ds document-id conflict-id]
  (some #(when (= conflict-id (:id %)) %)
        (filter #(= "unresolved" (:status %))
                (conflicts/list-by-document ds document-id "unresolved"))))

(defn resolve-conflict! [ds document-id conflict-id resolution-text resolved-by resolver-type]
         (db/with-tx [tx]
           (let [doc (docs/lock-by-id tx document-id)
                 _ (when-not doc
                     (throw (ex-info "document_not_found" {:document_id document-id})))
                 conflict (conflicts/get-for-update tx conflict-id)
                 _ (when-not conflict
                     (throw (ex-info "conflict_not_found" {:conflict_id conflict-id})))]
             (if (contains? #{"resolved_by_human" "resolved_by_bot"} (:status conflict))
               {:conflict_id conflict-id
                :result "already_resolved"
                :version (:version doc)
                :content (:content doc)}
               (let [new-content (text/replace-fragment (:content doc)
                                                        (:position conflict)
                                                        (text/length-cp (:original_text conflict))
                                                        resolution-text)
                     new-version (:version (docs/update-content! tx document-id new-content))]
                 (conflicts/mark-resolved! tx conflict-id resolution-text resolved-by
                                           (if (= resolver-type :bot) "resolved_by_bot" "resolved_by_human"))
                 {:conflict_id conflict-id
                  :result "resolved"
                  :version new-version
                  :content new-content})))))
