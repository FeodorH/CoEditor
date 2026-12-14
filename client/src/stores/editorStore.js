import { defineStore } from 'pinia'
import { api } from '../services/api.js'
import { getNickname } from '../services/userProfile.js'

export const useEditorStore = defineStore('editor', {
  state: () => ({
    document: null,
    content: '',
    revision: 0,
    participants: [],
    loading: false,
    error: null,
    nickname: getNickname(),
    pendingOperationIds: [],
  }),
  actions: {
    async openDocument(documentId) {
      this.loading = true
      this.error = null
      try {
        const result = await api.openDocument(documentId)
        const document = result?.document ?? result
        if (!document) throw new Error('Пустой ответ document.open')
        this.document = document
        this.content = document.content ?? result.content ?? ''
        this.revision = Number(result.revision ?? document.revision ?? 0)
        this.participants = result.participants ?? []
      } catch (error) {
        this.error = error.message
        this.document = null
        this.content = ''
        this.revision = 0
        this.participants = []
      } finally { this.loading = false }
    },
    updateContent(value) { this.content = value },
    async sendOperation(operation) {
      if (!this.document) return
      const request = { ...operation, base_revision: this.revision }
      this.pendingOperationIds.push(request.op_id)
      try {
        const result = await api.sendOperation({ documentId: this.document.id, operation: request })
        if (result.revision != null) this.revision = Math.max(this.revision, Number(result.revision))
        this.pendingOperationIds = this.pendingOperationIds.filter(id => id !== request.op_id)
        return result
      } catch (error) {
        this.pendingOperationIds = this.pendingOperationIds.filter(id => id !== request.op_id)
        this.error = error.message || 'Не удалось отправить изменение'
        throw error
      }
    },
    async sendCursor({ anchor, head }) {
      if (!this.document) return
      try { await api.sendCursor({ documentId: this.document.id, anchor, head, revision: this.revision }) }
      catch (error) { console.debug('[sendCursor]', error.message) }
    },
    async renameDocument(title) {
      if (!this.document) throw new Error('Документ не открыт')
      const trimmed = String(title ?? '').trim()
      if (!trimmed || trimmed === this.document.title) return
      const updated = await api.renameDocument(this.document.id, trimmed)
      this.document.title = updated?.title ?? trimmed
      return this.document.title
    },
    applyServerEvent(message) {
      const payload = message?.payload ?? {}
      if (!this.document || String(payload.document_id) !== String(this.document.id)) return
      switch (message.type) {
        case 'document.operation': {
          if (payload.revision != null) this.revision = Math.max(this.revision, Number(payload.revision))
          if (payload.nickname === this.nickname || this.pendingOperationIds.includes(payload.op_id)) return
          // Позицию и диапазон передаёт сервер уже в координатах актуального документа.
          const position = Number(payload.position) || 0
          const removed = Number(payload.delete_length) || 0
          this.content = this.content.slice(0, position) + (payload.insert_text || '') + this.content.slice(position + removed)
          break
        }
        case 'presence.join':
        case 'presence.update': {
          const person = payload.participant ?? payload
          const nickname = person.nickname
          if (!nickname) break
          const index = this.participants.findIndex(p => p.nickname === nickname)
          if (index >= 0) this.participants[index] = { ...this.participants[index], ...person }
          else this.participants.push(person)
          break
        }
        case 'presence.leave':
          this.participants = this.participants.filter(p => p.nickname !== payload.nickname)
          break
        case 'presence.cursor': {
          const nickname = payload.nickname
          if (!nickname || nickname === this.nickname) break
          const index = this.participants.findIndex(p => p.nickname === nickname)
          const participant = { nickname, anchor: payload.anchor, head: payload.head, color: payload.color }
          if (index >= 0) this.participants[index] = { ...this.participants[index], ...participant }
          else this.participants.push(participant)
          break
        }
        case 'document.snapshot':
          if (typeof payload.content === 'string') this.content = payload.content
          if (payload.revision != null) this.revision = Number(payload.revision)
          break
      }
    },
    async closeDocument() {
      if (this.document) { try { await api.closeDocument(this.document.id) } catch (error) { console.warn('[closeDocument]', error) } }
      this.clearDocument()
    },
    clearDocument() {
      this.document = null
      this.content = ''
      this.revision = 0
      this.participants = []
      this.pendingOperationIds = []
      this.error = null
    },
  },
})
