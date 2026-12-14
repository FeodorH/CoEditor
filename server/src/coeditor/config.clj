(ns coeditor.config
  (:require [clojure.edn :as edn] [clojure.java.io :as io]))
(defn- env [k] (System/getenv k))
(defn- parse-int [s] (when (seq s) (Long/parseLong s)))
(defn load-config []
  (let [base (with-open [r (io/reader (io/resource "config.edn"))]
               (edn/read (java.io.PushbackReader. r)))]
    (-> base
        (assoc-in [:server :port] (or (parse-int (env "COEDITOR_PORT")) (get-in base [:server :port])))
        (assoc-in [:db :jdbc-url] (or (env "COEDITOR_DB_URL") (get-in base [:db :jdbc-url])))
        (assoc-in [:db :user] (or (env "COEDITOR_DB_USER") (get-in base [:db :user])))
        (assoc-in [:db :password] (or (env "COEDITOR_DB_PASSWORD") (get-in base [:db :password])))
        (assoc-in [:persistence :interval-ms] (or (parse-int (env "COEDITOR_PERSISTENCE_INTERVAL_MS")) (get-in base [:persistence :interval-ms] 60000))))))
(defn validate-config! [cfg]
  (when-not (pos-int? (get-in cfg [:server :port])) (throw (ex-info "server.port должен быть > 0" {})))
  (when-not (pos-int? (get-in cfg [:persistence :interval-ms])) (throw (ex-info "persistence.interval-ms должен быть > 0" {})))
  (doseq [k [:jdbc-url :user :password]] (when-not (string? (get-in cfg [:db k])) (throw (ex-info (str "db." (name k) " обязателен") {})))) cfg)
