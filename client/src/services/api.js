import { websocket } from './websocket.js'

export const api = {
  connect: () => websocket.connect(),
  disconnect: () => websocket.disconnect(),
  onEvent: (listener) => websocket.onEvent(listener),
  onStatus: (listener) => websocket.onStatus(listener),
  getConnectionInfo: () => websocket.connectionInfo(),

  async listDocuments() {
    const result = await websocket.request('document.list')
    return result.documents ?? []
  },

  async createDocument(title) {
    const result = await websocket.request('document.create', { title })
    return result.document
  },

  async openDocument(documentId) {
    return websocket.request('document.open', { document_id: documentId })
  },

  closeDocument(documentId) {
    return websocket.request('document.close', { document_id: documentId })
  },

  async renameDocument(documentId, title) {
    const result = await websocket.request('document.rename', {
      document_id: documentId,
      title,
    })
    return result.document
  },

  deleteDocument(documentId) {
    return websocket.request('document.delete', { document_id: documentId })
  },

  submitChanges({ documentId, batchId, baseVersion, operations }) {
    return websocket.request('document.submit_changes', {
      document_id: documentId,
      batch_id: batchId,
      base_version: baseVersion,
      operations,
    })
  },

  async listConflicts(documentId, status = 'unresolved') {
    const result = await websocket.request('conflict.list', {
      document_id: documentId,
      status,
    })
    return result.conflicts ?? []
  },

  assignConflictToBot(documentId, conflictId) {
    return websocket.request('bot.assign_conflict', {
      document_id: documentId,
      conflict_id: conflictId,
    })
  },

  resolveConflict(documentId, conflictId, resolutionText) {
    return websocket.request('conflict.resolve', {
      document_id: documentId,
      conflict_id: conflictId,
      resolution_text: resolutionText,
    })
  },
}
