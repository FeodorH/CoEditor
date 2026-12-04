
<script setup>
import { ref, computed } from 'vue'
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

const route = useRoute()
const router = useRouter()

// Временные данные документа
const documentId = route.params.id
const title = ref('Новый документ')
const version = ref(7)

const originalText = ref(
  'Это тестовый документ для проверки редактора.\n\n' +
  'Здесь пользователи смогут совместно редактировать текст.\n\n' +
  'Изменения будут отправляться на сервер отдельными пакетами операций.'
)

const content = ref(originalText.value)

const isDirty = computed(() => content.value !== originalText.value)

// Тестовые участники
const participants = ref([
  { id: 1, name: 'Вы', color: 'primary' },
  { id: 2, name: 'Алексей', color: 'success' },
  { id: 3, name: 'Мария', color: 'warn' }
])

// Тестовые конфликты
const conflicts = ref([
  {
    id: 1,
    position: 25,
    description: 'Изменение первого абзаца',
    variants: 2
  },
  {
    id: 2,
    position: 118,
    description: 'Изменение второго абзаца',
    variants: 3
  }
])

const goBack = () => {
  router.push('/documents')
}

// Временная имитация отправки изменений
const submitChanges = () => {
  if (!isDirty.value) return

  originalText.value = content.value
  version.value++
}

</script>

<template>
  <div class="min-h-screen surface-ground p-3 md:p-4">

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
                v-model="title"
                class="font-semibold"
                aria-label="Название документа"
              />
              <Tag :value="`Версия ${version}`" severity="info" />
            </div>

            <small class="text-color-secondary">
              Документ №{{ documentId }}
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
            <div class="flex flex-column gap-3">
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

                <div class="ml-auto">
                  <Tag
                    v-if="participant.id === 1"
                    value="Вы"
                    severity="info"
                  />
                </div>
              </div>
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

            <div v-if="conflicts.length" class="flex flex-column gap-3">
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
  </div>
</template>
