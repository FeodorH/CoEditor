(ns text-test
  (:require [clojure.test :refer [deftest is testing]]
            [coeditor.util.text :as t]))

(deftest length-cp-test
  (is (= 5 (t/length-cp "Hello")))
  (is (= 1 (t/length-cp "😀")))   ; эмодзи — 1 code point
  (is (= 3 (t/length-cp "a😀b")))
  (is (= 0 (t/length-cp ""))))

(deftest apply-operation-test
  (testing "insert"
    (is (= "Hello world!" (t/apply-operation "Hello world"
                                             {:type "insert" :position 11
                                              :delete_length 0 :insert_text "!"}))))
  (testing "delete"
    (is (= "Hello " (t/apply-operation "Hello world"
                                       {:type "delete" :position 6
                                        :delete_length 5 :insert_text ""}))))
  (testing "replace"
    (is (= "Hello team" (t/apply-operation "Hello world"
                                           {:type "replace" :position 6
                                            :delete_length 5 :insert_text "team"})))))

(def example
  {:text "Hello world"
   :operations
   [{:operation_id "op-001" :type "replace" :position 6 :delete_length 5 :insert_text "team"}
    {:operation_id "op-002" :type "replace" :position 6 :delete_length 5 :insert_text "everyone"}
    {:operation_id "op-003" :type "insert"  :position 11 :delete_length 0 :insert_text "!"}]
   :worker
   {:independent_operation_ids ["op-003"]
    :conflicts [{:position 6
                 :original_text "world"
                 :variants [{:operation_id "op-001" :text "team"}
                            {:operation_id "op-002" :text "everyone"}]}]}})

(deftest build-final-text-unresolved
  (let [{:keys [content]} (t/build-final-text (:text example)
                                              (:operations example)
                                              (:worker example)
                                              {})]
    (is (= "Hello world!" content))))

(deftest build-final-text-resolved
  (let [{:keys [content]} (t/build-final-text (:text example)
                                              (:operations example)
                                              (:worker example)
                                              {0 "team"})]
    (is (= "Hello team!" content))))

(deftest build-final-text-deleted
  (let [{:keys [content]} (t/build-final-text (:text example)
                                              (:operations example)
                                              (:worker example)
                                              {0 ""})]
    (is (= "Hello !" content))))

(deftest build-final-text-two-conflicts
  ;; Два конфликта: проверяем пересчёт позиции второго
  (let [text "A B C"
        operations []
        worker {:independent_operation_ids []
                :conflicts [{:position 2 :original_text "B"
                             :variants []}
                            {:position 4 :original_text "C"
                             :variants []}]}]
    ;; Первый конфликт заменяем на "BBB" (длина 3, было 1, delta +2)
    ;; Второй конфликт должен быть найден в позиции 4+2=6
    (let [{:keys [content]} (t/build-final-text text operations worker {0 "BBB" 1 "CC"})]
      (is (= "A BBB CC" content)))))

(deftest build-final-text-validates-nil
  (is (thrown? clojure.lang.ExceptionInfo
               (t/build-final-text (:text example)
                                   (:operations example)
                                   (:worker example)
                                   {0 nil}))))

(deftest build-final-text-rejects-overlap
  (is (thrown? clojure.lang.ExceptionInfo
               (t/build-final-text "Hello world"
                                   [{:operation_id "op-001" :type "insert" :position 7
                                     :delete_length 0 :insert_text "x"}]
                                   {:independent_operation_ids ["op-001"]
                                    :conflicts [{:position 6 :original_text "world" :variants []}]}
                                   {}))))