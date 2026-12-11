(ns coeditor.db.documents
  (:require [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]))

(defn list-all
  "Возвращает список документов (id, title, version, updated_at).
   Также считает количество неразрешённых конфликтов."
  [ds]
  (jdbc/execute! ds
                 ["SELECT d.id, d.title, d.version, d.updated_at,
                          (SELECT COUNT(*) FROM conflicts c
                           WHERE c.document_id = d.id AND c.status = 'escalated_to_human') AS unresolved_conflicts
                   FROM documents d
                   ORDER BY d.updated_at DESC"]
                 {:builder-fn rs/as-unqualified-lower-maps}))

(defn create!
  [ds title]
  (jdbc/execute-one! ds
                     ["INSERT INTO documents (title, content, version) VALUES (?, '', 1)
                       RETURNING id, title, content, version, updated_at"
                      title]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn get-by-id
  [ds document-id]
  (jdbc/execute-one! ds
                     ["SELECT * FROM documents WHERE id = ?" document-id]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn lock-by-id
  "Блокирует документ на время транзакции (SELECT ... FOR UPDATE)."
  [tx document-id]
  (jdbc/execute-one! tx
                     ["SELECT * FROM documents WHERE id = ? FOR UPDATE" document-id]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn update-content!
  "Обновляет текст и инкрементит версию. Возвращает новую версию."
  [tx document-id new-content]
  (jdbc/execute-one! tx
                     ["UPDATE documents SET content = ?, version = version + 1, updated_at = now() WHERE id = ? RETURNING version"
                      new-content document-id]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn rename!
  [ds document-id new-title]
  (jdbc/execute-one! ds
                     ["UPDATE documents SET title = ?, updated_at = now() WHERE id = ? RETURNING id, title, version, updated_at"
                      new-title document-id]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn delete!
  [ds document-id]
  (jdbc/execute-one! ds ["DELETE FROM documents WHERE id = ?" document-id]))