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

    async submitChanges({ batchId, operations }) {
      if (!this.document) {
        throw new Error('Документ не открыт')
      }
      if (!Array.isArray(operations) || operations.length === 0) {
        throw new Error('Нет операций для отправки')
      }

      this.submitting = true
      this.error = null

      const baseVersion = this.document.version ?? 0
      const payload = {
        documentId: this.document.id,
        batchId,
        baseVersion,
        operations,
      }

      try {
        console.debug('[submitChanges] →', payload)
        const result = await api.submitChanges(payload)
        console.debug('[submitChanges] ←', result)

        // 1) бэк вернул актуальный документ
        if (result?.document) {
          this.document = { ...this.document, ...result.document }
          const nextContent = result.document.content ?? this.content
          this.content = nextContent
          this.originalContent = nextContent
        } else {
          // 2) бэк вернул только версию / конфликты
          const nextVersion =
            result?.version ?? result?.document_version ?? result?.new_version

          if (nextVersion != null) {
            this.document.version = nextVersion
          } else {
            console.warn(
              '[submitChanges] бэк не вернул version — локально инкрементим (хрупко)'
            )
            this.document.version = (this.document.version ?? 0) + 1
          }

          this.originalContent = this.content
        }

        // 3) если бэк вернул конфликты — обновим
        if (Array.isArray(result?.conflicts)) {
          this.conflicts = result.conflicts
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

    async resolveConflict(conflictId, resolutionText) {
      if (!this.document) throw new Error('Документ не открыт')
      await api.resolveConflict(this.document.id, conflictId, resolutionText)
      this.conflicts = this.conflicts.filter((c) => c.id !== conflictId)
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