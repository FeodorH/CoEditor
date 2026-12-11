(ns coeditor.util.ids
  (:import [java.util UUID]))

(defn new-uuid []
  (str (UUID/randomUUID)))

(defn new-user-id []
  (str "user-" (new-uuid)))

(defn new-connection-id []
  (str "conn-" (new-uuid)))

(defn new-request-id []
  (str "req-" (new-uuid)))

(defn new-conflict-id []
  (str "conflict-" (new-uuid)))

(defn new-event-id []
  (str "evt-" (new-uuid)))