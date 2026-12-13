<script setup>
import { computed, onMounted, onUnmounted } from 'vue'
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

import { useEditorStore } from '../../stores/editorStore.js'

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
const submitting = computed(() => editorStore.submitting)   // ← новое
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
  const id = Number(route.params.id)
  await editorStore.openDocument(id)
  if (editorStore.document) editorStore.loadConflicts()
})

onUnmounted(() => {
  editorStore.closeDocument()
})

const goBack = () => router.push('/documents')

function createBatchId() {
  if (globalThis.crypto?.randomUUID) return globalThis.crypto.randomUUID()
  return `batch-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

const submitChanges = async () => {
  console.log('[submitChanges] click', {
    isDirty: isDirty.value,
    submitting: submitting.value,
    contentLen: editorStore.content.length,
    originalLen: editorStore.originalContent.length,
    version: editorStore.document?.version,
  })

  if (!isDirty.value || submitting.value) return

  try {
    await editorStore.submitChanges({
      batchId: createBatchId(),
      // ⚠️ формат операций должен совпадать с тем, что ждёт бэкенд
      operations: [{ type: 'replace_content', content: editorStore.content }],
    })
  } catch {
    // ошибка уже в editorStore.error — покажем баннер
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
          <div class="flex align-items-center gap-3">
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
                  :model-value="document.title"
                  class="font-semibold"
                  @update:model-value="(v) => (document.title = v)"
                  @blur="editorStore.renameDocument(document.title)"
                />

                <Tag
                  :value="`Версия ${document.version}`"
                  severity="info"
                />
              </div>

              <small class="text-color-secondary">
                Документ №{{ document.id }}
              </small>
            </div>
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
                  <Tag
                    :value="conflicts.length"
                    severity="warn"
                  />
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
                    <strong>Конфликт #{{ conflict.id }}</strong>
                    <Tag value="Не разрешён" severity="warn" />
                  </div>

                  <span class="text-color-secondary text-sm">
                    {{ conflictTitle(conflict) }}
                  </span>

                  <small v-if="conflict.variants != null">
                    Вариантов: {{ conflict.variants }}
                  </small>

                  <Button
                    label="Просмотреть"
                    icon="pi pi-eye"
                    severity="secondary"
                    outlined
                    size="small"
                    disabled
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
    </template>
  </div>
</template>
