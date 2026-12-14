import { defineStore } from 'pinia'
import { api } from '../services/api'

export const useEditorStore = defineStore('editor', {
  state: () => ({
    document: null,
    conflicts: [],
    participants: [],
    loading: false,
    submitting: false,     // ← новое
    error: null,

    originalContent: '',
    content: '',
  }),

  getters: {
    isDirty: (state) => state.content !== state.originalContent,
  },

  actions: {
    async openDocument(documentId) {
      this.loading = true
      this.error = null

      try {
        const result = await api.openDocument(documentId)
        console.debug('[openDocument] ←', result)

        const document = result?.document ?? result
        if (!document) throw new Error('Пустой ответ document.open')

        if (document.version == null) {
          console.warn('[openDocument] в ответе нет поля version — base_version будет 0')
        }
        if (document.content == null) {
          console.warn('[openDocument] в ответе нет поля content')
        }

        this.document = document
        this.originalContent = document.content ?? ''
        this.content = document.content ?? ''

        this.conflicts = result?.conflicts ?? []
        this.participants = result?.participants ?? []
      } catch (error) {
        console.error('[openDocument] error', error)
        this.error = error.message
        this.document = null
        this.originalContent = ''
        this.content = ''
        this.conflicts = []
        this.participants = []
      } finally {
        this.loading = false
      }
    },

    updateContent(value) {
      this.content = value
    },

    async renameDocument(title) {
    if (!this.document) throw new Error('Документ не открыт')

    const trimmed = (title ?? '').trim()
    if (!trimmed || trimmed === this.document.title) return

    this.error = null
    try {
      const result = await api.renameDocument(this.document.id, trimmed)

      // по контракту document.rename в ответе ждём { document }, но
      // страхуемся на случай, если сервер вернёт только title
      const nextTitle =
        result?.document?.title ?? result?.title ?? trimmed

      this.document.title = nextTitle
      return nextTitle
    } catch (error) {
      this.error = error.message
      throw error
    }
  },

    async submitChanges({ batchId, operations }) {
    if (!this.document) throw new Error('Документ не открыт')
    if (!Array.isArray(operations) || operations.length === 0) {
      throw new Error('Нет операций для отправки')
    }

    this.submitting = true
    this.error = null

    try {
      const result = await api.submitChanges({
        documentId: this.document.id,
        batchId,
        baseVersion: this.document.version,
        operations,
      })

      console.debug('[submitChanges] ←', result)

      // version — обязательное поле ответа
      if (result?.version != null) {
        this.document.version = result.version
      }

      // content — сервер вернул актуальный текст (может отличаться,
      // если часть операций ушла в конфликт / была нормализована)
      if (typeof result?.content === 'string') {
        this.content = result.content
        this.originalContent = result.content
      } else {
        // страховка: считаем, что сервер применил всё как есть
        this.originalContent = this.content
      }

      // если появились конфликты — подтянем их актуальный список
      if (Array.isArray(result?.created_conflict_ids) && result.created_conflict_ids.length) {
        await this.loadConflicts()
      }

      return result
    } catch (error) {
      console.error('[submitChanges] error', error)
      this.error = error.message || 'Не удалось отправить изменения'
      throw error
    } finally {
      this.submitting = false
    }
  },

    async loadConflicts(status = 'unresolved') {
      if (!this.document) return []
      try {
        this.conflicts = await api.listConflicts(this.document.id, status)
        return this.conflicts
      } catch (error) {
        this.error = error.message
        return []
      }
    },

    async assignConflictToBot(conflictId) {
      if (!this.document) throw new Error('Документ не открыт')
      return api.assignConflictToBot(this.document.id, conflictId)
    },

    applyServerEvent(message) {
      const payload = message?.payload ?? {}
      if (!this.document || String(payload.document_id) !== String(this.document.id)) return

      if (message.type === 'document.updated' && !this.isDirty) {
        if (payload.version != null) this.document.version = payload.version
        if (typeof payload.content === 'string') {
          this.content = payload.content
          this.originalContent = payload.content
        }
      }

      if (message.type === 'conflict.created') {
        this.loadConflicts()
      }

      if (message.type === 'conflict.resolved') {
        this.loadConflicts()
      }
    },

    async resolveConflict(conflictId, resolutionText) {
      if (!this.document) throw new Error('Документ не открыт')

      this.error = null

      try {
        const result = await api.resolveConflict(
          this.document.id,
          conflictId,
          resolutionText
        )
        console.debug('[resolveConflict] ←', result)

        if (result?.version != null) {
          this.document.version = result.version
        }

        if (typeof result?.content === 'string') {
          this.content = result.content
          this.originalContent = result.content
        }

        this.conflicts = this.conflicts.filter((c) => c.id !== conflictId)

        return result
      } catch (error) {
        console.error('[resolveConflict] error', error)
        this.error = error.message || 'Не удалось разрешить конфликт'
        throw error
      }
    },

    async closeDocument() {
      if (this.document) {
        try {
          await api.closeDocument(this.document.id)
        } catch (error) {
          console.warn('[closeDocument] error', error)
        }
      }
      this.clearDocument()
    },

    clearDocument() {
      this.document = null
      this.originalContent = ''
      this.content = ''
      this.conflicts = []
      this.participants = []
      this.error = null
    },
  },
})