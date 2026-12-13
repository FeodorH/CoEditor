(ns submit-idempotency-test
  (:require [clojure.test :refer [deftest is testing]]
            [coeditor.db.batches :as batches]
            [coeditor.service.submit :as submit]))

(deftest simultaneous-same-batch-shares-one-queue-request-test
  (testing "Одновременная повторная отправка одного batch_id использует один promise"
    (with-redefs [batches/get-by-id (fn [_ _] nil)]
      (let [queued (promise)
            calls (atom 0)
            queue-submit (fn [_document-id _base-version _task-fn _group-fn _request]
                           (swap! calls inc)
                           queued)
            ctx {:ds :test}
            request {:document_id 42
                     :base_version 7
                     :batch_id "same-batch-id-test"
                     :operations [{:operation_id "op-1"
                                   :type "insert"
                                   :position 0
                                   :delete_length 0
                                   :insert_text "A"}]}
            first-result (submit/submit-changes! queue-submit ctx request)
            second-result (submit/submit-changes! queue-submit ctx request)]
        (is (identical? first-result second-result))
        (is (= 1 @calls))
        (deliver queued {:batch_id "same-batch-id-test" :version 8})
        (is (= {:batch_id "same-batch-id-test" :version 8}
               (deref first-result 2000 :timeout)))))))

(deftest same-batch-id-with-different-data-is-rejected-test
  (testing "Одинаковый batch_id с другим содержимым отклоняется до постановки в очередь"
    (with-redefs [batches/get-by-id (fn [_ _] nil)]
      (let [queued (promise)
            calls (atom 0)
            queue-submit (fn [_document-id _base-version _task-fn _group-fn _request]
                           (swap! calls inc)
                           queued)
            ctx {:ds :test}
            request {:document_id 43
                     :base_version 2
                     :batch_id "same-batch-id-different-data-test"
                     :operations [{:operation_id "op-1" :type "insert" :position 0
                                   :delete_length 0 :insert_text "A"}]}]
        (submit/submit-changes! queue-submit ctx request)
        (is (thrown? clojure.lang.ExceptionInfo
                     (submit/submit-changes! queue-submit ctx
                                             (assoc-in request [:operations 0 :insert_text] "B"))))
        (is (= 1 @calls))
        (deliver queued {:batch_id (:batch_id request) :version 3})))))
