(ns coeditor.service.scheduler
  "Очередь задач на document_id. Гарантирует последовательную обработку
   submit_changes для одного документа. Задачи на разных документах
   выполняются параллельно (отдельный поток на документ)."
  (:require [clojure.core.async :as async]
            [clojure.tools.logging :as log]))

(defonce queues (atom {}))

(defn- start-worker!
  "Запускает выделенный поток, который читает канал и выполняет задачи
   последовательно. Для каждого документа — свой поток."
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
  "Атомарно возвращает существующий канал для document_id или создаёт новый.
   Запускает worker только для «победителя» гонки."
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

(defn submit-to-queue!
  "Отправляет задачу в очередь документа. Возвращает promise с результатом.
   task-fn — функция без аргументов, возвращающая результат."
  [document-id task-fn]
  (let [ch (get-or-create-queue document-id)
        result (promise)]
    (async/put! ch {:task-fn task-fn :result result})
    result))