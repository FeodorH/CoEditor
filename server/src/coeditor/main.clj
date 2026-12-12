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
  (try
    (ndjson/connect host port timeout-ms)
    (catch Exception e
      (log/warn e (str name " недоступен..."))
      nil)))

(defn -main [& _args]
  (let [cfg (-> (config/load-config)
                (config/validate-config!))]
    (log/info "Запуск CoEditor Server...")
    (let [ds (db/start! cfg)]
      (db/run-migrations! cfg)
      (let [bot-conn (safe-connect (get-in cfg [:bot :host])
                                   (get-in cfg [:bot :port])
                                   (get-in cfg [:bot :timeout-ms] 15000)
                                   "Bot")]
        (router/init! {:ds ds
                       :bot-conn bot-conn
                       :submit-fn scheduler/submit-to-queue!})
        (ws/start! (get-in cfg [:server :port]))
        (log/info "Сервер готов. WebSocket слушает порт" (get-in cfg [:server :port]))
        @(promise)))))