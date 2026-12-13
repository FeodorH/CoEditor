(ns coeditor.main
  (:require [coeditor.config :as config]
            [coeditor.db.core :as db]
            [coeditor.transport.ndjson :as ndjson]
            [coeditor.ws.server :as ws]
            [coeditor.ws.router :as router]
            [coeditor.service.scheduler :as scheduler]
            [clojure.tools.logging :as log])
  (:gen-class))

(defn- safe-connect [host port timeout-ms name]
  ;; Worker может запуститься чуть позже контейнера сервера.
  (loop [attempt 1]
    (let [result (try
                   {:connection (ndjson/connect host port timeout-ms)}
                   (catch Exception e {:error e}))]
      (if-let [conn (:connection result)]
        conn
        (if (< attempt 30)
          (do
            (Thread/sleep 1000)
            (recur (inc attempt)))
          (do
            (log/warn (:error result) (str name " недоступен после 30 попыток"))
            nil))))))

(defn -main [& _args]
  (let [cfg (-> (config/load-config)
                (config/validate-config!))]
    (log/info "Запуск CoEditor Server...")
    (let [ds (db/start! cfg)]
      (db/run-migrations! cfg)
      (let [worker-conn (safe-connect (get-in cfg [:worker :host])
                                      (get-in cfg [:worker :port])
                                      (get-in cfg [:worker :timeout-ms] 15000)
                                      "Prolog Worker")]
        (router/init! {:ds ds
                       :worker-conn worker-conn
                       :submit-fn scheduler/submit-to-queue!})
        (ws/start! (get-in cfg [:server :port]))
        (log/info "Сервер готов. WebSocket слушает порт" (get-in cfg [:server :port]))
        @(promise)))))