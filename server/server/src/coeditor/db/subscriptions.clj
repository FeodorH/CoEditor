(ns coeditor.db.subscriptions
  (:require [next.jdbc :as jdbc]
            [next.jdbc.result-set :as rs]))

(defn subscribe!
  [ds connection-id document-id user-id]
  (jdbc/execute-one! ds
                     ["INSERT INTO subscriptions (connection_id, document_id, user_id)
                       VALUES (?, ?, ?)
                       ON CONFLICT DO NOTHING"]
                     [connection-id document-id user-id]))

(defn unsubscribe!
  [ds connection-id document-id]
  (jdbc/execute-one! ds
                     ["DELETE FROM subscriptions WHERE connection_id = ? AND document_id = ?"
                      connection-id document-id]))

(defn list-by-document
  [ds document-id]
  (jdbc/execute! ds
                 ["SELECT * FROM subscriptions WHERE document_id = ?" document-id]
                 {:builder-fn rs/as-unqualified-lower-maps}))

(defn list-by-connection
  [ds connection-id]
  (jdbc/execute! ds
                 ["SELECT * FROM subscriptions WHERE connection_id = ?" connection-id]
                 {:builder-fn rs/as-unqualified-lower-maps}))