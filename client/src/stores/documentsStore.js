import { defineStore } from 'pinia'
import { api } from  '../services/api'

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
        this.documents = await api.listDocuments()
      } catch (error) {
        this.error = error.message
      } finally {
        this.loading = false
      }
    },

    async createDocument(title) {
      this.error = null

      try {
        const document = await api.createDocument(title.trim())
        this.documents.unshift(document)
        return document
      } catch (error) {
        this.error = error.message
        throw error
      }
    },

    async renameDocument(id, title) {
      this.error = null

      try {
        const updated = await api.renameDocument(id, title.trim())

        const index = this.documents.findIndex(doc => doc.id === id)
        if (index !== -1) {
          this.documents[index] = { ...this.documents[index], ...updated }
        }

        return updated
      } catch (error) {
        this.error = error.message
        throw error
      }
    },

    async deleteDocument(id) {
      this.error = null

      try {
        await api.deleteDocument(id)
        this.documents = this.documents.filter(doc => doc.id !== id)
      } catch (error) {
        this.error = error.message
        throw error
      }
    },
  },
})