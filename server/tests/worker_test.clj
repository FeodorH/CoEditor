(ns worker-test
  (:require [clojure.test :refer [deftest is testing]]
            [cheshire.core :as json]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.transport.worker :as worker])
  (:import [java.net ServerSocket]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

(defn start-mock-worker
  "Запускает TCP-сервер, который на каждый запрос отвечает строкой из responses (по порядку)."
  [responses]
  (let [server-socket (ServerSocket. 0)
        port (.getLocalPort server-socket)
        queue (atom responses)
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
                                      resp-fn (first @queue)]
                                  (swap! queue rest)
                                  (let [resp (resp-fn req)]
                                    (.write w (json/generate-string resp))
                                    (.newLine w)
                                    (.flush w)))
                                (recur)))))))
                    (catch Exception _))))]
    (.start thread)
    {:server server-socket :port port :thread thread}))

(deftest call-worker-success-test
  (let [{:keys [server port]} (start-mock-worker
                               [(fn [req]
                                  (is (= "server-user-1" (get-in req [:operations 0 :user_id])))
                                  (is (= 15 (get-in req [:operations 0 :document_id])))
                                  (is (= 7 (get-in req [:operations 0 :base_version])))
                                  {:request_id (:request_id req)
                                   :status "ok"
                                   :result {:merged_text "Hello team!"
                                            :processed_operation_ids ["op-001"]}})])]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 2000)]
        (try
          (let [result (worker/call-worker! conn
                                            {:document_id 15
                                             :base_version 7
                                             :text "Hello world"
                                             :user_id "server-user-1"
                                            :operations [{:operation_id "op-001"
                                                           :user_id "client-forged-user"
                                                           :type "replace"
                                                           :position 6
                                                           :delete_length 5
                                                           :insert_text "team"}]})]
            (is (= "Hello team!" (:merged_text result)))
            (is (= ["op-001"] (:processed_operation_ids result))))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))

(deftest call-worker-error-test
  (let [{:keys [server port]} (start-mock-worker
                               [(fn [req]
                                  {:request_id (:request_id req)
                                   :status "error"
                                   :error {:code "group_too_large"
                                           :details {:max_group_size 3
                                                     :actual_group_size 4}}})])]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 2000)]
        (try
          (is (thrown-with-msg? clojure.lang.ExceptionInfo
                                #"group_too_large"
                                (worker/call-worker! conn
                                                     {:document_id 1
                                                      :base_version 1
                                                      :text ""
                                                      :operations []})))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))

(deftest call-worker-mismatched-request-id-test
  (let [{:keys [server port]} (start-mock-worker
                               [(fn [_req]
                                  {:request_id "wrong-id"
                                   :status "ok"
                                   :result {}})])]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 2000)]
        (try
          (is (thrown-with-msg? clojure.lang.ExceptionInfo
                                #"Несовпадение request_id"
                                (worker/call-worker! conn
                                                     {:document_id 1
                                                      :base_version 1
                                                      :text ""
                                                      :operations []})))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))