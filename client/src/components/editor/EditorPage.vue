<script setup>
import { computed,ref, watch, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'

import Toolbar from 'primevue/toolbar'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import Textarea from 'primevue/textarea'
import Tag from 'primevue/tag'
import Avatar from 'primevue/avatar'
import Card from 'primevue/card'
import Panel from 'primevue/panel'
import Divider from 'primevue/divider'
import Dialog from 'primevue/dialog'

import { useEditorStore } from '../../stores/editorStore.js'
import { buildOperations } from '../utils/textDiff.js'
import { api } from '../../services/api.js'

const route = useRoute()
const router = useRouter()
const editorStore = useEditorStore()

const document = computed(() => editorStore.document)
const content = computed({
  get: () => editorStore.content,
  set: (value) => editorStore.updateContent(value),
})

const isDirty = computed(() => editorStore.isDirty)
const participants = computed(() => editorStore.participants)
const conflicts = computed(() => editorStore.conflicts)
const loading = computed(() => editorStore.loading)
const submitting = computed(() => editorStore.submitting)
const submitError = computed(() => editorStore.error)

function participantLabel(p) {
  return (
    p?.name || p?.username || p?.user_name || p?.login ||
    `Пользователь ${p?.user_id ?? p?.id ?? ''}`.trim()
  )
}
function participantInitial(p) {
  const label = participantLabel(p)
  return (label.charAt(0) || '?').toUpperCase()
}
function conflictTitle(c) {
  return c?.description || c?.summary || `Конфликт #${c?.id ?? '?'}`
}

onMounted(async () => {
  await editorStore.openDocument(Number(route.params.id))
  if (editorStore.document) editorStore.loadConflicts()
})

onUnmounted(() => {
  editorStore.closeDocument()
})

const goBack = () => router.push('/documents')

const mergeDialogVisible = ref(false)
const mergeLoading = ref(false)
const mergeSubmitting = ref(false)
const mergeLocalVersion = ref(null)
const mergeServerVersion = ref(null)
const mergeLocalText = ref('')
const mergeServerText = ref('')
const mergeServerBaseText = ref('')

async function refreshMergeServer() {
  if (!editorStore.document || mergeLoading.value) return
  mergeLoading.value = true
  try {
    const result = await api.openDocument(editorStore.document.id)
    const latest = result?.document ?? result
    if (!latest || latest.content == null || latest.version == null) {
      throw new Error('Сервер не вернул актуальный текст и версию документа')
    }
    mergeServerVersion.value = latest.version
    mergeServerBaseText.value = latest.content
    mergeServerText.value = latest.content
  } catch (err) {
    editorStore.error = `Не удалось получить актуальную версию: ${err.message}`
  } finally {
    mergeLoading.value = false
  }
}

async function openMergeDialog() {
  mergeLocalText.value = editorStore.content
  mergeLocalVersion.value = editorStore.document?.version ?? null
  mergeServerVersion.value = null
  mergeServerText.value = ''
  mergeServerBaseText.value = ''
  mergeDialogVisible.value = true
  await refreshMergeServer()
}

async function submitChanges() {
  if (!isDirty.value || submitting.value) return

  const operations = buildOperations(editorStore.originalContent, editorStore.content)
  if (!operations.length) {
    editorStore.originalContent = editorStore.content
    return
  }

  try {
    const result = await editorStore.submitChanges({
      batchId: crypto.randomUUID(),
      operations,
    })
    console.log('[submitChanges] ok, version =', result.version)
  }  catch (err) {
    console.error('[submitChanges] fail', err.code, err.message)

    if (
      err.code === 'version_conflict' ||
      err.message === 'version_conflict'
    ) {
      editorStore.error = null
      await openMergeDialog()
      return
    }

    throw err
  }
}

async function submitMergedText() {
  if (mergeSubmitting.value || mergeLoading.value || mergeServerVersion.value == null) return
  const operations = buildOperations(mergeServerBaseText.value, mergeServerText.value)
  if (!operations.length) {
    // Серверный текст уже совпадает с выбранным результатом.
    editorStore.document.version = mergeServerVersion.value
    editorStore.originalContent = mergeServerBaseText.value
    editorStore.content = mergeServerText.value
    mergeDialogVisible.value = false
    return
  }

  mergeSubmitting.value = true
  try {
    await editorStore.submitChanges({
      batchId: crypto.randomUUID(),
      baseVersion: mergeServerVersion.value,
      operations,
    })
    mergeDialogVisible.value = false
  } catch (err) {
    if (err.code === 'version_conflict') {
      // Пока пользователь объединял текст, сервер снова изменился.
      // Обновляем правую колонку, не трогая его итоговый текст.
      await refreshMergeServer()
    }
  } finally {
    mergeSubmitting.value = false
  }
}

// решение конфликтов


function shortUser(userId) {
  if (!userId) return '—'
  const s = String(userId)
  return s.length > 8 ? s.slice(0, 8) + '…' : s
}

function shortId(id) {
  if (!id) return '—'
  const s = String(id)
  return s.length > 8 ? s.slice(0, 8) + '…' : s
}

// Исходный вид конфликта в формате git-merge
function conflictAsMarkerText(conflict) {
  const lines = ['<<<', conflict.original_text || '(пусто)']
  for (const v of conflict.variants ?? []) {
    lines.push('===')
    lines.push(`[${shortUser(v.user_id)}] ${v.text || '(пустая вставка)'}`)
  }
  lines.push('>>>')
  return lines.join('\n')
}

// Черновик на каждый конфликт; если пользователь не трогал — маркерный текст
const draftByConflict = ref({})

function draftFor(conflict) {
  return draftByConflict.value[conflict.id] ?? conflictAsMarkerText(conflict)
}
function setDraft(conflict, value) {
  draftByConflict.value[conflict.id] = value
}

const resolvingId = ref(null)

const MARKER_LINE_RE = /^(<<<|===|>>>)\s*$/
const PLACEHOLDERS = new Set(['(пусто)', '(пустая вставка)'])

// Убирает маркеры, префиксы [user-...] и служебные заглушки
function cleanResolution(text) {
  return text
    .split('\n')
    .filter((line) => !MARKER_LINE_RE.test(line))
    .map((line) => line.replace(/^\[[^\]]+\]\s?/, ''))
    .filter((line) => !PLACEHOLDERS.has(line.trim()))
    .join('\n')
}

async function resolveEdited(conflict) {
  if (resolvingId.value) return

  const draft = draftFor(conflict)

  // если пользователь ничего не поправил — предупредим
  if (/^(<<<|===|>>>)\s*$/m.test(draft)) {
    const ok = window.confirm(
      'В поле ещё остались маркеры конфликта (<<<, ===, >>>). ' +
      'Они будут удалены, а весь текст между ними склеится. Продолжить?'
    )
    if (!ok) return
  }

  const resolutionText = cleanResolution(draft)

  resolvingId.value = conflict.id
  try {
    await editorStore.resolveConflict(conflict.id, resolutionText)

    // чистим черновик — конфликт уйдёт из списка
    const next = { ...draftByConflict.value }
    delete next[conflict.id]
    draftByConflict.value = next
  } catch {
    // ошибка уже в editorStore.error — покажется в баннере
  } finally {
    resolvingId.value = null
  }
}

// --- Переименование документа ---

const titleDraft = ref('')
const savingTitle = ref(false)
const titleError = ref(null)

// синхронизируем черновик при смене документа
watch(
  () => editorStore.document?.id,
  () => {
    titleDraft.value = editorStore.document?.title ?? ''
    titleError.value = null
  },
  { immediate: true }
)

const titleChanged = computed(() => {
  const a = (titleDraft.value ?? '').trim()
  const b = (editorStore.document?.title ?? '').trim()
  return a.length > 0 && a !== b
})

async function saveTitle() {
  if (!editorStore.document || !titleChanged.value || savingTitle.value) return

  savingTitle.value = true
  titleError.value = null
  try {
    await editorStore.renameDocument(titleDraft.value.trim())
    titleDraft.value = editorStore.document.title
  } catch (err) {
    titleError.value = err.message || 'Не удалось переименовать'
  } finally {
    savingTitle.value = false
  }
}
</script>

<template>
  <div class="min-h-screen surface-ground p-3 md:p-4">

    <!-- Загрузка -->
    <div v-if="editorStore.loading" class="flex justify-content-center p-6">
      <i class="pi pi-spin pi-spinner text-2xl" />
    </div>

    <!-- Ошибка -->
    <div v-else-if="editorStore.error" class="flex flex-column align-items-center gap-3 p-6">
      <i class="pi pi-exclamation-triangle text-4xl text-red-500" />
      <span>{{ editorStore.error }}</span>

      <Button
        label="К списку документов"
        icon="pi pi-arrow-left"
        severity="secondary"
        @click="goBack"
      />
    </div>

    <!-- Документ -->
    <template v-else-if="document">

      <!-- Верхняя панель -->
      <Toolbar class="mb-3">
        <template #start>
            <Button
              icon="pi pi-arrow-left"
              severity="secondary"
              text
              rounded
              aria-label="Назад"
              @click="goBack"
            />

            <div>
              <div class="flex align-items-center gap-2">
                <InputText
                  v-model="titleDraft"
                  class="font-semibold"
                  aria-label="Название документа"
                  @keydown.enter.prevent="saveTitle"
                />

                <Button
                  v-if="titleChanged"
                  icon="pi pi-check"
                  severity="success"
                  text
                  rounded
                  size="small"
                  aria-label="Сохранить название"
                  :loading="savingTitle"
                  @click="saveTitle"
                />

                <Tag
                  :value="`Версия ${document.version}`"
                  severity="info"
                />
              </div>

              <small v-if="titleError" class="text-red-500 block">
                {{ titleError }}
              </small>
              <small v-else class="text-color-secondary">
                Документ №{{ document.id }}
              </small>
            </div>
        </template>

        <template #end>
          <div class="flex align-items-center gap-3">
            <Tag
              value="Подключено"
              severity="success"
              icon="pi pi-wifi"
            />

            <Button
              label="Отправить изменения"
              icon="pi pi-send"
              :disabled="!isDirty || submitting"
              :loading="submitting"
              @click="submitChanges"
            />
          </div>
        </template>
      </Toolbar>

      <div
        v-if="submitError"
        class="surface-card p-3 mb-3 border-round border-left-3"
        style="border-left-color: var(--red-500)"
      >
        <i class="pi pi-exclamation-triangle text-red-500 mr-2" />
        <span>{{ submitError }}</span>
      </div>

      <!-- Основная область -->
      <div class="grid">

        <!-- Редактор -->
        <div class="col-12 lg:col-9">
          <Card>
            <template #title>
              <div class="flex align-items-center justify-content-between">
                <span>Редактирование документа</span>

                <Tag
                  v-if="isDirty"
                  value="Есть изменения"
                  severity="warn"
                />
                <Tag
                  v-else
                  value="Сохранено"
                  severity="success"
                />
              </div>
            </template>

            <template #content>
              <Textarea
                v-model="content"
                class="w-full"
                rows="24"
                autoResize
                placeholder="Введите текст документа..."
              />

              <Divider />

              <div class="flex justify-content-between align-items-center">
                <small class="text-color-secondary">
                  Символов: {{ content.length }}
                </small>

                <small class="text-color-secondary">
                  Изменения отправляются вручную
                </small>
              </div>
            </template>
          </Card>
        </div>

        <!-- Боковая панель -->
        <div class="col-12 lg:col-3">
          <div class="flex flex-column gap-3">

            <!-- Участники -->
            <Panel header="Участники">
              <div
                v-if="participants.length"
                class="flex flex-column gap-3"
              >
                <div
                  v-for="participant in participants"
                  :key="participant.id ?? participant.user_id"
                  class="flex align-items-center gap-2"
                >
                  <Avatar
                    :label="participantInitial(participant)"
                    shape="circle"
                  />
                  <span>{{ participantLabel(participant) }}</span>
                </div>
              </div>

              <div v-else class="text-color-secondary">
                Нет участников
              </div>
            </Panel>

            <!-- Конфликты -->
            <Panel>
              <template #header>
                <div class="flex align-items-center gap-2">
                  <span>Конфликты</span>
                  <Tag :value="conflicts.length" severity="warn" />
                </div>
              </template>

              <div
                v-if="conflicts.length"
                class="flex flex-column gap-3"
              >
                <div
                  v-for="conflict in conflicts"
                  :key="conflict.id"
                  class="flex flex-column gap-2"
                >
                  <div class="flex justify-content-between align-items-center">
                    <strong>Конфликт #{{ shortId(conflict.id) }}</strong>
                    <Tag value="Не разрешён" severity="warn" />
                  </div>

                  <small class="text-color-secondary">
                    Позиция: {{ conflict.position }}
                  </small>

                  <Textarea
                    :model-value="draftFor(conflict)"
                    class="w-full font-mono text-sm"
                    rows="8"
                    autoResize
                    @update:model-value="(v) => setDraft(conflict, v)"
                  />

                  <Button
                    label="Разрешить конфликт"
                    icon="pi pi-check"
                    severity="success"
                    size="small"
                    :loading="resolvingId === conflict.id"
                    :disabled="resolvingId !== null && resolvingId !== conflict.id"
                    @click="resolveEdited(conflict)"
                  />
                </div>
              </div>

              <div v-else class="text-color-secondary">
                Конфликтов нет
              </div>
            </Panel>

          </div>
        </div>

      </div>

      <Dialog
        v-model:visible="mergeDialogVisible"
        modal
        header="Обнаружена устаревшая версия"
        :style="{ width: 'min(1100px, 96vw)' }"
        :closable="!mergeSubmitting"
        :close-on-escape="!mergeSubmitting"
      >
        <p class="text-color-secondary mt-0">
          Ваши изменения основаны на версии {{ mergeLocalVersion }}.
          На сервере уже находится версия {{ mergeServerVersion ?? '…' }}.
          Слева отредактируйте серверный текст, добавив нужные изменения из локальной версии справа.
        </p>

        <div class="grid">
          <div class="col-12 lg:col-6">
            <div class="flex align-items-center justify-content-between mb-2">
              <strong>Серверная версия (можно редактировать)</strong>
              <div class="flex align-items-center gap-2">
                <Tag :value="`Версия ${mergeServerVersion ?? '—'}`" severity="info" />
                <Button
                  icon="pi pi-refresh"
                  text
                  rounded
                  size="small"
                  aria-label="Обновить серверную версию"
                  :loading="mergeLoading"
                  @click="refreshMergeServer"
                />
              </div>
            </div>
            <Textarea
              v-model="mergeServerText"
              class="w-full font-mono"
              rows="14"
              autoResize
              :disabled="mergeLoading || mergeSubmitting"
            />
          </div>

          <div class="col-12 lg:col-6">
            <div class="flex align-items-center justify-content-between mb-2">
              <strong>Локальная версия (только просмотр)</strong>
              <Tag :value="`Версия ${mergeLocalVersion}`" severity="warn" />
            </div>
            <Textarea
              v-model="mergeLocalText"
              class="w-full font-mono"
              rows="14"
              autoResize
              readonly
            />
          </div>
        </div>

        <template #footer>
          <Button
            label="Отмена"
            severity="secondary"
            text
            :disabled="mergeSubmitting"
            @click="mergeDialogVisible = false"
          />
          <Button
            label="Отправить объединённый текст"
            icon="pi pi-send"
            :loading="mergeSubmitting"
            :disabled="mergeLoading || mergeServerVersion == null"
            @click="submitMergedText"
          />
        </template>
      </Dialog>

    </template>
  </div>
</template>
