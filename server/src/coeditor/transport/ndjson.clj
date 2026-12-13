(ns coeditor.transport.ndjson
  "Низкоуровневый TCP-клиент для обмена сообщениями в формате NDJSON.
   Потокобезопасен: один экземпляр соединения используется разными потоками
   через locking."
  (:require [clojure.tools.logging :as log])
  (:import [java.net Socket InetSocketAddress]
           [java.io BufferedReader InputStreamReader BufferedWriter OutputStreamWriter]
           [java.nio.charset StandardCharsets]))

(defrecord Connection [socket reader writer timeout-ms])

(defn connect
  "Открывает TCP-соединение.
   Возвращает Connection или бросает исключение, если не удалось подключиться."
  [host port timeout-ms]
  (try
    (let [socket (Socket.)]
      (.connect socket (InetSocketAddress. host (int port)) (int timeout-ms))
      (.setSoTimeout socket (int timeout-ms))
      (let [reader (BufferedReader. (InputStreamReader. (.getInputStream socket) StandardCharsets/UTF_8))
            writer (BufferedWriter. (OutputStreamWriter. (.getOutputStream socket) StandardCharsets/UTF_8))]
        (log/info "Установлено TCP-соединение с" host ":" port)
        (->Connection socket reader writer timeout-ms)))
    (catch Exception e
      (log/error e "Не удалось подключиться к" host ":" port)
      (throw (ex-info "Ошибка подключения по TCP"
                      {:host host :port port}
                      e)))))

(defn close!
  "Закрывает соединение. Безопасно вызывать несколько раз."
  [^Connection conn]
  (when-let [^Socket s (:socket conn)]
    (try
      (.close s)
      (log/info "TCP-соединение закрыто")
      (catch Exception e
        (log/warn e "Ошибка при закрытии TCP-соединения")))))

(defn send!
  "Отправляет строку в соединение, добавляя \n в конце."
  [^Connection conn ^String line]
  (locking conn
    (let [^BufferedWriter w (:writer conn)]
      (try
        (.write w line)
        (.newLine w)
        (.flush w)
        (catch Exception e
          (log/error e "Ошибка отправки по TCP")
          (throw (ex-info "Ошибка отправки по TCP" {:line line} e)))))))

(defn recv!
  "Читает одну строку из соединения (до \n).
   Бросает исключение при таймауте или разрыве соединения."
  [^Connection conn]
  (locking conn
    (let [^BufferedReader r (:reader conn)]
      (try
        (let [line (.readLine r)]
          (if (nil? line)
            (throw (ex-info "Соединение закрыто удалённой стороной" {}))
            line))
        (catch java.net.SocketTimeoutException e
          (log/error e "Таймаут чтения из TCP-соединения")
          (throw (ex-info "Таймаут чтения" {} e)))
        (catch Exception e
          (log/error e "Ошибка чтения из TCP-соединения")
          (throw (ex-info "Ошибка чтения" {} e)))))))

(defn call!
  "Синхронный запрос-ответ: отправляет запрос, ждёт ответ.
   Возвращает строку ответа."
  [^Connection conn ^String request]
  ;; Блокируем всё взаимодействие целиком: иначе два потока могут
  ;; отправить запросы A/B, а ответы прочитать в порядке B/A.
  ;; locking использует reentrant monitor, поэтому вложенные locking
  ;; внутри send! и recv! безопасны.
  (locking conn
    (send! conn request)
    (recv! conn)))