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
        (assoc-in [:bot :host]
                  (or (env "COEDITOR_BOT_HOST")
                      (get-in base [:bot :host])))
        (assoc-in [:bot :port]
                  (or (parse-int (env "COEDITOR_BOT_PORT"))
                      (get-in base [:bot :port]))))))

(defn validate-config!
  "Проверяет, что обязательные поля заданы. Бросает ex-info при ошибке."
  [cfg]
  (doseq [[path pred msg] [[[:db :jdbc-url] string? "db.jdbc-url обязателен"]
                           [[:db :user]     string? "db.user обязателен"]
                           [[:db :password] string? "db.password обязателен"]
                           [[:server :port] pos-int? "server.port должен быть > 0"]
                           [[:worker :port] pos-int? "worker.port должен быть > 0"]
                           [[:bot :port]    pos-int? "bot.port должен быть > 0"]]]
    (let [v (get-in cfg path)]
      (when-not (pred v)
        (throw (ex-info (str "Неверная конфигурация: " msg)
                        {:path path :value v})))))
  cfg)