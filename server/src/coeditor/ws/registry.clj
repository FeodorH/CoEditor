(ns coeditor.ws.registry
  "In-memory реестр WebSocket-соединений и подписок на документы."
  (:require [clojure.tools.logging :as log]))

(defonce state (atom {:connections {}    ; connection_id → {:channel, :user_id, :document_id}
                      :by-document {}    ; document_id → #{connection_id}
                      }))

(defn register-connection!
  "Регистрирует новое соединение. Возвращает connection_id."
  [connection-id channel user-id]
  (swap! state assoc-in [:connections connection-id]
         {:channel channel :user_id user-id :document_id nil})
  connection-id)

(defn unregister-connection!
  "Удаляет соединение и все его подписки."
  [connection-id]
  (let [{:keys [document_id]} (get-in @state [:connections connection-id])]
    (swap! state update :connections dissoc connection-id)
    (when document_id
      (swap! state update-in [:by-document document_id] disj connection-id))
    (log/info "Соединение" connection-id "отключено")))

(defn set-document!
  "Устанавливает активный документ для соединения (подписка)."
  [connection-id document-id]
  (let [old-doc (get-in @state [:connections connection-id :document_id])]
    (when (and old-doc (not= old-doc document-id))
      (swap! state update-in [:by-document old-doc] disj connection-id))
    (swap! state assoc-in [:connections connection-id :document_id] document-id)
    (swap! state update-in [:by-document document-id] (fnil conj #{}) connection-id)))

(defn subscribers
  "Возвращает список соединений, подписанных на документ."
  [document-id]
  (get-in @state [:by-document document-id] #{}))

(defn connection-info [connection-id]
  (get-in @state [:connections connection-id]))