(ns ndjson-test
  (:require [clojure.test :refer [deftest is testing]]
            [cheshire.core :as json]
            [coeditor.transport.ndjson :as ndjson])
  (:import [java.net ServerSocket]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

(defn start-test-server
  "Запускает TCP-сервер на случайном порту, который читает строку и отвечает handler-fn."
  [handler-fn]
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
                                (.write w (handler-fn line))
                                (.newLine w)
                                (.flush w)
                                (recur)))))))
                    (catch Exception _))))]
    (.start thread)
    {:server server-socket :port port :thread thread}))

(deftest simple-echo-test
  (let [{:keys [server port]} (start-test-server
                               (fn [line]
                                 (let [data (json/parse-string line true)]
                                   (json/generate-string {:echo (:msg data)}))))]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 2000)]
        (try
          (testing "Отправка и получение JSON"
            (let [resp (ndjson/call! conn (json/generate-string {:msg "hello"}))
                  parsed (json/parse-string resp true)]
              (is (= "hello" (:echo parsed)))))
          (testing "Повторное использование соединения"
            (let [resp (ndjson/call! conn (json/generate-string {:msg "world"}))
                  parsed (json/parse-string resp true)]
              (is (= "world" (:echo parsed)))))
          (finally
            (ndjson/close! conn))))
      (finally
        (.close server)))))


(deftest concurrent-call-test
  (let [{:keys [server port]} (start-test-server
                               (fn [line]
                                 (Thread/sleep 5)
                                 (let [data (json/parse-string line true)]
                                   (json/generate-string {:echo (:msg data)}))))]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 5000)]
        (try
          (let [start (promise)
                calls (mapv (fn [n]
                              (future
                                @start
                                (let [message (str "request-" n)
                                      response (ndjson/call! conn
                                                            (json/generate-string {:msg message}))]
                                  (:echo (json/parse-string response true)))))
                            (range 20))]
            (deliver start true)
            (is (= (sort (mapv #(str "request-" %) (range 20)))
                   (sort (mapv deref calls)))))
          (finally
            (ndjson/close! conn))))
      (finally
        (.close server)))))

(deftest timeout-test
  (let [{:keys [server port]} (start-test-server (fn [_] (Thread/sleep 5000) "{}"))]
    (try
      (let [conn (ndjson/connect "127.0.0.1" port 100)]
        (try
          (is (thrown? clojure.lang.ExceptionInfo
                       (ndjson/call! conn "{\"msg\":\"test\"}")))
          (finally (ndjson/close! conn))))
      (finally (.close server)))))