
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

// Данные текущего документа
const document = computed(() => editorStore.document)
const content = computed({
  get: () => editorStore.content,
  set: (value) => editorStore.updateContent(value),
})

const isDirty = computed(() => editorStore.isDirty)

const participants = computed(() => editorStore.participants)
const conflicts = computed(() => editorStore.conflicts)

// Загрузка документа
onMounted(() => {
  editorStore.openDocument(Number(route.params.id))
})

// Очистка при уходе со страницы
onUnmounted(() => {
  editorStore.clearDocument()
})

const goBack = () => {
  router.push('/documents')
}

// Временная имитация отправки изменений
const submitChanges = () => {
  if (!isDirty.value) return

  editorStore.originalContent = editorStore.content
  editorStore.document.version++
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
                  v-model="document.title"
                  class="font-semibold"
                  aria-label="Название документа"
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
              :disabled="!isDirty"
              @click="submitChanges"
            />
          </div>
        </template>
      </Toolbar>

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
                  :key="participant.id"
                  class="flex align-items-center gap-2"
                >
                  <Avatar
                    :label="participant.name.charAt(0)"
                    shape="circle"
                  />

                  <span>{{ participant.name }}</span>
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
                    {{ conflict.description }}
                  </span>

                  <small>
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
