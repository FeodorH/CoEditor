(ns scheduler-test
  (:require [clojure.test :refer [deftest is testing use-fixtures]]
            [coeditor.service.scheduler :as sched]))

(defn reset-scheduler-fixture [f]
  (sched/shutdown!)
  (reset! sched/groups {})
  (f)
  (sched/shutdown!))

(use-fixtures :each reset-scheduler-fixture)

(deftest single-task-test
  (testing "Одна задача — группа закрывается по таймауту"
    (let [group-task-fn (fn [tasks]
                          (mapv (fn [{:keys [task-fn]}]
                                  {:result-of (task-fn)})
                                tasks))
          p (sched/submit-to-queue! 1 5 (fn [] :a) group-task-fn)]
      (is (= {:result-of :a} (deref p 2000 :timeout))))))

(deftest two-tasks-same-version-test
  (testing "Две задачи одной версии — объединяются в одну группу"
    (let [group-task-fn (fn [tasks]
                          (mapv (fn [{:keys [task-fn]}]
                                  {:result-of (task-fn)})
                                tasks))
          p1 (sched/submit-to-queue! 1 5 (fn [] :a) group-task-fn)
          p2 (sched/submit-to-queue! 1 5 (fn [] :b) group-task-fn)]
      (is (= {:result-of :a} @p1))
      (is (= {:result-of :b} @p2)))))

(deftest different-versions-test
  (testing "Разные версии одного документа — разные группы"
    (let [calls (atom [])
          group-task-fn (fn [tasks]
                          (swap! calls conj (count tasks))
                          (mapv (fn [{:keys [task-fn]}] (task-fn)) tasks))
          p1 (sched/submit-to-queue! 1 5 (fn [] :v5) group-task-fn)
          p2 (sched/submit-to-queue! 1 6 (fn [] :v6) group-task-fn)]
      (is (= :v5 @p1))
      (is (= :v6 @p2))
      (is (= [1 1] @calls)))))   ; две группы по одной задаче

(deftest different-documents-test
  (testing "Разные документы — параллельно"
    (let [group-task-fn (fn [tasks]
                          (mapv (fn [{:keys [task-fn]}] (task-fn)) tasks))
          p1 (sched/submit-to-queue! 1 5 (fn [] :doc1) group-task-fn)
          p2 (sched/submit-to-queue! 2 5 (fn [] :doc2) group-task-fn)]
      (is (= :doc1 @p1))
      (is (= :doc2 @p2)))))

(deftest max-batch-size-test
  (testing "Достижение лимита закрывает группу немедленно"
    (binding [sched/*max-wait-ms* 5000
              sched/*max-batch-size* 3]
      (let [calls (atom [])
            group-task-fn (fn [tasks]
                            (swap! calls conj (count tasks))
                            (mapv (fn [{:keys [task-fn]}] (task-fn)) tasks))
            p1 (sched/submit-to-queue! 1 5 (fn [] :a) group-task-fn)
            p2 (sched/submit-to-queue! 1 5 (fn [] :b) group-task-fn)
            p3 (sched/submit-to-queue! 1 5 (fn [] :c) group-task-fn)]
        (is (= :a @p1))
        (is (= :b @p2))
        (is (= :c @p3))
        (is (= [3] @calls))))))   ; одна группа из трёх задач

(deftest group-error-propagates-test
  (testing "Ошибка в group-task-fn раздаётся всем задачам (как объект исключения)"
    (let [group-task-fn (fn [_tasks] (throw (ex-info "boom" {})))
          p1 (sched/submit-to-queue! 1 5 (fn [] :a) group-task-fn)
          p2 (sched/submit-to-queue! 1 5 (fn [] :b) group-task-fn)]
      (is (instance? clojure.lang.ExceptionInfo @p1))
      (is (instance? clojure.lang.ExceptionInfo @p2))
      (is (= "boom" (.getMessage @p1))))))
(deftest same-document-groups-are-serialized-test
  (testing "Закрытые группы одного документа обрабатываются последовательно"
    (binding [sched/*max-wait-ms* 100]
      (let [started (promise)
            release (promise)
            p1 (sched/submit-to-queue!
                77 5 (fn [] :unused)
                (fn [_tasks]
                  (deliver started true)
                  @release
                  [:v5])
                {:base_version 5})]
        (is (= true (deref started 2000 :timeout)))
        (let [p2 (sched/submit-to-queue!
                  77 6 (fn [] :unused)
                  (fn [_tasks] [:v6])
                  {:base_version 6})]
          (is (= :pending (deref p2 20 :pending)))
          (deliver release true)
          (is (= :v5 (deref p1 2000 :timeout)))
          (is (= :v6 (deref p2 2000 :timeout))))))))

(deftest queue-overflow-returns-error-test
  (testing "Переполнение очереди возвращает ошибку, а не оставляет promise незавершённым"
    (binding [sched/*max-wait-ms* 10
              sched/*max-queue-size* 1]
      (let [started (promise)
            release (promise)
            group-fn (fn [_tasks]
                       (deliver started true)
                       @release
                       [:done])
            p1 (sched/submit-to-queue! 88 1 (fn [] nil) group-fn {})]
        (is (= true (deref started 2000 :timeout)))
        ;; Первая группа уже выполняется, вторая занимает единственное место очереди.
        (let [p2 (sched/submit-to-queue! 88 2 (fn [] nil) (fn [_] [:queued]) {})]
          (Thread/sleep 100)
          (let [p3 (sched/submit-to-queue! 88 3 (fn [] nil) (fn [_] [:overflow]) {})]
            (is (instance? Throwable (deref p3 2000 :timeout)))
            (deliver release true)
            (is (= :done (deref p1 2000 :timeout)))
            (is (= :queued (deref p2 2000 :timeout)))))))))
