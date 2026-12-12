(ns scheduler-test
  (:require [clojure.test :refer [deftest is]]
            [coeditor.service.scheduler :as sched]))

(deftest sequential-execution-test
  (let [results (atom [])
        p1 (sched/submit-to-queue! 1 (fn [] (Thread/sleep 100) (swap! results conj :a) :a))
        p2 (sched/submit-to-queue! 1 (fn [] (swap! results conj :b) :b))]
    (is (= :a @p1))
    (is (= :b @p2))
    (is (= [:a :b] @results))))

(deftest parallel-different-documents-test
  (let [p1 (sched/submit-to-queue! 1 (fn [] (Thread/sleep 100) :a))
        p2 (sched/submit-to-queue! 2 (fn [] :b))]
    (is (= :a @p1))
    (is (= :b @p2))))
