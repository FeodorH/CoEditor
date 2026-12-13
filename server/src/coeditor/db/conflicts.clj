
(ns coeditor.db.conflicts
  (:require [cheshire.core :as json]
            [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs])
  (:import [org.postgresql.util PGobject]))

(defn- decode-jsonb
  [value]
  (if (instance? PGobject value)
    (json/parse-string (.getValue ^PGobject value) true)
    value))

(defn- decode-conflict
  [conflict]
  (when conflict
    (-> conflict
        (update :operation_ids decode-jsonb)
        (update :variants decode-jsonb))))

(defn list-by-document
  "Возвращает конфликты по документу. Если status задан — фильтрует."
  [ds document-id status]
  (let [sql (if status
              "SELECT * FROM conflicts WHERE document_id = ? AND status = ? ORDER BY position"
              "SELECT * FROM conflicts WHERE document_id = ? ORDER BY position")
        params (if status [document-id status] [document-id])]
    (mapv decode-conflict
          (jdbc/execute! ds
                         (into [sql] params)
                         {:builder-fn rs/as-unqualified-lower-maps}))))

(defn get-for-update
  "Блокирует конфликт на время транзакции."
  [tx conflict-id]
  (decode-conflict
   (jdbc/execute-one! tx
                      ["SELECT * FROM conflicts WHERE id = ? FOR UPDATE" conflict-id]
                      {:builder-fn rs/as-unqualified-lower-maps})))

(defn insert-many!
  "Вставляет несколько конфликтов. Возвращает nil."
  [tx conflicts]
  (doseq [{:keys [id document_id batch_id position original_text
                  operation_ids variants status resolved_text resolved_by]} conflicts]
    (jdbc/execute-one! tx
                       ["INSERT INTO conflicts
                         (id, document_id, batch_id, position, original_text,
                          operation_ids, variants, status, resolved_text, resolved_by)
                         VALUES (?, ?, ?, ?, ?, ?::jsonb, ?::jsonb, ?, ?, ?)"
                        id document_id batch_id position original_text
                        (json/generate-string operation_ids)
                        (json/generate-string variants)
                        status resolved_text resolved_by])))

(defn mark-resolved!
  "Помечает конфликт как разрешённый."
  [tx conflict-id resolved-text resolved-by status]
  (jdbc/execute-one! tx
                     ["UPDATE conflicts
                       SET status = ?, resolved_text = ?, resolved_by = ?, resolved_at = now()
                       WHERE id = ?"
                      status resolved-text resolved-by conflict-id]))

(defn update-position!
  "Обновляет позицию неразрешённого конфликта."
  [tx conflict-id new-position]
  (jdbc/execute-one! tx
                     ["UPDATE conflicts
                       SET position = ?
                       WHERE id = ? AND status = 'unresolved'"
                      new-position conflict-id]))
