(ns coeditor.db.core
  (:require [next.jdbc :as jdbc]
            [next.jdbc.connection :as conn]
            [migratus.core :as migratus]
            [clojure.tools.logging :as log]
            [coeditor.config :as config])
  (:import [com.zaxxer.hikari HikariDataSource]))

(defonce ^:private ds (atom nil))

(defn- make-datasource [{:keys [jdbc-url user password pool-size]}]
  (conn/->pool HikariDataSource
               {:jdbcUrl jdbc-url
                :username user
                :password password
                :maximumPoolSize (or pool-size 10)
                :minimumIdle 2}))

(defn start! [cfg]
  (let [{:keys [db]} cfg
        datasource (make-datasource db)]
    (reset! ds datasource)
    (log/info "Пул соединений с БД создан:" (:jdbc-url db))
    datasource))

(defn stop! []
  (when-let [d @ds]
    (.close d)
    (reset! ds nil)
    (log/info "Пул соединений с БД закрыт")))

(defn datasource []
  (or @ds
      (throw (ex-info "Datasource не инициализирован (start! не вызван)" {}))))

(defn run-migrations! [cfg]
  (let [{:keys [db]} cfg
        mig-config {:store :database
                    :migration-dir "migrations"
                    :db {:datasource (datasource)}}]
    (log/info "Применяю миграции...")
    (migratus/migrate mig-config)
    (log/info "Миграции применены")))

(defmacro with-tx
  "Выполняет body в транзакции. Символ tx доступен в body."
  [[tx-sym] & body]
  `(jdbc/with-transaction [~tx-sym (datasource)]
     ~@body))

(defn lock-document
  "Блокирует строку документа на время транзакции.
   Возвращает map документа или nil."
  [tx document-id]
  (jdbc/execute-one! tx
                     ["SELECT * FROM documents WHERE id = ? FOR UPDATE"
                      document-id]))