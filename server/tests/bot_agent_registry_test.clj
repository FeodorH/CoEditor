(ns bot-agent-registry-test
  (:require [clojure.test :refer [deftest is use-fixtures]]
            [coeditor.ws.registry :as registry]))

(use-fixtures :each
  (fn [test-fn]
    (reset! registry/state {:connections {} :by-document {} :bot-connection nil})
    (try (test-fn)
         (finally
           (reset! registry/state {:connections {} :by-document {} :bot-connection nil})))))

(deftest bot-registration-and-disconnect-test
  (registry/register-connection! "bot-connection" :channel "bot-user")
  (is (true? (registry/register-bot! "bot-connection")))
  (is (= "bot-connection" (registry/bot-connection)))
  (is (true? (registry/bot-connection? "bot-connection")))
  (registry/unregister-connection! "bot-connection")
  (is (nil? (registry/bot-connection)))
  (is (false? (registry/bot-connection? "bot-connection"))))
