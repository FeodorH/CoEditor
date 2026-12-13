(ns coeditor.service.submit
  (:require [coeditor.db.core :as db]
            [coeditor.db.documents :as docs]
            [coeditor.db.batches :as batches]
            [coeditor.db.conflicts :as conflicts]
            [coeditor.transport.worker :as worker]
            [coeditor.util.text :as text]
            [coeditor.util.ids :as ids]
            [clojure.tools.logging :as log]))


     (defn- do-submit-changes!
       [ctx {:keys [document_id batch_id base_version operations user_id]}]
       (let [{:keys [ds worker-conn]} ctx
             request-hash (str (hash [document_id base_version operations]))]
     
         (when-not worker-conn
           (throw (ex-info "worker_unavailable"
                           {:message "Prolog Worker не подключён"})))
     
         ;; Идемпотентность
         (when-let [existing (batches/get-by-id ds batch_id)]
           (if (= (:request_hash existing) request-hash)
             (:result_json existing)
             (throw (ex-info "batch_already_exists" {:batch_id batch_id}))))
     
         ;; Получаем исходный документ
         (let [doc (db/with-tx [tx]
                     (let [d (docs/lock-by-id tx document_id)]
                       (when-not d
                         (throw (ex-info "document_not_found"
                                         {:document_id document_id})))
                       (when-not (= base_version (:version d))
                         (throw (ex-info "version_conflict"
                                         {:expected (:version d)
                                          :got base_version})))
                       d))
     
               ;; Анализируем операции
               worker-result
               (worker/call-worker! worker-conn
                                    {:document_id document_id
                                     :user_id user_id
                                     :base_version base_version
                                     :text (:content doc)
                                     :operations operations})
     
               ;; Собираем текст и скорректированные позиции новых конфликтов
               final
               (text/build-final-text (:content doc) operations worker-result {})
     
               new-conflicts
               (mapv (fn [c]
                       (assoc c :conflict_id (str (random-uuid))))
                     (:conflicts final))
     
               conflict-ids (mapv :conflict_id new-conflicts)
     
               independent-ids (:independent_operation_ids worker-result)
     
               op-by-id (into {} (map (juxt :operation_id identity) operations))
     
               independent-ops
               (->> independent-ids
                    (map op-by-id)
                    (remove nil?))]
     
           ;; Сохраняем документ, позиции старых конфликтов и новые конфликты
           (db/with-tx [tx]
             (let [locked-doc (docs/lock-by-id tx document_id)]
     
               (when-not locked-doc
                 (throw (ex-info "document_not_found"
                                 {:document_id document_id})))
     
               (when-not (= base_version (:version locked-doc))
                 (throw (ex-info "version_conflict"
                                 {:expected (:version locked-doc)
                                  :got base_version})))
     
               ;; Сдвигаем позиции всех существующих неразрешённых конфликтов
               (let [existing-conflicts
                     (conflicts/list-by-document tx document_id "unresolved")]
     
                 (doseq [conflict existing-conflicts]
                   (let [new-position
                         (text/shift-position (:position conflict)
                                              independent-ops)]
                     (conflicts/update-position! tx
                                                 (:id conflict)
                                                 new-position))))
     
               ;; Обновляем документ
               (let [new-version
                     (:version
                      (docs/update-content! tx document_id (:content final)))
     
                     batch-result
                     {:version new-version
                      :content (:content final)
                      :processed_operation_ids
                      (:processed_operation_ids worker-result)
                      :created_conflict_ids conflict-ids}]
     
                 ;; Сохраняем результат пачки
                 (batches/insert! tx
                                  {:id batch_id
                                   :document_id document_id
                                   :request_hash request-hash
                                   :result_json batch-result})
     
                 ;; Сохраняем новые конфликты с уже скорректированными позициями
                 (when (seq new-conflicts)
                   (conflicts/insert-many!
                    tx
                    (mapv (fn [c]
                            {:id (:conflict_id c)
                             :document_id document_id
                             :batch_id batch_id
                             :position (:position c)
                             :original_text (:original_text c)
                             :operation_ids (:operation_ids c)
                             :variants (:variants c)
                             :status "unresolved"
                             :resolved_text nil
                             :resolved_by nil})
                          new-conflicts)))
     
                 batch-result))))))

(defn submit-changes!
  "Публичная точка входа. submit-fn — функция (fn [document-id task-fn] -> promise)."
  [submit-fn ctx request]
  (let [result-promise (submit-fn (:document_id request)
                                  #(do-submit-changes! ctx request))
        r @result-promise]
    (if (instance? Exception r)
      (throw r)
      r)))
