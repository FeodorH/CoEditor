(ns coeditor.service.scheduler
  "Очередь группирует запросы по [document-id base-version] и
   последовательно обрабатывает закрытые группы в пределах документа."
  (:require [clojure.tools.logging :as log])
  (:import [java.util.concurrent LinkedBlockingQueue TimeUnit Executors
            ScheduledFuture RejectedExecutionException ThreadPoolExecutor
            ThreadPoolExecutor$AbortPolicy]))

(defonce queues (atom {}))
(defonce groups (atom {}))
(defonce scheduler-executor
  (Executors/newScheduledThreadPool
   2
   (reify java.util.concurrent.ThreadFactory
     (newThread [_ runnable]
       (doto (Thread. runnable "coeditor-group-timer")
         (.setDaemon true))))))
(defonce ^:private state-lock (Object.))
(defonce ^:private queue-config (atom {:collection-timeout-ms 5000
                                      :max-batches-per-group 10
                                      :max-queued-groups-per-document 1000}))

;; Dynamic overrides are retained for existing tests.
(def ^:dynamic *max-wait-ms* nil)
(def ^:dynamic *max-batch-size* nil)
(def ^:dynamic *max-queue-size* nil)

(defn configure!
  "Настраивает очередь из секции :operation-queue конфигурации сервера."
  [cfg]
  (let [settings (merge @queue-config (:operation-queue cfg))]
    (doseq [[k v] settings]
      (when-not (and (integer? v) (pos? v))
        (throw (ex-info "Некорректная настройка очереди" {:setting k :value v}))))
    (reset! queue-config settings)
    settings))

(defn- setting [dynamic-value config-key]
  (or dynamic-value (get @queue-config config-key)))

(defn- deliver-error! [tasks error]
  (doseq [{:keys [result]} tasks]
    (deliver result error)))

(defn- get-document-queue! [document-id capacity]
  (or (get @queues document-id)
      (locking state-lock
        (or (get @queues document-id)
            (let [executor (ThreadPoolExecutor.
                            (int 1) (int 1) (long 60) TimeUnit/SECONDS
                            (LinkedBlockingQueue. (int capacity))
                            (reify java.util.concurrent.ThreadFactory
                              (newThread [_ runnable]
                                (doto (Thread. runnable (str "coeditor-document-" document-id))
                                  (.setDaemon true))))
                            (ThreadPoolExecutor$AbortPolicy.))]
              (.allowCoreThreadTimeOut executor true)
              (swap! queues assoc document-id executor)
              executor)))))

(defn- enqueue-group! [document-id tasks]
  (try
    (let [queue-capacity (:queue-capacity (first tasks))
          executor (get-document-queue! document-id queue-capacity)
          group-task-fn (:group-task-fn (first tasks))
          run-group (reify Runnable
                      (run [_]
                        (try
                          (let [results (group-task-fn tasks)]
                            (if (= (count results) (count tasks))
                              (doseq [[task result] (map vector tasks results)]
                                (deliver (:result task) result))
                              (deliver-error! tasks
                                              (ex-info "Количество результатов группы не совпадает с количеством запросов"
                                                       {:tasks (count tasks)
                                                        :results (count results)}))))
                          (catch Throwable e
                            (log/error e "Ошибка обработки группы" {:document-id document-id})
                            (deliver-error! tasks e)))))]
      (.execute ^ThreadPoolExecutor executor run-group)
      true)
    (catch RejectedExecutionException e
      (deliver-error! tasks
                      (ex-info "document_queue_full"
                               {:error-code :queue_full
                                :document_id document-id
                                :message "Очередь документа переполнена"}
                               e))
      false)
    (catch Throwable e
      (deliver-error! tasks e)
      false)))

(defn- close-group-locked! [key group-id]
  (when-let [group (get @groups key)]
    (when (= group-id (:group-id group))
      (swap! groups dissoc key)
      (when-let [^ScheduledFuture timer (:timer group)]
        (.cancel timer false))
      (when (seq (:tasks group))
      (log/info "QUEUE CLOSE"
                {:key key
                 :group-id group-id
                 :group-size (count (:tasks group))})
        (enqueue-group! (first key) (:tasks group))
        (log/debug "Группа закрыта" {:key key :size (count (:tasks group))}))
      true)))

(defn- schedule-close! [key group-id delay-ms]
  (.schedule scheduler-executor
             (reify Runnable
               (run [_]
                 (locking state-lock
                   (try
                     (close-group-locked! key group-id)
                     (catch Throwable e
                       (log/error e "Ошибка закрытия группы" {:key key}))))))
             (long delay-ms)
             TimeUnit/MILLISECONDS))

(defn- add-to-group! [document-id base-version task]
  (let [key [document-id base-version]]
    (locking state-lock
      (let [group (get @groups key)
            tasks (conj (vec (:tasks group)) task)
            max-size (setting *max-batch-size* :max-batches-per-group)]
        (log/info "QUEUE ADD"
                  {:key key
                   :group-exists? (boolean group)
                   :group-size (count (:tasks group))
                   :max-size max-size})
        (if group
          (if (>= (count tasks) max-size)
            (do
              (swap! groups dissoc key)
              (when-let [^ScheduledFuture timer (:timer group)]
                (.cancel timer false))
              (enqueue-group! document-id tasks)
              (log/debug "Группа закрыта по лимиту" {:key key :size (count tasks)}))
            (swap! groups assoc key (assoc group :tasks tasks)))
          (let [group-id (str (java.util.UUID/randomUUID))
                delay-ms (setting *max-wait-ms* :collection-timeout-ms)
                ;; Сначала регистрируем группу, затем таймер. Callback синхронизируется
                ;; на state-lock и не может закрыть другую группу с тем же ключом.
                initial {:group-id group-id :tasks tasks :timer nil}]
                (log/info "QUEUE CREATE"
                          {:key key
                           :group-id group-id
                           :delay-ms delay-ms})
            (swap! groups assoc key initial)
            (let [timer (schedule-close! key group-id delay-ms)]
              (swap! groups
                     (fn [m]
                       (if (= group-id (get-in m [key :group-id]))
                         (assoc-in m [key :timer] timer)
                         m))))))))))

(defn submit-to-queue!
  "Принимает запрос и возвращает promise с индивидуальным результатом.
   Поддерживает прежний четырёхаргументный API и расширенный API с request.
   group-task-fn вызывается один раз для всей группы и возвращает
   вектор результатов в порядке поступления запросов."
  ([document-id base-version task-fn group-task-fn]
   (submit-to-queue! document-id base-version task-fn group-task-fn {}))
  ([document-id base-version task-fn group-task-fn request]
   (let [result (promise)
         task {:task-fn task-fn
               :group-task-fn group-task-fn
               :queue-capacity (setting *max-queue-size* :max-queued-groups-per-document)
               :result result
               :request request}]
     (try
       (add-to-group! document-id base-version task)
       (catch Throwable e
         (deliver result e)))
     result)))

(defn shutdown!
  "Останавливает таймеры и очереди (для завершения приложения и тестов)."
  []
  (locking state-lock
    (doseq [[_ group] @groups]
      (when-let [^ScheduledFuture timer (:timer group)]
        (.cancel timer false)))
    (reset! groups {})
    (doseq [[_ executor] @queues]
      (.shutdownNow ^ThreadPoolExecutor executor))
    (reset! queues {})))
