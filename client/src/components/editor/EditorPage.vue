<script setup>
import { computed, ref, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import Toolbar from 'primevue/toolbar'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Tag from 'primevue/tag'
import Card from 'primevue/card'
import Panel from 'primevue/panel'
import CollaborativeEditor from './CollaborativeEditor.vue'
import { useEditorStore } from '../../stores/editorStore.js'
import { buildOperations } from '../utils/textDiff.js'
import { api } from '../../services/api.js'

const route = useRoute()
const router = useRouter()
const editorStore = useEditorStore()
const editorRef = ref(null)
const document = computed(() => editorStore.document)
const participants = computed(() => editorStore.participants)
const remoteCursors = computed(() => editorStore.participants.filter(p => p.nickname && p.nickname !== editorStore.nickname && p.anchor != null && p.head != null))
const connectionStatus = ref('connecting')
const titleDraft = ref('')
const savingTitle = ref(false)
const titleError = ref('')
const syncError = ref('')
let unsubscribeEvents
let unsubscribeStatus
let debounceTimer
let cursorTimer
let lastSentContent = ''
let sendQueue = Promise.resolve()

function colorFor(nickname) {
  let hash = 0
  for (const char of String(nickname)) hash = ((hash << 5) - hash + char.charCodeAt(0)) | 0
  return `hsl(${Math.abs(hash) % 360} 68% 48%)`
}

const decoratedCursors = computed(() => remoteCursors.value.map(p => ({ ...p, color: p.color || colorFor(p.nickname) })))

async function queueLocalChange(value) {
  editorStore.updateContent(value)
  clearTimeout(debounceTimer)
  debounceTimer = setTimeout(() => {
    const operations = buildOperations(lastSentContent, editorStore.content)
    if (!operations.length) return
    const snapshot = editorStore.content
    lastSentContent = snapshot
    sendQueue = sendQueue.then(async () => {
      for (const operation of operations) {
        try { await editorStore.sendOperation(operation); syncError.value = '' }
        catch (error) { syncError.value = error.message || 'Ошибка синхронизации'; break }
      }
    })
  }, 70)
}

function onCursorChange() {
  clearTimeout(cursorTimer)

  cursorTimer = setTimeout(() => {
    const selection = editorRef.value?.getSelection()
    if (!selection) return

    sendQueue = sendQueue.then(() =>
      editorStore.sendCursor(selection)
    )
  }, 80)
}

onMounted(async () => {
  unsubscribeStatus = api.onStatus(status => { connectionStatus.value = status })
  unsubscribeEvents = api.onEvent(message => {
    const payload = message?.payload ?? {}
    if (String(payload.document_id) !== String(editorStore.document?.id)) return
    if (message.type === 'document.operation' && payload.nickname !== editorStore.nickname) {
      const position = Math.max(0, Number(payload.position) || 0)
      const deleted = Math.max(0, Number(payload.delete_length) || 0)
      lastSentContent = lastSentContent.slice(0, position) + (payload.insert_text || '') + lastSentContent.slice(position + deleted)
      editorRef.value?.applyRemoteOperation(payload)
    }
    editorStore.applyServerEvent(message)
  })

  await editorStore.openDocument(Number(route.params.id))
  lastSentContent = editorStore.content
  titleDraft.value = editorStore.document?.title ?? ''
})

onUnmounted(() => {
  clearTimeout(debounceTimer)
  clearTimeout(cursorTimer)
  unsubscribeEvents?.()
  unsubscribeStatus?.()
  editorStore.closeDocument()
})

watch(() => editorStore.document?.id, () => { titleDraft.value = editorStore.document?.title ?? '' })

const titleChanged = computed(() => titleDraft.value.trim().length > 0 && titleDraft.value.trim() !== (document.value?.title ?? '').trim())
async function saveTitle() {
  if (!titleChanged.value || savingTitle.value) return
  savingTitle.value = true
  titleError.value = ''
  try { await editorStore.renameDocument(titleDraft.value.trim()); titleDraft.value = document.value.title }
  catch (error) { titleError.value = error.message || 'Не удалось переименовать документ' }
  finally { savingTitle.value = false }
}
function goBack() { router.push('/documents') }
</script>

<template>
  <div class="min-h-screen surface-ground p-3 md:p-4">
    <div v-if="editorStore.loading" class="flex justify-content-center p-6"><i class="pi pi-spin pi-spinner text-2xl" /></div>
    <div v-else-if="editorStore.error" class="flex flex-column align-items-center gap-3 p-6">
      <i class="pi pi-exclamation-triangle text-4xl text-red-500" />
      <span>{{ editorStore.error }}</span>
      <Button label="К списку документов" icon="pi pi-arrow-left" severity="secondary" @click="goBack" />
    </div>
    <template v-else-if="document">
      <Toolbar class="mb-3">
        <template #start>
          <Button icon="pi pi-arrow-left" severity="secondary" text rounded aria-label="Назад" @click="goBack" />
          <div class="flex flex-column gap-1">
            <div class="flex align-items-center gap-2">
              <InputText v-model="titleDraft" class="font-semibold" aria-label="Название документа" @keydown.enter.prevent="saveTitle" />
              <Button v-if="titleChanged" icon="pi pi-check" severity="success" text rounded size="small" aria-label="Сохранить название" :loading="savingTitle" @click="saveTitle" />
              <Tag :value="`Версия ${document.version ?? 1}`" severity="info" />
            </div>
            <small v-if="titleError" class="text-red-500">{{ titleError }}</small>
            <small v-else class="text-color-secondary">Документ №{{ document.id }} · ревизия {{ editorStore.revision }}</small>
          </div>
        </template>
        <template #end>
          <Tag :value="connectionStatus === 'connected' ? 'Подключено' : connectionStatus === 'connecting' ? 'Подключение…' : 'Нет соединения'" :severity="connectionStatus === 'connected' ? 'success' : 'warn'" :icon="connectionStatus === 'connected' ? 'pi pi-wifi' : 'pi pi-exclamation-triangle'" />
        </template>
      </Toolbar>

      <div v-if="syncError || editorStore.error" class="surface-card p-3 mb-3 border-round border-left-3" style="border-left: 3px solid var(--red-500)">
        <i class="pi pi-exclamation-triangle text-red-500 mr-2" />{{ syncError || editorStore.error }}
      </div>

      <div class="grid">
        <div class="col-12 lg:col-9">
          <Card>
            <template #title><div class="flex justify-content-between align-items-center"><span>Редактор</span><Tag value="Автосинхронизация" severity="success" /></div></template>
            <template #content>
              <CollaborativeEditor ref="editorRef" :model-value="editorStore.content" :remote-cursors="decoratedCursors" @update:model-value="queueLocalChange" @cursor-change="onCursorChange" />
              <small class="block mt-2 text-color-secondary">Изменения автоматически отправляются другим участникам.</small>
            </template>
          </Card>
        </div>
        <div class="col-12 lg:col-3">
          <Panel header="Участники">
            <div v-if="participants.length" class="flex flex-column gap-3">
              <div v-for="person in participants" :key="person.nickname" class="flex align-items-center gap-2">
                <span class="border-circle" :style="{ width: '10px', height: '10px', background: person.color || colorFor(person.nickname) }" />
                <span class="font-medium">{{ person.nickname }}</span>
                <Tag v-if="person.nickname === editorStore.nickname" value="Вы" severity="info" />
              </div>
            </div>
            <span v-else class="text-color-secondary">Пока никого нет</span>
          </Panel>
        </div>
      </div>
    </template>
  </div>
</template>
