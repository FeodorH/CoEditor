(ns coeditor.util.ids
  (:import [java.util UUID]))
(defn new-uuid [] (str (UUID/randomUUID)))
(defn new-connection-id [] (str "conn-" (new-uuid)))
(defn new-event-id [] (str "evt-" (new-uuid)))
