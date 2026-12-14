(ns coeditor.realtime.state (:require [coeditor.db.documents :as db-docs]))
(defonce documents (atom {}))
(defonce locks (atom {}))
(defn document-lock [document-id]
  (or (get @locks document-id)
      (get (swap! locks #(if (contains? % document-id) % (assoc % document-id (Object.)))) document-id)))
(defn normalize-id [id] (long (if (string? id) (Long/parseLong id) id)))
(defn load-document! [ds document-id]
  (let [id (normalize-id document-id)]
    (or (get @documents id)
        (locking (document-lock id)
          (or (get @documents id)
              (let [row (db-docs/get-by-id ds id)]
                (when-not row (throw (ex-info "Документ не найден" {:error-code :document_not_found})))
                (let [doc {:id id :title (:title row) :content (or (:content row) "")
                           :revision 0 :db-version (long (or (:version row) 1))
                           :saved-revision 0 :dirty? false :history [] :participants {}}]
                  (swap! documents assoc id doc) doc)))))))
(defn update-document! [document-id f]
  (let [id (normalize-id document-id)]
    (locking (document-lock id)
      (let [current (get @documents id)]
        (when-not current (throw (ex-info "Документ не загружен" {:error-code :document_not_loaded})))
        (let [updated (f current)] (swap! documents assoc id updated) updated)))))
(defn remove-document! [document-id]
  (let [id (normalize-id document-id)] (swap! documents dissoc id) (swap! locks dissoc id)))
(defn add-participant! [document-id nickname participant]
  (update-document! document-id
                    #(assoc-in % [:participants nickname] participant)))

(defn remove-participant! [document-id nickname]
  (update-document! document-id
                    #(update % :participants dissoc nickname)))
(defn participants [document-id] (vals (:participants (get @documents (normalize-id document-id)))))
(defn- transform-position [index op]
  (let [p (:position op) d (:delete_length op) i (.length ^String (or (:insert_text op) "")) end (+ p d)]
    (cond (< index p) index (= d 0) (if (>= index p) (+ index i) index)
          (>= index end) (+ index (- i d)) :else (+ p i))))
(defn- history-after [doc base]
  (when (or (neg? base) (> base (:revision doc)))
    (throw (ex-info "Некорректная базовая ревизия" {:error-code :invalid_revision})))
  (filter #(> (:revision %) base) (:history doc)))
(defn transform-cursor-position [index op]
  (transform-position index op))

(defn apply-operation! [document-id {:keys [base_revision position delete_length insert_text op_id]} nickname]
  (let [id (normalize-id document-id)
        lock (document-lock id)]
    (locking lock
      (let [doc (get @documents id)]
        (when-not doc
          (throw (ex-info "Документ не загружен" {:error-code :document_not_loaded})))
        (if-let [existing (some #(when (= op_id (:op_id %)) %) (:history doc))]
          (assoc existing :duplicate true)
          (let [base (long (or base_revision -1))
              pos (long (or position -1))
              del (long (or delete_length 0))
              text (or insert_text "")
              _ (when-not (and (integer? base_revision)
                               (integer? position)
                               (integer? delete_length)
                               (string? insert_text)
                               (not (neg? pos))
                               (not (neg? del))
                               (or (pos? del) (seq text)))
                  (throw (ex-info "Некорректная операция" {:error-code :invalid_operation})))
              prior (history-after doc base)
              transformed-pos (reduce (fn [p op] (transform-position p op)) pos prior)
              transformed-end (reduce (fn [p op] (transform-position p op)) (+ pos del) prior)
              transformed-del (max 0 (- transformed-end transformed-pos))
              content (:content doc)
              _ (when (or (neg? transformed-pos) (> (+ transformed-pos transformed-del) (.length ^String content)))
                  (throw (ex-info "Операция выходит за границы документа" {:error-code :invalid_range})))
              next-content (str (subs content 0 transformed-pos) text (subs content (+ transformed-pos transformed-del)))
              next-revision (inc (:revision doc))
              canonical {:document_id id :op_id op_id :nickname nickname :revision next-revision
                         :position transformed-pos :delete_length transformed-del :insert_text text}
              updated (-> doc (assoc :content next-content :revision next-revision :dirty? true)
                          (update :history conj canonical))]
            (swap! documents assoc id updated)
            canonical))))))
