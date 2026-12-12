
import { defineStore } from 'pinia'

export const useDocumentsStore = defineStore('documents', {
  state: () => ({
    documents: [],
    loading: false,
    error: null,
  }),

  actions: {
    async loadDocuments() {
      this.loading = true
      this.error = null

      try {
        // TODO данные. Позже здесь будет document.list через WebSocket.
        this.documents = [
          {
            id: 15,
            title: 'Курсовой проект',
            version: 7,
            updatedAt: 'Сегодня, 14:20',
            conflicts: 2,
          },
          {
            id: 16,
            title: 'Техническая документация',
            version: 3,
            updatedAt: 'Вчера, 18:45',
            conflicts: 0,
          },
          {
            id: 17,
            title: 'План разработки',
            version: 2,
            updatedAt: '01.12.2026, 12:30',
            conflicts: 0,
          },
        ]
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    },

    createDocument(title) {
      const document = {
        id: Date.now(),
        title: title.trim(),
        version: 1,
        updatedAt: 'Только что',
        conflicts: 0,
      }

      this.documents.unshift(document)

      return document
    },

    renameDocument(id, title) {
      const document = this.documents.find(doc => doc.id === id)

      if (document) {
        document.title = title.trim()
      }
    },

    deleteDocument(id) {
      this.documents = this.documents.filter(doc => doc.id !== id)
    },
  },
})
