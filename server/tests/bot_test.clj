(ns bot-test
  (:require [clojure.test :refer [deftest is]]
            [cheshire.core :as json]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.transport.bot :as bot])
  (:import [java.net ServerSocket]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

(defn start-simple-mock
  [response-fn]
  (let [server-socket (ServerSocket. 0)
        port (.getLocalPort server-socket)
        ready (java.util.concurrent.CountDownLatch. 1)
        thread (Thread.
                (fn []
                  (try
                    (.countDown ready)
                    (let [client (.accept server-socket)]
                      (with-open [r (BufferedReader. (InputStreamReader. (.getInputStream client) StandardCharsets/UTF_8))
                                  w (BufferedWriter. (OutputStreamWriter. (.getOutputStream client) StandardCharsets/UTF_8))]
                        (let [line (.readLine r)]
                          (println "=== MOCK RECEIVED:" line)
                          (let [req (json/parse-string line true)
                                resp (response-fn req)]
                            (println "=== MOCK RESPONDING:" resp)
                            (.write w (json/generate-string resp))
                            (.newLine w)
                            (.flush w)
                            (println "=== MOCK RESPONDED ===")))))
                    (catch Exception e
                      (println "=== MOCK ERROR ===" (.getMessage e))
                      (.printStackTrace e)))))]
    (.start thread)
    (.await ready)
    {:server server-socket :port port}))

(deftest bot-resolves-test
  (let [{:keys [server port]} (start-simple-mock
                               (fn [req]
                                 {:request_id (:request_id req)
                                  :resolved [{:conflict_id "conflict-1" :text "team"}]
                                  :unresolved ["conflict-2"]}))]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 2000)]
        (try
          (let [result (bot/call-bot! conn
                                      {:document_id 15
                                       :base_version 7
                                       :text "Hello world"
                                       :operations [{:operation_id "op-001"}]}
                                      {:conflicts [{:group_id 1}]}
                                      ["conflict-1" "conflict-2"])]
            (is (= {"conflict-1" "team"} (:resolved result)))
            (is (= #{"conflict-2"} (:unresolved result))))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))

(deftest bot-timeout-escalates-all-test
  (let [{:keys [server port]} (start-simple-mock
                               (fn [_] (Thread/sleep 5000) {}))]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 100)]
        (try
          (let [result (bot/call-bot! conn
                                      {:document_id 15
                                       :base_version 7
                                       :text "Hello world"
                                       :operations []}
                                      {:conflicts [{:group_id 1}]}
                                      ["conflict-1" "conflict-2"])]
            (is (= {} (:resolved result)))
            (is (= #{"conflict-1" "conflict-2"} (:unresolved result))))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))