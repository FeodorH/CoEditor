import { diffArrays } from 'diff'

/**
 * Строит массив операций в формате контракта CoEditor.
 * Позиции и длины — в Unicode code points относительно original.
 * Каждый непрерывный кусок изменений — отдельная операция.
 */
export function buildOperations(original, next) {
  const a = Array.from(original)
  const b = Array.from(next)

  const parts = diffArrays(a, b)

  const operations = []
  let pos = 0
  let i = 0

  while (i < parts.length) {
    const part = parts[i]

    // неизменённый кусок — двигаем курсор
    if (!part.added && !part.removed) {
      pos += part.value.length
      i++
      continue
    }

    // склеиваем подряд идущие removed/added в один хунк
    let removedText = ''
    let insertedText = ''

    while (i < parts.length && (parts[i].added || parts[i].removed)) {
      if (parts[i].removed) removedText += parts[i].value.join('')
      if (parts[i].added) insertedText += parts[i].value.join('')
      i++
    }

    const deleteLength = Array.from(removedText).length
    const type =
      deleteLength > 0 && insertedText ? 'replace'
      : deleteLength > 0               ? 'delete'
      :                                  'insert'

    operations.push({
      operation_id: crypto.randomUUID(),
      type,
      position: pos,
      delete_length: deleteLength,
      insert_text: insertedText,
    })

    pos += deleteLength
  }

  return operations
}