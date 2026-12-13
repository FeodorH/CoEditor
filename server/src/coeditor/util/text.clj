(ns coeditor.util.text
  "Работа с текстом: Unicode code points, применение операций,
   сборка финального текста из структуры (без парсинга merged_text).
   Все позиции — в Unicode code points."
  (:require [clojure.string :as str]))

;; ============================================================
;; 1. Unicode code points
;; ============================================================

(defn length-cp
  "Длина строки в Unicode code points (не байты, не Java char-ы)."
  [^String s]
  (when s (.count (.codePoints s))))

(defn substring-cp
  "Подстрока по code point-индексам [start, end). Обрезает до границ."
  [^String s start end]
  (when s
    (let [cps (.toArray (.codePoints s))
          len (alength cps)
          start (max 0 (min start len))
          end   (max start (min end len))]
      (String. (int-array (java.util.Arrays/copyOfRange cps start end)) 0 (- end start)))))

;; ============================================================
;; 2. Применение одной операции к тексту
;; ============================================================

(defn apply-operation
  "Применяет одну операцию к тексту. Возвращает новый текст.
   Позиции — в code points."
  [^String text {:keys [type position delete_length insert_text]}]
  (let [before (substring-cp text 0 position)
        after  (substring-cp text (+ position delete_length) (length-cp text))]
    (str before (or insert_text "") after)))

;; ============================================================
;; 3. Валидация входных данных
;; ============================================================

(defn- validate-resolutions!
  "Проверяет, что resolutions — map {index → string} (включая пустые строки).
   nil-значения запрещены (означают «не решено» — такого быть не должно,
   если ключ есть)."
  [resolutions]
  (doseq [[k v] resolutions]
    (when (nil? v)
      (throw (ex-info "resolutions: значение не может быть nil (используйте \"\" для удаления)"
                      {:key k})))
    (when-not (string? v)
      (throw (ex-info "resolutions: значение должно быть строкой"
                      {:key k :value v}))))
  resolutions)

(defn- check-no-overlap!
  "Проверяет, что независимые операции не пересекаются с конфликтами.
   Бросает ex-info, если пересекаются (нарушение гарантий воркера)."
  [operations independent-ids conflicts]
  (let [op-by-id (into {} (map (juxt :operation_id identity) operations))
        indep (->> independent-ids (map op-by-id) (remove nil?))]
    (doseq [op indep
            c conflicts]
      (let [op-start (:position op)
            op-end   (+ op-start (:delete_length op 0))
            c-start  (:position c)
            c-end    (+ c-start (length-cp (:original_text c)))]
        (when (and (< op-start c-end) (> op-end c-start))
          (throw (ex-info "Независимая операция пересекается с конфликтом (нарушение контракта воркера)"
                          {:operation_id (:operation_id op)
                           :conflict_position (:position c)})))))))

;; ============================================================
;; 4. Сборка финального текста
;; ============================================================

(defn- apply-independent-operations
  "Применяет независимые операции справа налево,
   чтобы позиции оставались относительно исходного текста."
  [text operations independent-ids]
  (let [op-by-id (into {} (map (juxt :operation_id identity) operations))
        indep-ops (->> independent-ids
                       (map op-by-id)
                       (remove nil?)
                       (sort-by :position >))]
    {:text (reduce apply-operation text indep-ops)
     :operations indep-ops}))

(defn shift-position
  "Пересчитывает позицию конфликта после независимых операций.
   Все позиции операций относятся к одному исходному тексту."
  [conflict-position operations]
  (+ conflict-position
     (reduce
      +
      0
      (for [{:keys [position delete_length insert_text]} operations
            :let [delete-len (or delete_length 0)
                  operation-end (+ position delete-len)]
            :when (<= operation-end conflict-position)]
        (- (length-cp (or insert_text "")) delete-len)))))

(defn build-final-text
                   [text operations worker resolutions]
                   (validate-resolutions! resolutions)
                   (check-no-overlap! operations
                                      (:independent_operation_ids worker)
                                      (:conflicts worker))
                   (let [{indep-text :text indep-ops :operations}
                         (apply-independent-operations
                          text operations (:independent_operation_ids worker))
                         conflicts-with-pos
                         (map-indexed
                          (fn [idx c]
                            (assoc c
                                   :idx idx
                                   :pos-in-indep
                                   (shift-position (:position c) indep-ops)))
                          (:conflicts worker))
                         sorted (sort-by :pos-in-indep conflicts-with-pos)]
                     (loop [remaining indep-text
                            cursor 0
                            acc []
                            cs sorted]
                       (if (empty? cs)
                         {:content
                          (str/join "" (conj acc
                                             (substring-cp remaining cursor
                                                           (length-cp remaining))))
                          :conflicts
                          (mapv (fn [c]
                                  (-> c
                                      (dissoc :idx :pos-in-indep)
                                      (assoc :position (:pos-in-indep c))))
                                sorted)}
                         (let [{:keys [pos-in-indep original_text idx]} (first cs)
                               orig-len (length-cp original_text)
                               between (substring-cp remaining cursor pos-in-indep)
                               replacement (if (contains? resolutions idx)
                                             (get resolutions idx)
                                             original_text)]
                           (recur remaining
                                  (+ pos-in-indep orig-len)
                                  (conj acc between replacement)
                                  (rest cs)))))))

(defn replace-fragment
  "Заменяет фрагмент текста в позиции [position, position+length) на replacement.
   Позиции — в code points."
  [^String text position length replacement]
  (let [before (substring-cp text 0 position)
        after  (substring-cp text (+ position length) (length-cp text))]
    (str before replacement after)))
