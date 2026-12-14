(ns coeditor.ws.events
  (:require [org.httpkit.server :as http]
            [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.ws.registry :as registry]
            [coeditor.util.ids :as ids]))
(defn send-to-connection! [connection-id event]
  (when-let [channel (:channel (registry/connection-info connection-id))]
    (try (http/send! channel (json/generate-string event)) true
         (catch Exception e (log/warn e "Не удалось отправить событие" connection-id) false))))
(defn broadcast! [document-id event]
  (doseq [cid (registry/subscribers document-id)] (send-to-connection! cid event)))
(defn event [type payload]
  {:type type :event_id (ids/new-event-id) :payload payload})
(defn operation! [document-id payload] (broadcast! document-id (event "document.operation" payload)))
(defn cursor! [document-id payload]
  (doseq [cid (registry/subscribers document-id)]
    (when (not= (:nickname payload) (:nickname (registry/connection-info cid)))
      (send-to-connection! cid (event "presence.cursor" payload)))))
(defn presence! [document-id type payload] (broadcast! document-id (event type payload)))
