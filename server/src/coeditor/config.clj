(ns coeditor.config
  (:require [clojure.edn :as edn]
            [clojure.java.io :as io]
            [clojure.string :as str]))

(defn- read-edn [path]
  (with-open [r (io/reader (io/resource path))]
    (edn/read (java.io.PushbackReader. r))))

(defn- env [k]
  (System/getenv k))

(defn- parse-int [s] (when s (Long/parseLong s)))

(defn load-config
  "Читает config.edn из resources и накладывает env-overrides.
   Возвращает map с keyword-ключами."
  []
  (let [base (read-edn "config.edn")]
    (-> base
        (assoc-in [:server :port]
                  (or (parse-int (env "COEDITOR_PORT"))
                      (get-in base [:server :port])))
        (assoc-in [:db :jdbc-url]
                  (or (env "COEDITOR_DB_URL")
                      (get-in base [:db :jdbc-url])))
        (assoc-in [:db :user]
                  (or (env "COEDITOR_DB_USER")
                      (get-in base [:db :user])))
        (assoc-in [:db :password]
                  (or (env "COEDITOR_DB_PASSWORD")
                      (get-in base [:db :password])))
        (assoc-in [:worker :host]
                  (or (env "COEDITOR_WORKER_HOST")
                      (get-in base [:worker :host])))
        (assoc-in [:worker :port]
                  (or (parse-int (env "COEDITOR_WORKER_PORT"))
                      (get-in base [:worker :port])))
        (assoc-in [:worker :timeout-ms]
                  (or (parse-int (env "COEDITOR_WORKER_TIMEOUT_MS"))
                      (get-in base [:worker :timeout-ms])))
        (assoc-in [:operation-queue :collection-timeout-ms]
                  (or (parse-int (env "COEDITOR_QUEUE_TIMEOUT_MS"))
                      (get-in base [:operation-queue :collection-timeout-ms] 500)))
        (assoc-in [:operation-queue :max-batches-per-group]
                  (or (parse-int (env "COEDITOR_QUEUE_MAX_BATCHES"))
                      (get-in base [:operation-queue :max-batches-per-group] 10)))
        (assoc-in [:operation-queue :max-queued-groups-per-document]
                  (or (parse-int (env "COEDITOR_QUEUE_CAPACITY"))
                      (get-in base [:operation-queue :max-queued-groups-per-document] 1000))))))

(defn validate-config!
  "Проверяет, что обязательные поля заданы. Бросает ex-info при ошибке."
  [cfg]
  (doseq [[path pred msg] [[[:db :jdbc-url] string? "db.jdbc-url обязателен"]
                           [[:db :user]     string? "db.user обязателен"]
                           [[:db :password] string? "db.password обязателен"]
                           [[:server :port] pos-int? "server.port должен быть > 0"]
                           [[:worker :port] pos-int? "worker.port должен быть > 0"]
                           [[:worker :timeout-ms] pos-int? "worker.timeout-ms должен быть > 0"]
                           [[:operation-queue :collection-timeout-ms] pos-int? "operation-queue.collection-timeout-ms должен быть > 0"]
                           [[:operation-queue :max-batches-per-group] pos-int? "operation-queue.max-batches-per-group должен быть > 0"]
                           [[:operation-queue :max-queued-groups-per-document] pos-int? "operation-queue.max-queued-groups-per-document должен быть > 0"]]]
    (let [v (get-in cfg path)]
      (when-not (pred v)
        (throw (ex-info (str "Неверная конфигурация: " msg)
                        {:path path :value v})))))
  cfg)