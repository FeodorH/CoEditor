(ns coeditor.service.submit
  (:require [coeditor.db.core :as db]
            [coeditor.db.documents :as docs]
            [coeditor.db.batches :as batches]
            [coeditor.db.conflicts :as conflicts]
            [coeditor.transport.worker :as worker]
            [coeditor.util.text :as text]
            [coeditor.util.ids :as ids]
            [clojure.tools.logging :as log]
            [cheshire.core :as json]))

;; ============================================================
;; Обработка одной группы (вызывается ОДИН раз для всей группы)
;; ============================================================

(defn- do-submit-changes-group!
  "Принимает вектор задач {:request, :result} одной группы.
   Объединяет операции, вызывает worker один раз, сохраняет результат,
   возвращает вектор результатов (по одному на задачу)."
  [ctx tasks]
  (let [{:keys [ds worker-conn]} ctx
        ;; Все задачи одной группы имеют одинаковые document_id и base_version
        {:keys [document_id base_version]} (:request (first tasks))
        ;; Объединяем операции всех задач
        all-operations (vec (mapcat #(get-in % [:request :operations]) tasks))
        ;; Собираем batch_id всех задач (для идемпотентности)
        all-batch-ids (mapv #(get-in % [:request :batch_id]) tasks)
        ;; Проверяем, нет ли уже обработанных batch_id
        existing-results (keep (fn [batch-id]
                                 (when-let [b (batches/get-by-id ds batch-id)]
                                   [batch-id (:result_json b)]))
                               all-batch-ids)]
    (log/info "do-submit-changes-group! tasks:" (count tasks) "document_id:" document_id "base_version:" base_version)
    (if (seq existing-results)
      ;; Если есть уже обработанные batch_id — возвращаем их результаты,
      ;; но это означает, что группа содержит дубликаты. Для простоты
      ;; считаем, что этого не должно быть (проверка в submit-changes!).
      (throw (ex-info "batch_already_exists" {:batch_ids (map first existing-results)}))
      (do ;; Иначе — обрабатываем группу
        (when-not worker-conn
          (throw (ex-info "worker_unavailable" {:message "Prolog Worker не подключён"})))
        (let [;; 1. Блокировка документа и проверка версии
              doc (db/with-tx [tx]
                    (let [d (docs/lock-by-id tx document_id)]
                      (when-not d
                        (throw (ex-info "document_not_found" {:document_id document_id})))
                      (when-not (= base_version (:version d))
                        (throw (ex-info "version_conflict"
                                        {:expected (:version d) :got base_version})))
                      d))
              ;; 2. Вызов worker (один раз для всей группы)
              worker-result (worker/call-worker! worker-conn
                                                 {:document_id document_id
                                                  :base_version base_version
                                                  :text (:content doc)
                                                  :operations all-operations})
              ;; 3. Сборка финального текста
              final (text/build-final-text (:content doc) all-operations worker-result {})
              ;; 4. Новые конфликты с постоянными conflict_id
              new-conflicts (mapv (fn [c]
                                    (assoc c :conflict_id (str "conflict-" document_id "-" (:group_id c))))
                                  (:conflicts final))
              conflict-ids (mapv :conflict_id new-conflicts)
              ;; 5. Независимые операции (для сдвига старых конфликтов)
              independent-ids (:independent_operation_ids worker-result)
              op-by-id (into {} (map (juxt :operation_id identity) all-operations))
              independent-ops (->> independent-ids (map op-by-id) (remove nil?))]
          ;; 6. Сохранение в одной транзакции
          (db/with-tx [tx]
            (let [locked-doc (docs/lock-by-id tx document_id)]
              (when-not locked-doc
                (throw (ex-info "document_not_found" {:document_id document_id})))
              (when-not (= base_version (:version locked-doc))
                (throw (ex-info "version_conflict"
                                {:expected (:version locked-doc) :got base_version})))
              ;; Сдвигаем позиции существующих неразрешённых конфликтов
              (let [existing-conflicts (conflicts/list-by-document tx document_id "unresolved")]
                (doseq [conflict existing-conflicts]
                  (let [new-position (text/shift-position (:position conflict) independent-ops)]
                    (conflicts/update-position! tx (:id conflict) new-position))))
              ;; Обновляем документ
              (let [new-version (:version (docs/update-content! tx document_id (:content final)))
                    ;; Формируем результат для каждой задачи
                    results (mapv (fn [{:keys [request]}]
                                    (let [my-batch-id (:batch_id request)
                                          my-operation-ids (set (map :operation_id (:operations request)))
                                          ;; processed — только мои операции, которые обработаны
                                          my-processed (filterv my-operation-ids (:processed_operation_ids worker-result))
                                          ;; created_conflict_ids — только конфликты, где есть мои операции
                                          my-conflict-ids (filterv (fn [c]
                                                                     (some my-operation-ids (:operation_ids c)))
                                                                   new-conflicts)]
                                      {:batch_id my-batch-id
                                       :document_id document_id
                                       :version new-version
                                       :content (:content final)
                                       :processed_operation_ids my-processed
                                       :created_conflict_ids (mapv :conflict_id my-conflict-ids)}))
                                  tasks)
                    ;; Сохраняем batch для каждой задачи (с её request_hash)
                    _ (doseq [{:keys [request]} tasks]
                        (log/info "СОХРАНЕНИЕ BATCH: batch_id =" (:batch_id request)
                                  "request_hash =" (str (hash [document_id base_version (:operations request)]))
                                  "result_json =" (some #(when (= (:batch_id %) (:batch_id request)) %) results))
                        (let [request-hash (str (hash [document_id base_version (:operations request)]))]
                          (batches/insert! tx {:id (:batch_id request)
                                               :document_id document_id
                                               :request_hash request-hash
                                               :result_json (some #(when (= (:batch_id %) (:batch_id request)) %) results)})))
                    ;; Сохраняем новые конфликты
                    _ (when (seq new-conflicts)
                        (conflicts/insert-many! tx
                                                (mapv (fn [c]
                                                        {:id (:conflict_id c)
                                                         :document_id document_id
                                                         :batch_id (first all-batch-ids)  ; конфликт относится к группе, batch_id — первый
                                                         :position (:position c)
                                                         :original_text (:original_text c)
                                                         :operation_ids (:operation_ids c)
                                                         :variants (:variants c)
                                                         :status "unresolved"
                                                         :resolved_text nil
                                                         :resolved_by nil})
                                                      new-conflicts)))]
                results))))))))

;; ============================================================
;; Публичный API
;; ============================================================

(defn submit-changes!
  [submit-fn ctx request]
  (let [{:keys [document_id base_version]} request
        existing (when-let [b (batches/get-by-id (:ds ctx) (:batch_id request))] b)
        request-hash (str (hash [document_id base_version (:operations request)]))]
    (log/info "SUBMIT called: batch_id =" (:batch_id request) "existing =" (some? existing))
    (if existing
      (if (= (:request_hash existing) request-hash)
        (let [raw (:result_json existing)
              result (cond
                       (map? raw) raw
                       (string? raw) (json/parse-string raw true)
                       :else (json/parse-string (str raw) true))]
          (log/info "SUBMIT result: existing, result =" result)
          (doto (promise) (deliver result)))
        (do
          (log/info "SUBMIT result: batch_already_exists")
          (throw (ex-info "batch_already_exists" {:batch_id (:batch_id request)}))))
      (let [task-fn (fn [] {:ok true})
            group-task-fn (fn [tasks] (do-submit-changes-group! ctx tasks))]
        (log/info "SUBMIT result: new, going to scheduler")
        (submit-fn document_id base_version task-fn group-task-fn request)))))