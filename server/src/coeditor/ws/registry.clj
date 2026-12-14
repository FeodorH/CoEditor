(ns coeditor.ws.registry (:require [clojure.string :as str]))
(defonce state (atom {:connections {} :by-document {} :nicknames {}}))
(defn register-connection! [connection-id channel]
  (swap! state assoc-in [:connections connection-id] {:channel channel :nickname nil :document-id nil})
  connection-id)
(defn connection-info [connection-id] (get-in @state [:connections connection-id]))
(defn nickname-owner [nickname] (get-in @state [:nicknames nickname]))
(defn join-session! [connection-id nickname]
  (let [nickname (str/trim (str nickname))]
    (when (empty? nickname) (throw (ex-info "Ник не может быть пустым" {:error-code :invalid_nickname})))
    (when (> (count nickname) 32) (throw (ex-info "Ник должен содержать не более 32 символов" {:error-code :invalid_nickname})))
    (let [owner (nickname-owner nickname)]
      (when (and owner (not= owner connection-id))
        (throw (ex-info "Этот ник уже используется активным пользователем" {:error-code :nickname_taken})))
      (when-let [old (:nickname (connection-info connection-id))]
        (when (not= old nickname)
          (throw (ex-info "Ник уже выбран для этого подключения" {:error-code :session_already_joined}))))
      (swap! state (fn [s] (-> s
                               (assoc-in [:connections connection-id :nickname] nickname)
                               (assoc-in [:nicknames nickname] connection-id))))
      nickname)))
(defn set-document! [connection-id document-id]
  (let [old (get-in @state [:connections connection-id :document-id])]
    (when old (swap! state update-in [:by-document old] disj connection-id))
    (swap! state assoc-in [:connections connection-id :document-id] document-id)
    (swap! state update-in [:by-document document-id] (fnil conj #{}) connection-id)))
(defn clear-document! [connection-id]
  (let [old (get-in @state [:connections connection-id :document-id])]
    (when old (swap! state update-in [:by-document old] disj connection-id))
    (swap! state assoc-in [:connections connection-id :document-id] nil)
    old))
(defn subscribers [document-id] (get-in @state [:by-document document-id] #{}))
(defn unregister-connection! [connection-id]
  (let [info (connection-info connection-id)]
    (when-let [doc (:document-id info)] (swap! state update-in [:by-document doc] disj connection-id))
    (when-let [nickname (:nickname info)] (swap! state update :nicknames dissoc nickname))
    (swap! state update :connections dissoc connection-id)
    info))
