/** Возвращает одну минимальную замену. Смещения измеряются в UTF-16 code units,
 * как и позиции CodeMirror 6 и индексы строк JVM/Clojure. */
export function buildOperations(original, next) {
  if (original === next) return []
  let start = 0
  const maxPrefix = Math.min(original.length, next.length)
  while (start < maxPrefix && original.charCodeAt(start) === next.charCodeAt(start)) start++

  let oldEnd = original.length
  let newEnd = next.length
  while (oldEnd > start && newEnd > start && original.charCodeAt(oldEnd - 1) === next.charCodeAt(newEnd - 1)) {
    oldEnd--
    newEnd--
  }

  const removed = oldEnd - start
  const inserted = next.slice(start, newEnd)
  return [{
    op_id: globalThis.crypto?.randomUUID?.() || `op-${Date.now()}-${Math.random().toString(16).slice(2)}`,
    position: start,
    delete_length: removed,
    insert_text: inserted,
  }]
}
