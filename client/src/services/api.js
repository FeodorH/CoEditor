import { websocket } from './websocket.js'
import { getNickname } from './userProfile.js'

async function ensureSession() {
  const nickname = getNickname()
  if (!nickname) throw new Error('Сначала укажите свой ник')
  await websocket.connect(nickname)
}

export const api = {
  connect: async () => { await ensureSession(); return websocket.connectionInfo() },
  disconnect: () => websocket.disconnect(),
  onEvent: (listener) => websocket.onEvent(listener),
  onStatus: (listener) => websocket.onStatus(listener),
  getConnectionInfo: () => websocket.connectionInfo(),

  async listDocuments() { await ensureSession(); const r = await websocket.request('document.list'); return r.documents ?? [] },
  async createDocument(title) { await ensureSession(); const r = await websocket.request('document.create', { title }); return r.document },
  async openDocument(documentId) { await ensureSession(); return websocket.request('document.open', { document_id: documentId }) },
  async closeDocument(documentId) { await ensureSession(); return websocket.request('document.close', { document_id: documentId }) },
  async renameDocument(documentId, title) { await ensureSession(); const r = await websocket.request('document.rename', { document_id: documentId, title }); return r.document },
  async deleteDocument(documentId) { await ensureSession(); return websocket.request('document.delete', { document_id: documentId }) },

  async sendOperation({ documentId, operation }) {
    await ensureSession()
    return websocket.request('document.edit', {
      document_id: documentId,
      op_id: operation.op_id,
      base_revision: operation.base_revision,
      position: operation.position,
      delete_length: operation.delete_length,
      insert_text: operation.insert_text,
    })
  },
  async sendCursor({ documentId, anchor, head, revision }) {
    await ensureSession()
    return websocket.request('presence.cursor', { document_id: documentId, anchor, head, revision })
  },
}
