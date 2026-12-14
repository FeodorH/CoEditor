<script setup>
import { computed, ref } from 'vue'
import Dialog from 'primevue/dialog'
import InputText from 'primevue/inputtext'
import Button from 'primevue/button'
import { getNickname, saveNickname } from './services/userProfile.js'
import { api } from './services/api.js'

const nickname = ref(getNickname())
const draft = ref(nickname.value)
const dialogVisible = ref(!nickname.value)
const error = ref('')
const canClose = computed(() => Boolean(nickname.value))

function editNickname() { draft.value = nickname.value; error.value = ''; dialogVisible.value = true }
async function submitNickname() {
  try {
    const next = saveNickname(draft.value)
    if (nickname.value && nickname.value !== next) api.disconnect()
    nickname.value = next
    dialogVisible.value = false
    error.value = ''
    api.connect().catch(() => {})
  } catch (e) { error.value = e.message }
}
</script>

<template>
  <div>
    <div class="flex justify-content-end align-items-center gap-2 px-3 pt-2">
      <span class="text-sm text-color-secondary">Вы вошли как <strong>{{ nickname || 'не указано' }}</strong></span>
      <Button label="Изменить ник" icon="pi pi-user-edit" text size="small" @click="editNickname" />
    </div>
    <RouterView v-if="nickname" />
    <Dialog v-model:visible="dialogVisible" modal header="Как к вам обращаться?" :closable="canClose" :style="{ width: 'min(26rem, 90vw)' }">
      <div class="flex flex-column gap-2">
        <label for="nickname">Ник пользователя</label>
        <InputText id="nickname" v-model="draft" class="w-full" maxlength="32" autofocus @keydown.enter="submitNickname" />
        <small class="text-color-secondary">Ник будет виден другим участникам документов. Авторизация не требуется.</small>
        <small v-if="error" class="text-red-500">{{ error }}</small>
      </div>
      <template #footer>
        <Button label="Сохранить" icon="pi pi-check" :disabled="!draft.trim()" @click="submitNickname" />
      </template>
    </Dialog>
  </div>
</template>
