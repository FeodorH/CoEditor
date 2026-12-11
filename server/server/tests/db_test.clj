(ns db-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [coeditor.db.core :as db]
            [coeditor.db.documents :as docs]
            [coeditor.db.batches :as batches]
            [coeditor.db.conflicts :as conflicts]
            [coeditor.db.subscriptions :as subs]))

(def test-config
  {:db {:jdbc-url "jdbc:postgresql://localhost:5432/coeditor"
        :user "coeditor"
        :password "coeditor"
        :pool-size 5}})

(defn db-fixture [f]
  (db/start! test-config)
  (try
    (f)
    (finally
      (db/stop!))))

(use-fixtures :once db-fixture)

(deftest document-crud-test
  (let [doc (docs/create! (db/datasource) "Test Document")]
    (is (some? (:id doc)))
    (is (= "Test Document" (:title doc)))
    (is (= 1 (:version doc)))
    (let [fetched (docs/get-by-id (db/datasource) (:id doc))]
      (is (= (:id doc) (:id fetched))))
    (docs/delete! (db/datasource) (:id doc))
    (is (nil? (docs/get-by-id (db/datasource) (:id doc))))))

(deftest batch-idempotency-test
  (let [doc (docs/create! (db/datasource) "Batch Test")
        batch-id "batch-test-1"]
    (db/with-tx
      (batches/insert! (db/datasource) {:id batch-id
                                        :document_id (:id doc)
                                        :request_hash "hash1"
                                        :result_json {:ok true}}))
    (let [b (batches/get-by-id (db/datasource) batch-id)]
      (is (= batch-id (:id b))))
    (docs/delete! (db/datasource) (:id doc))))