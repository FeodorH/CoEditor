(ns coeditor.db.batches
  (:require [cheshire.core :as json]
             [next.jdbc :as jdbc]
             [next.jdbc.result-set :as rs]))

(defn get-by-id
  [ds batch-id]
  (jdbc/execute-one! ds
                     ["SELECT * FROM batches WHERE id = ?" batch-id]
                     {:builder-fn rs/as-unqualified-lower-maps}))

(defn insert!
  [tx {:keys [id document_id request_hash result_json]}]
  (jdbc/execute-one! tx
                     ["INSERT INTO batches (id, document_id, request_hash, result_json)
                       VALUES (?, ?, ?, ?::jsonb)
                       RETURNING id"
                      id document_id request_hash (json/generate-string result_json)]))