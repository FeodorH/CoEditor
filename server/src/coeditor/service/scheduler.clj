(ns coeditor.service.scheduler
  "Двухуровневая очередь задач:
   1. Группировка по (document-id, base-version) с окном сбора.
   2. Последовательная обработка групп для одного document-id."
  (:require [clojure.core.async :as async]
            [clojure.tools.logging :as log])
  (:import [java.util.concurrent ScheduledExecutorService Executors TimeUnit
            ScheduledFuture]))

;; ============================================================
;; Состояние
;; ============================================================

(defonce queues (atom {}))   ; document-id → channel
(defonce groups (atom {}))   ; [document-id base-version] → {:tasks [...] :timer ...}
(defonce scheduler-executor
  (Executors/newScheduledThreadPool
   4
   (reify java.util.concurrent.ThreadFactory
     (newThread [_ r]
       (doto (Thread. r)
         (.setDaemon true))))))

(def ^:dynamic *max-wait-ms* 500)
(def ^:dynamic *max-batch-size* 10)

;; ============================================================
;; Внешний уровень: очередь на document-id
;; ============================================================

(defn- start-worker!
  "Выделенный поток на document-id: читает канал и выполняет задачи последовательно."
  [ch]
  (async/thread
    (loop []
      (when-let [{:keys [task-fn result]} (async/<!! ch)]
        (try
          (deliver result (task-fn))
          (catch Exception e
            (log/error e "Ошибка выполнения задачи в очереди документа")
            (deliver result e)))
        (recur)))))

(defn- get-or-create-queue
  "Атомарно возвращает канал для document-id или создаёт новый."
  [document-id]
  (let [ch (async/chan 100)
        [_ new-map] (swap-vals! queues
                                (fn [m]
                                  (if (contains? m document-id)
                                    m
                                    (assoc m document-id ch))))
        winner (get new-map document-id)]
    (when (identical? ch winner)
      (start-worker! winner))
    winner))

;; ============================================================
;; Внутренний уровень: группировка
;; ============================================================

(defn- send-group-to-queue!
  "Отправляет закрытую группу в очередь документа.
   tasks — вектор {:task-fn :result}, group-task-fn — функция,
   принимающая вектор tasks и возвращающая вектор результатов."
  [document-id group-task-fn tasks]
  (let [ch (get-or-create-queue document-id)
        group-promise (promise)
        task-fn (fn []
                  (try
                    (let [results (group-task-fn tasks)]
                      ;; results — вектор, по одному на каждый task
                      (when-not (= (count results) (count tasks))
                        (log/warn "Количество результатов не совпадает с количеством задач"
                                  {:results (count results) :tasks (count tasks)}))
                      (doseq [[{:keys [result]} res] (map vector tasks results)]
                        (deliver result res))
                      nil)
                    (catch Exception e
                      (log/error e "Ошибка выполнения группы")
                      (doseq [{:keys [result]} tasks]
                        (deliver result e))
                      nil)))]
    (async/put! ch {:task-fn task-fn :result group-promise})
    group-promise))

(defn- close-group!
  "Закрывает группу: атомарно удаляет из groups и отправляет в очередь.
   Возвращает true, если группа была закрыта этим вызовом."
  [document-id base-version group-task-fn]
  (let [key [document-id base-version]
        [old _] (swap-vals! groups dissoc key)]
    (when-let [{:keys [tasks timer]} (get old key)]
      (when timer (.cancel ^ScheduledFuture timer false))
      (when (seq tasks)
        (send-group-to-queue! document-id group-task-fn tasks)
        (log/debug "Группа закрыта:" key "размер:" (count tasks)))
      true)))

(defn- schedule-close!
  [document-id base-version group-task-fn]
  (.schedule scheduler-executor
             ^Runnable (fn []
                         (try
                           (close-group! document-id base-version group-task-fn)
                           (catch Exception e
                             (log/error e "Ошибка при закрытии группы по таймауту"))))
             (long *max-wait-ms*)
             TimeUnit/MILLISECONDS))

(defn- add-to-group!
  [document-id base-version task group-task-fn]
  (let [key [document-id base-version]
        [old new-map] (swap-vals! groups
                                  (fn [m]
                                    (let [g (get m key)
                                          tasks (conj (:tasks g []) task)]
                                      (if (>= (count tasks) *max-batch-size*)
                                        (dissoc m key)  ; закроем по лимиту
                                        (assoc m key (assoc g :tasks tasks))))))
        group (get new-map key)]
    (if group
      ;; Группа ещё открыта — ставим таймер, если его нет
      (when-not (:timer group)
        (let [timer (schedule-close! document-id base-version group-task-fn)]
          (swap! groups
                 (fn [m]
                   (if-let [g (get m key)]
                     (assoc m key (assoc g :timer timer))
                     m)))))
      ;; Группа закрыта по лимиту — забираем ВСЕ задачи из old
      (let [old-group (get old key)
            old-tasks (:tasks old-group [])
            all-tasks (conj old-tasks task)]  ; добавляем текущую задачу
        (when (seq all-tasks)
          (send-group-to-queue! document-id group-task-fn all-tasks))))))

;; ============================================================
;; Публичный API
;; ============================================================

(defn submit-to-queue!
  [document-id base-version task-fn group-task-fn request]
  (let [result (promise)
         task {:task-fn task-fn :result result :request request}]
     (add-to-group! document-id base-version task group-task-fn)
     result))