<script setup>
import { onMounted, onBeforeUnmount, ref, watch } from 'vue'
import { Compartment, EditorState, StateEffect, StateField } from '@codemirror/state'
import { EditorView, Decoration, WidgetType, keymap, lineNumbers, highlightActiveLine } from '@codemirror/view'
import { defaultKeymap, history, historyKeymap } from '@codemirror/commands'

const props = defineProps({ modelValue: { type: String, default: '' }, remoteCursors: { type: Array, default: () => [] }, readonly: { type: Boolean, default: false } })
const emit = defineEmits(['update:modelValue', 'cursor-change'])
const host = ref(null)
let view
let applyingRemote = false
const editableCompartment = new Compartment()

const setRemoteCursors = StateEffect.define()
class RemoteCursorWidget extends WidgetType {
  constructor(name, color) { super(); this.name = name; this.color = color }
  toDOM() {
    const wrap = document.createElement('span')
    wrap.className = 'cm-remote-cursor'
    wrap.style.borderColor = this.color
    const label = document.createElement('span')
    label.className = 'cm-remote-cursor-label'
    label.style.backgroundColor = this.color
    label.textContent = this.name
    wrap.append(label)
    return wrap
  }
  ignoreEvent() { return true }
}

const remoteCursorField = StateField.define({
  create: () => Decoration.none,
  update(decorations, transaction) {
    decorations = decorations.map(transaction.changes)
    for (const effect of transaction.effects) {
      if (effect.is(setRemoteCursors)) {
        const ranges = []
        for (const cursor of effect.value) {
          const length = transaction.newDoc.length
          const anchor = Math.max(0, Math.min(length, Number(cursor.anchor) || 0))
          const head = Math.max(0, Math.min(length, Number(cursor.head) || 0))
          const color = cursor.color || '#64748b'
          if (anchor !== head) {
            ranges.push(Decoration.mark({ attributes: { style: `background:${color}33` } }).range(Math.min(anchor, head), Math.max(anchor, head)))
          }
          ranges.push(Decoration.widget({widget: new RemoteCursorWidget(cursor.nickname || 'Участник', color),side: -1}).range(head))
        }
        return Decoration.set(ranges, true)
      }
    }
    return decorations
  },
  provide: field => EditorView.decorations.from(field),
})

function publishCursor() {
  if (!view) return
  const selection = view.state.selection.main
  emit('cursor-change', { anchor: selection.anchor, head: selection.head })
}

onMounted(() => {
  const state = EditorState.create({
    doc: props.modelValue,
    extensions: [
      lineNumbers(), history(), highlightActiveLine(), keymap.of([...defaultKeymap, ...historyKeymap]),
      remoteCursorField,
      editableCompartment.of(EditorView.editable.of(!props.readonly)),
      EditorView.updateListener.of(update => {
        if (update.docChanged && !applyingRemote) emit('update:modelValue', update.state.doc.toString())
        if (update.selectionSet || update.docChanged) publishCursor()
      }),
      EditorView.theme({
        '&': { minHeight: '560px', fontSize: '14px' },
        '.cm-scroller': { overflow: 'auto', fontFamily: 'ui-monospace, SFMono-Regular, Menlo, monospace' },
        '.cm-content': { minHeight: '560px', padding: '12px 0' },
        '.cm-gutters': { backgroundColor: 'var(--surface-50)', border: 'none' },
        '.cm-remote-cursor': { display: 'inline-block', position: 'relative', borderLeft: '2px solid', height: '1.35em', marginLeft: '-1px', verticalAlign: 'text-bottom' },
        '.cm-remote-cursor-label': { position: 'absolute', left: '-2px', bottom: '100%', color: 'white', fontSize: '10px', lineHeight: '16px', padding: '0 4px', borderRadius: '3px 3px 3px 0', whiteSpace: 'nowrap', fontFamily: 'sans-serif', zIndex: '5' },
      }),
    ],
  })
  view = new EditorView({ state, parent: host.value })
  updateRemoteCursors()
})

function updateRemoteCursors() {
  if (view) view.dispatch({ effects: setRemoteCursors.of(props.remoteCursors) })
}

watch(() => props.remoteCursors, updateRemoteCursors, { deep: true })
watch(() => props.modelValue, value => setDocument(value ?? ''))
watch(() => props.readonly, value => {
  if (view) view.dispatch({ effects: editableCompartment.reconfigure(EditorView.editable.of(!value)) })
})

function applyRemoteOperation(operation) {
  if (!view) return
  const from = Math.max(0, Math.min(view.state.doc.length, Number(operation.position) || 0))
  const to = Math.max(from, Math.min(view.state.doc.length, from + (Number(operation.delete_length) || 0)))
  applyingRemote = true
  view.dispatch({ changes: { from, to, insert: operation.insert_text || '' },  })
  applyingRemote = false
}

function setDocument(text) {
  if (!view || view.state.doc.toString() === text) return
  applyingRemote = true
  view.dispatch({ changes: { from: 0, to: view.state.doc.length, insert: text } })
  applyingRemote = false
}

defineExpose({
  applyRemoteOperation,
  setDocument,
  focus: () => view?.focus(),
  getSelection: () => {
    if (!view) return null
    const selection = view.state.selection.main
    return {
      anchor: selection.anchor,
      head: selection.head,
    }
  },
})
onBeforeUnmount(() => { view?.destroy(); view = null })
</script>

<template><div ref="host" class="collaborative-editor border-1 surface-border border-round" /></template>

<style scoped>
.collaborative-editor { overflow: hidden; background: var(--surface-0); }
</style>
