(ns coeditor.core
  (:require [coeditor.config :as config]
            [coeditor.db.core :as db]
            [clojure.tools.logging :as log])
  (:gen-class))

(defn -main [& _args]
  (let [cfg (-> (config/load-config)
                (config/validate-config!))]
    (log/info "Запуск CoEditor Server...")
    (db/start! cfg)
    (db/run-migrations! cfg)
    (log/info "Сервер готов. Ожидание подключений (заглушка).")
    ;; TODO: WS-сервер, TCP-клиенты, scheduler
    @(promise)))