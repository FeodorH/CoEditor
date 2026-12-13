(ns submit-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [cheshire.core :as json]
            [coeditor.config :as config]
            [coeditor.db.core :as db]
            [coeditor.db.documents :as docs]
            [coeditor.db.batches :as batches]
            [coeditor.db.conflicts :as conflicts]
            [coeditor.service.scheduler :as sched]
            [coeditor.service.submit :as submit]
            [coeditor.transport.ndjson :as ndjson])
  (:import [java.net ServerSocket]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

;; ============================================================
;; Мок-worker: TCP-сервер, который отвечает фиксированным JSON
;; ============================================================

(defn start-mock-worker
  "Запускает TCP-сервер на случайном порту. response-fn принимает
   request (map) и возвращает response (map)."
  [response-fn]
  (let [server-socket (ServerSocket. 0)
        port (.getLocalPort server-socket)
        thread (Thread.
                (fn []
                  (try
                    (while true
                      (let [client (.accept server-socket)]
                        (future
                          (with-open [r (BufferedReader. (InputStreamReader. (.getInputStream client) StandardCharsets/UTF_8))
                                      w (BufferedWriter. (OutputStreamWriter. (.getOutputStream client) StandardCharsets/UTF_8))]
                            (loop []
                              (when-let [line (.readLine r)]
                                (let [req (json/parse-string line true)
                                      resp (response-fn req)]
                                  (.write w (json/generate-string resp))
                                  (.newLine w)
                                  (.flush w))
                                (recur)))))))
                    (catch Exception _))))]
    (.start thread)
    {:server server-socket :port port}))

;; ============================================================
;; Fixture: БД + мок-worker
;; ============================================================

(def test-config
  {:db {:jdbc-url "jdbc:postgresql://localhost:5432/coeditor"
        :user "coeditor"
        :password "coeditor"
        :pool-size 5}})

(defn db-fixture [f]
  (db/start! test-config)
  (db/run-migrations! test-config)
  (f)
  (db/stop!))

(use-fixtures :once db-fixture)

(defn- cleanup-document [ds doc-id]
  ;; Удаляем документ и все связанные записи (каскадно)
  (docs/delete! ds doc-id))

(defn- make-ctx [worker-conn]
  {:ds (db/datasource)
   :worker-conn worker-conn})

;; ============================================================
;; Сценарий 1: Две пачки одной версии — объединяются
;; ============================================================

(deftest two-batches-same-version-test
  (testing "Два клиента отправляют изменения одной версии — одна группа, одна версия"
    (let [;; Мок-worker: применяет все операции как независимые
          worker-fn (fn [req]
                      (let [ops (:operations req)]
                        {:request_id (:request_id req)
                         :status "ok"
                         :result {:merged_text (str (:text req) " (merged)")
                                  :processed_operation_ids (mapv :operation_id ops)
                                  :independent_operation_ids (mapv :operation_id ops)
                                  :conflicted_operation_ids []
                                  :conflicts []}}))
          {:keys [server port]} (start-mock-worker worker-fn)
          worker-conn (ndjson/connect "127.0.0.1" port 5000)
          ctx (make-ctx worker-conn)
          ds (:ds ctx)
          doc (docs/create! ds "Test Doc")
          doc-id (:id doc)]
      (is (some? doc-id))
      (is (some? (db/with-tx [tx] (docs/lock-by-id tx doc-id))))
      (try
        (binding [sched/*max-wait-ms* 1000]
          (let [req-a {:document_id doc-id :batch_id "batch-a" :base_version 1
                       :operations [{:operation_id "op-a" :type "insert" :position 0
                                     :delete_length 0 :insert_text "A"}]
                       :user_id "user-1"}
                req-b {:document_id doc-id :batch_id "batch-b" :base_version 1
                       :operations [{:operation_id "op-b" :type "insert" :position 0
                                     :delete_length 0 :insert_text "B"}]
                       :user_id "user-2"}
                p-a (submit/submit-changes! sched/submit-to-queue! ctx req-a)
                p-b (submit/submit-changes! sched/submit-to-queue! ctx req-b)
                res-a @p-a
                res-b @p-b]
            (is (= 2 (:version res-a)))
            (is (= 2 (:version res-b)))
            (is (= (:version res-a) (:version res-b)))
            ;; Каждый получил только свои processed_operation_ids
            (is (= ["op-a"] (:processed_operation_ids res-a)))
            (is (= ["op-b"] (:processed_operation_ids res-b)))
            ;; Документ обновлён (текст — результат слияния)
            (let [updated (docs/get-by-id ds doc-id)]
              (is (= 2 (:version updated))))))
        (finally
          (cleanup-document ds doc-id)
          (ndjson/close! worker-conn)
          (.close server))))))

;; ============================================================
;; Сценарий 2: Независимые изменения — обе применяются
;; ============================================================

(deftest independent-operations-test
  (testing "Два клиента меняют разные участки — обе правки в тексте"
    (let [worker-fn (fn [req]
                      {:request_id (:request_id req)
                       :status "ok"
                       :result {:merged_text "Hello World"
                                :processed_operation_ids (mapv :operation_id (:operations req))
                                :independent_operation_ids (mapv :operation_id (:operations req))
                                :conflicted_operation_ids []
                                :conflicts []}})
          {:keys [server port]} (start-mock-worker worker-fn)
          worker-conn (ndjson/connect "127.0.0.1" port 5000)
          ctx (make-ctx worker-conn)
          ds (:ds ctx)
          doc (docs/create! ds "Indep Test")
          doc-id (:id doc)]
      (try
        (binding [sched/*max-wait-ms* 1000]
          (let [req-a {:document_id doc-id :batch_id "batch-a" :base_version 1
                       :operations [{:operation_id "op-a" :type "insert" :position 0
                                     :delete_length 0 :insert_text "Hello "}]
                       :user_id "user-1"}
                req-b {:document_id doc-id :batch_id "batch-b" :base_version 1
                       :operations [{:operation_id "op-b" :type "insert" :position 6
                                     :delete_length 0 :insert_text "World"}]
                       :user_id "user-2"}
                p-a (submit/submit-changes! sched/submit-to-queue! ctx req-a)
                p-b (submit/submit-changes! sched/submit-to-queue! ctx req-b)
                res-a @p-a
                res-b @p-b]
            (is (= 2 (:version res-a)))
            (is (= 2 (:version res-b)))
            (let [updated (docs/get-by-id ds doc-id)]
              (is (= "Hello World" (:content updated))))))
        (finally
          (cleanup-document ds doc-id)
          (ndjson/close! worker-conn)
          (.close server))))))

;; ============================================================
;; Сценарий 3: Конфликтующие изменения — конфликт сохраняется
;; ============================================================

(deftest conflicting-operations-test
  (testing "Два клиента меняют один участок — создаётся конфликт"
    (let [worker-fn (fn [req]
                      {:request_id (:request_id req)
                       :status "ok"
                       :result {:merged_text "Hello <<<CONFLICT>>>"
                                :processed_operation_ids (mapv :operation_id (:operations req))
                                :independent_operation_ids []
                                :conflicted_operation_ids (mapv :operation_id (:operations req))
                                :conflicts [{:group_id "group-001"
                                             :position 0
                                             :original_text "World"
                                             :operation_ids ["op-a" "op-b"]
                                             :variants [{:operation_id "op-a" :text "Team"}
                                                        {:operation_id "op-b" :text "Everyone"}]}]}})
          {:keys [server port]} (start-mock-worker worker-fn)
          worker-conn (ndjson/connect "127.0.0.1" port 5000)
          ctx (make-ctx worker-conn)
          ds (:ds ctx)
          doc (docs/create! ds "Conflict Test")
          doc-id (:id doc)]
      (try
        (binding [sched/*max-wait-ms* 1000]
          (let [req-a {:document_id doc-id :batch_id "batch-a" :base_version 1
                       :operations [{:operation_id "op-a" :type "replace" :position 0
                                     :delete_length 5 :insert_text "Team"}]
                       :user_id "user-1"}
                req-b {:document_id doc-id :batch_id "batch-b" :base_version 1
                       :operations [{:operation_id "op-b" :type "replace" :position 0
                                     :delete_length 5 :insert_text "Everyone"}]
                       :user_id "user-2"}
                p-a (submit/submit-changes! sched/submit-to-queue! ctx req-a)
                p-b (submit/submit-changes! sched/submit-to-queue! ctx req-b)
                res-a @p-a
                res-b @p-b]
            (is (= 2 (:version res-a)))
            (is (seq (:created_conflict_ids res-a)))
            (is (= (:created_conflict_ids res-a) (:created_conflict_ids res-b)))
            ;; Конфликт сохранён в БД
            (let [confs (conflicts/list-by-document ds doc-id "unresolved")]
              (is (= 1 (count confs)))
              (is (= "World" (:original_text (first confs)))))))
        (finally
          (cleanup-document ds doc-id)
          (ndjson/close! worker-conn)
          (.close server))))))

;; ============================================================
;; Сценарий 4: Разные версии — разные группы
;; ============================================================

(deftest different-versions-test
  (testing "Запросы с разными base_version — разные группы, последовательная обработка"
    (let [worker-fn (fn [req]
                      {:request_id (:request_id req)
                       :status "ok"
                       :result {:merged_text (:text req)
                                :processed_operation_ids (mapv :operation_id (:operations req))
                                :independent_operation_ids (mapv :operation_id (:operations req))
                                :conflicted_operation_ids []
                                :conflicts []}})
          {:keys [server port]} (start-mock-worker worker-fn)
          worker-conn (ndjson/connect "127.0.0.1" port 5000)
          ctx (make-ctx worker-conn)
          ds (:ds ctx)
          doc (docs/create! ds "Version Test")
          doc-id (:id doc)]
      (try
        (binding [sched/*max-wait-ms* 1000]
          ;; Первый запрос — версия 1 (создаст версию 2)
          (let [req-1 {:document_id doc-id :batch_id "batch-1" :base_version 1
                       :operations [{:operation_id "op-1" :type "insert" :position 0
                                     :delete_length 0 :insert_text "A"}]
                       :user_id "user-1"}
                res-1 @(submit/submit-changes! sched/submit-to-queue! ctx req-1)]
            (is (= 2 (:version res-1))))
          ;; Второй запрос — версия 2 (создаст версию 3)
          (let [req-2 {:document_id doc-id :batch_id "batch-2" :base_version 2
                       :operations [{:operation_id "op-2" :type "insert" :position 0
                                     :delete_length 0 :insert_text "B"}]
                       :user_id "user-2"}
                res-2 @(submit/submit-changes! sched/submit-to-queue! ctx req-2)]
            (is (= 3 (:version res-2)))))
        (finally
          (cleanup-document ds doc-id)
          (ndjson/close! worker-conn)
          (.close server))))))

;; ============================================================
;; Сценарий 5: Повторный batch_id — идемпотентность
;; ============================================================

(deftest idempotent-batch-test
  (testing "Повторный batch_id с теми же данными — возвращается сохранённый результат"
    (let [worker-fn (fn [req]
                      {:request_id (:request_id req)
                       :status "ok"
                       :result {:merged_text (:text req)
                                :processed_operation_ids (mapv :operation_id (:operations req))
                                :independent_operation_ids (mapv :operation_id (:operations req))
                                :conflicted_operation_ids []
                                :conflicts []}})
          {:keys [server port]} (start-mock-worker worker-fn)
          worker-conn (ndjson/connect "127.0.0.1" port 5000)
          ctx (make-ctx worker-conn)
          ds (:ds ctx)
          doc (docs/create! ds "Idempotent Test")
          doc-id (:id doc)]
      (try
        (binding [sched/*max-wait-ms* 1000]
          (let [req {:document_id doc-id :batch_id "batch-x" :base_version 1
                     :operations [{:operation_id "op-x" :type "insert" :position 0
                                   :delete_length 0 :insert_text "X"}]
                     :user_id "user-1"}
                res-1 @(submit/submit-changes! sched/submit-to-queue! ctx req)
                ;; Повторяем тот же запрос
                res-2 @(submit/submit-changes! sched/submit-to-queue! ctx req)]
            (is (= 2 (:version res-1)))
            (is (= 2 (:version res-2)))
            ;; Версия документа не должна увеличиться дважды
            (let [updated (docs/get-by-id ds doc-id)]
              (is (= 2 (:version updated))))))
        (finally
          (cleanup-document ds doc-id)
          (ndjson/close! worker-conn)
          (.close server))))))