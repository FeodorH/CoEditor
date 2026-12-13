<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'

import Toolbar from 'primevue/toolbar'
import Button from 'primevue/button'
import InputText from 'primevue/inputtext'
import IconField from 'primevue/iconfield'
import InputIcon from 'primevue/inputicon'
import Card from 'primevue/card'
import Tag from 'primevue/tag'
import Dialog from 'primevue/dialog'

import { useDocumentsStore } from '../../stores/documentsStore'

const router = useRouter()
const docStore = useDocumentsStore()

const documents = computed(() => docStore.documents)
const loading = computed(() => docStore.loading)

onMounted(() => {
  docStore.loadDocuments()
})

const search = ref('')
const createDialogVisible = ref(false)
const newDocumentTitle = ref('')
const creating = ref(false)

const filteredDocuments = computed(() => {
  const query = search.value.trim().toLowerCase()
  if (!query) return documents.value

  return documents.value.filter((document) =>
    (document.title || '').toLowerCase().includes(query)
  )
})

const openDocument = (id) => {
  router.push(`/documents/${id}`)
}

const createDocument = async () => {
  const title = newDocumentTitle.value.trim()
  if (!title || creating.value) return

  creating.value = true
  try {
    const created = await docStore.createDocument(title)
    createDialogVisible.value = false
    newDocumentTitle.value = ''

    if (created?.id != null) openDocument(created.id)
  } catch {
    // ошибка уже лежит в docStore.error
  } finally {
    creating.value = false
  }
}
</script>

<template>
  <div class="min-h-screen surface-ground p-3 md:p-4">

    <!-- Верхняя панель -->
    <Toolbar class="mb-4">
      <template #start>
        <div class="flex align-items-center gap-2">
          <i class="pi pi-file-edit text-primary text-xl"></i>
          <span class="text-xl font-semibold">CoEditor</span>
        </div>
      </template>

      <template #end>
        <div class="flex align-items-center gap-2">
          <i class="pi pi-user text-color-secondary"></i>
          <span class="text-color-secondary">Пользователь</span>
        </div>
      </template>
    </Toolbar>

    <!-- Заголовок и создание -->
    <div class="flex flex-column sm:flex-row justify-content-between align-items-start sm:align-items-center gap-3 mb-4">
      <div>
        <h1 class="text-2xl font-semibold m-0 mb-2">
          Мои документы
        </h1>

        <span class="text-color-secondary">
          Совместное редактирование документов
        </span>
      </div>

      <Button
        label="Создать документ"
        icon="pi pi-plus"
        @click="createDialogVisible = true"
      />
    </div>

    <!-- Поиск -->
    <div class="mb-4">
      <IconField>
        <InputIcon class="pi pi-search" />
        <InputText
          v-model="search"
          placeholder="Поиск документов..."
          class="w-full"
        />
      </IconField>
    </div>

    <!-- Список документов -->
    <div class="grid">

      <div
        v-for="document in filteredDocuments"
        :key="document.id"
        class="col-12 md:col-6 xl:col-4"
      >
        <Card class="h-full">
          <template #title>
            <div class="flex align-items-start justify-content-between gap-2">
              <span class="text-lg">
                {{ document.title }}
              </span>

              <Tag
                v-if="document.conflicts > 0"
                :value="`${document.conflicts} конфл.`"
                severity="warn"
              />

              <Tag
                v-else
                value="Без конфликтов"
                severity="success"
              />
            </div>
          </template>

          <template #content>
            <div class="flex flex-column gap-3">

              <div class="flex align-items-center gap-2 text-color-secondary">
                <i class="pi pi-clock"></i>
                <span class="text-sm">
                  {{ document.updatedAt }}
                </span>
              </div>

              <div class="flex align-items-center justify-content-between">
                <span class="text-sm text-color-secondary">
                  Версия {{ document.version }}
                </span>

                <Button
                  label="Открыть"
                  icon="pi pi-arrow-right"
                  iconPos="right"
                  text
                  @click="openDocument(document.id)"
                />
              </div>

            </div>
          </template>
        </Card>
      </div>

      <!-- Пустой результат поиска -->
      <div
        v-if="filteredDocuments.length === 0"
        class="col-12"
      >
        <Card>
          <template #content>
            <div class="flex flex-column align-items-center gap-3 p-4">
              <i class="pi pi-folder-open text-4xl text-color-secondary"></i>

              <span class="font-medium">
                Документы не найдены
              </span>

              <span class="text-color-secondary text-sm">
                Попробуйте изменить поисковый запрос
              </span>
            </div>
          </template>
        </Card>
      </div>

    </div>

    <!-- Диалог создания документа -->
    <Dialog
      v-model:visible="createDialogVisible"
      modal
      header="Новый документ"
      :style="{ width: 'min(28rem, 90vw)' }"
    >
      <div class="flex flex-column gap-2">
        <label for="document-title">
          Название документа
        </label>

        <InputText
          id="document-title"
          v-model="newDocumentTitle"
          class="w-full"
          autofocus
          @keydown.enter="createDocument"
        />
      </div>

      <template #footer>
        <Button
          label="Отмена"
          severity="secondary"
          text
          @click="createDialogVisible = false"
        />

        <Button
          label="Создать"
          icon="pi pi-plus"
          :loading="creating"
          :disabled="!newDocumentTitle.trim() || creating"
          @click="createDocument"
        />
      </template>
    </Dialog>

  </div>
</template>
