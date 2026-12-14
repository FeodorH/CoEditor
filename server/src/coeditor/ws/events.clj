(ns coeditor.ws.events
  (:require [org.httpkit.server :as http]
            [cheshire.core :as json]
            [clojure.tools.logging :as log]
            [coeditor.ws.registry :as registry]
            [coeditor.util.ids :as ids]))

(defn- broadcast-to-document [document-id event]
  (doseq [cid (registry/subscribers document-id)]
    (when-let [{:keys [channel]} (registry/connection-info cid)]
      (try
        (http/send! channel (json/generate-string event))
        (catch Exception e
          (log/warn e "Не удалось отправить событие" cid))))))

(defn send-to-connection [connection-id event]
  (when-let [{:keys [channel]} (registry/connection-info connection-id)]
    (try
      (http/send! channel (json/generate-string event))
      true
      (catch Exception e
        (log/warn e "Не удалось отправить событие соединению" connection-id)
        false))))

(defn bot-conflict-assigned [connection-id document-id conflict]
  (send-to-connection connection-id
                      {:type "bot.conflict_assigned"
                       :event_id (ids/new-event-id)
                       :payload {:document_id document-id
                                 :conflict_id (:id conflict)
                                 :conflict (select-keys conflict [:original_text :variants])}}))

(defn document-updated [document-id version content updated-by]
  (broadcast-to-document document-id
                         {:type "document.updated"
                          :event_id (ids/new-event-id)
                          :payload {:document_id document-id
                                    :version version
                                    :content content
                                    :updated_by updated-by}}))

(defn conflict-created [document-id conflicts]
  (broadcast-to-document document-id
                         {:type "conflict.created"
                          :event_id (ids/new-event-id)
                          :payload {:document_id document-id
                                    :conflicts conflicts}}))

(defn conflict-resolved
  [document-id conflict-id version resolution-text resolved-by]
  (broadcast-to-document document-id
                         {:type "conflict.resolved"
                          :event_id (ids/new-event-id)
                          :payload {:document_id document-id
                                    :conflict_id conflict-id
                                    :version version
                                    :resolution_text resolution-text
                                    :resolved_by resolved-by}}))

(defn participant-joined [document-id user-id]
  (broadcast-to-document document-id
                         {:type "participant.joined"
                          :event_id (ids/new-event-id)
                          :payload {:document_id document-id :user_id user-id}}))

(defn participant-left [document-id user-id]
  (broadcast-to-document document-id
                         {:type "participant.left"
                          :event_id (ids/new-event-id)
                          :payload {:document_id document-id :user_id user-id}}))
