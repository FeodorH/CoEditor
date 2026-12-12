
import { defineStore } from 'pinia'

export const useEditorStore = defineStore('editor', {
  state: () => ({
    document: null,
    conflicts: [],
    participants: [],
    loading: false,
    error: null,

    // Локальные изменения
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
        // TODO: позже здесь будет document.open через WebSocket.
        const mockDocuments = {
          15: {
            id: 15,
            title: 'Курсовой проект',
            content: 'Текст курсового проекта...',
            version: 7,
            updated_at: 'Сегодня, 14:20',
          },
          16: {
            id: 16,
            title: 'Техническая документация',
            content: 'Текст технической документации...',
            version: 3,
            updated_at: 'Вчера, 18:45',
          },
          17: {
            id: 17,
            title: 'План разработки',
            content: 'Текст плана разработки...',
            version: 2,
            updated_at: '01.12.2026, 12:30',
          },
        }

        const document = mockDocuments[documentId]

        if (!document) {
          throw new Error('Документ не найден')
        }

        this.document = document
        this.originalContent = document.content
        this.content = document.content

        // TODO: моковые конфликты и участники.
        this.conflicts = []
        this.participants = []
      } catch (error) {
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
