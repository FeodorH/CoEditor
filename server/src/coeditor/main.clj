(ns coeditor.main
  (:require [coeditor.config :as config]
            [coeditor.db.core :as db]
            [coeditor.ws.server :as ws]
            [coeditor.ws.router :as router]
            [coeditor.service.persistence :as persistence]
            [clojure.tools.logging :as log])
  (:gen-class))
(defn -main [& _]
  (let [cfg (config/validate-config! (config/load-config))]
    (log/info "Запуск CoEditor realtime server")
    (let [ds (db/start! cfg)]
      (db/run-migrations! cfg)
      (router/init! {:ds ds})
      (let [persistence-control (persistence/start! ds (get-in cfg [:persistence :interval-ms]))
            stop-http (ws/start! (get-in cfg [:server :port]))]
        (log/info "WebSocket слушает порт" (get-in cfg [:server :port]))
        (.addShutdownHook (Runtime/getRuntime)
          (Thread. (fn []
                     (log/info "Остановка сервера: сохраняю изменения")
                     (try ((:stop persistence-control)) (catch Exception e (log/error e "Ошибка финального сохранения")))
                     (try (stop-http) (catch Exception _))
                     (db/stop!))))
        @(promise)))))
