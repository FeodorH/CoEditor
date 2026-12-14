(ns realtime-state-test
  (:require [clojure.test :refer [deftest is testing]]
            [coeditor.realtime.state :as state]))

(deftest transform-position-test
  (testing "insert before a delayed operation shifts its position"
    (is (= 8 (state/transform-cursor-position 5
             {:position 2 :delete_length 0 :insert_text "abc"}))))
  (testing "delete before a delayed operation shifts its position left"
    (is (= 4 (state/transform-cursor-position 8
             {:position 2 :delete_length 4 :insert_text ""}))))
  (testing "position inside a deleted range maps to its replacement end"
    (is (= 4 (state/transform-cursor-position 3
             {:position 2 :delete_length 4 :insert_text "xx"})))))
