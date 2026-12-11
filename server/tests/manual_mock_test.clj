(ns manual-mock-test)(ns manual-mock-test
  (:require [coeditor.transport.ndjson :as ndjson]
            [cheshire.core :as json])
  (:import [java.net ServerSocket]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

(defonce server (atom nil))
(defonce mock-thread (atom nil))

(defn start-mock! []
  (let [s (ServerSocket. 0)
        port (.getLocalPort s)
        t (Thread.
           (fn []
             (println "=== MOCK: waiting on port" port "===")
             (try
               (let [client (.accept s)]
                 (println "=== MOCK: accepted connection ===")
                 (with-open [r (BufferedReader. (InputStreamReader. (.getInputStream client) StandardCharsets/UTF_8))
                             w (BufferedWriter. (OutputStreamWriter. (.getOutputStream client) StandardCharsets/UTF_8))]
                   (let [line (.readLine r)]
                     (println "=== MOCK: received:" line)
                     (.write w "{\"request_id\":\"test\",\"resolved\":[{\"conflict_id\":\"c1\",\"text\":\"ok\"}],\"unresolved\":[]}")
                     (.newLine w)
                     (.flush w)
                     (println "=== MOCK: responded ==="))))
               (catch Exception e
                 (println "=== MOCK ERROR ===" (.getMessage e))))))]
    (.start t)
    (reset! server s)
    (reset! mock-thread t)
    (println "=== MOCK PORT:" port "===")
    port))

(defn stop-mock! []
  (when-let [s @server]
    (.close s)
    (reset! server nil)))