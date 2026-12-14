(ns coeditor.db.documents
  (:require [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]))

(def opts {:builder-fn rs/as-unqualified-lower-maps})

(defn- with-updated-at [row]
  (when row
    (-> row
        (assoc :updatedAt (str (:updated_at row)))
        (dissoc :updated_at))))

(defn list-all [ds]
  (mapv with-updated-at
        (jdbc/execute! ds
          ["SELECT id, title, version, updated_at FROM documents ORDER BY updated_at DESC"] opts)))

(defn create! [ds title]
  (with-updated-at
    (jdbc/execute-one! ds
      ["INSERT INTO documents (title, content, version) VALUES (?, '', 1) RETURNING id, title, content, version, updated_at" title] opts)))

(defn get-by-id [ds id]
  (jdbc/execute-one! ds
    ["SELECT id, title, content, version, updated_at FROM documents WHERE id = ?" id] opts))

(defn rename! [ds id title]
  (with-updated-at
    (jdbc/execute-one! ds
      ["UPDATE documents SET title = ?, updated_at = now() WHERE id = ? RETURNING id, title, version, updated_at" title id] opts)))

(defn delete! [ds id]
  (jdbc/execute-one! ds ["DELETE FROM documents WHERE id = ? RETURNING id" id] opts))

(defn save-content! [ds id content]
  (jdbc/execute-one! ds
    ["UPDATE documents SET content = ?, version = version + 1, updated_at = now() WHERE id = ? RETURNING version, updated_at" content id] opts))
