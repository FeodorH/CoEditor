(ns coeditor.service.persistence
  (:require [coeditor.realtime.state :as state]
            [coeditor.db.documents :as docs]
            [clojure.tools.logging :as log]))
(defn persist-document! [ds document-id]
  (let [lock (state/document-lock document-id)]
    (locking lock
      (when-let [doc (get @state/documents document-id)]
        (when (:dirty? doc)
          (let [result (docs/save-content! ds document-id (:content doc))]
            (swap! state/documents update document-id
                   (fn [current]
                     (-> current
                         (assoc :db-version (long (:version result))
                                :saved-revision (:revision doc))
                         (assoc :dirty? (not= (:revision current) (:revision doc))))))
            (log/info "Документ сохранён:" document-id "DB version" (:version result))
            true))))))
(defn persist-dirty! [ds]
  (doseq [[document-id doc] @state/documents :when (:dirty? doc)]
    (try (persist-document! ds document-id)
         (catch Exception e (log/error e "Не удалось сохранить документ" document-id)))))
(defn start! [ds interval-ms]
  (let [running (atom true)
        save-loop (future
                 (while @running
                   (Thread/sleep interval-ms)
                   (when @running (persist-dirty! ds))))]
    {:stop (fn [] (reset! running false) (future-cancel save-loop) (persist-dirty! ds))}))
