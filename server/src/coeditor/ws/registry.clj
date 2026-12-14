(ns coeditor.ws.registry
  "In-memory реестр WebSocket-соединений и подписок на документы."
  (:require [clojure.tools.logging :as log]))

(defonce state (atom {:connections {}    ; connection_id → {:channel, :user_id, :document_id, :role}
                      :by-document {}    ; document_id → #{connection_id}
                      :bot-connection nil}))

(defn register-connection!
  "Регистрирует новое соединение. Возвращает connection_id."
  [connection-id channel user-id]
  (swap! state assoc-in [:connections connection-id]
         {:channel channel :user_id user-id :document_id nil :role :user})
  connection-id)

(defn unregister-connection!
  "Удаляет соединение и все его подписки."
  [connection-id]
  (let [{:keys [document_id]} (get-in @state [:connections connection-id])]
    (swap! state (fn [s]
                   (cond-> (update s :connections dissoc connection-id)
                     (= connection-id (:bot-connection s)) (assoc :bot-connection nil))))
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

(defn register-bot!
  "Помечает соединение как Bot Agent. Возвращает true, если регистрация успешна."
  [connection-id]
  (when (get-in @state [:connections connection-id])
    (swap! state (fn [s]
                   (let [previous (:bot-connection s)
                         s (if (and previous (not= previous connection-id))
                             (assoc-in s [:connections previous :role] :user)
                             s)]
                     (-> s
                         (assoc-in [:connections connection-id :role] :bot)
                         (assoc :bot-connection connection-id)))))
    true))

(defn bot-connection []
  (let [cid (:bot-connection @state)]
    (when (get-in @state [:connections cid]) cid)))

(defn bot-connection? [connection-id]
  (= :bot (get-in @state [:connections connection-id :role])))
