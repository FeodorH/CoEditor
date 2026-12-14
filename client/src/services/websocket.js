const DEFAULT_URL = 'ws://localhost:8081'
const DEFAULT_TIMEOUT = 15000

function createRequestId() {
  return globalThis.crypto?.randomUUID?.() || `req-${Date.now()}-${Math.random().toString(16).slice(2)}`
}

class WebSocketClient {
  constructor() {
    this.socket = null
    this.pending = new Map()
    this.eventListeners = new Set()
    this.statusListeners = new Set()
    this.connection = null
    this.sessionNickname = null
    this.connectionId = null
    this.joinPromise = null
  }

  get isConnected() { return this.socket?.readyState === WebSocket.OPEN }
  get status() {
    if (!this.socket || this.socket.readyState === WebSocket.CLOSED) return 'disconnected'
    if (this.socket.readyState === WebSocket.CONNECTING) return 'connecting'
    if (this.socket.readyState === WebSocket.CLOSING) return 'disconnecting'
    return 'connected'
  }

  onStatus(listener) { this.statusListeners.add(listener); listener(this.status); return () => this.statusListeners.delete(listener) }
  onEvent(listener) { this.eventListeners.add(listener); return () => this.eventListeners.delete(listener) }
  notifyStatus() { for (const listener of this.statusListeners) listener(this.status) }

  async openSocket(url = import.meta.env.VITE_WS_URL || DEFAULT_URL) {
    if (this.isConnected) return
    if (this.connection) return this.connection

    this.connection = new Promise((resolve, reject) => {
      let settled = false
      const socket = new WebSocket(url)
      this.socket = socket
      this.notifyStatus()
      const connectTimeout = setTimeout(() => {
        if (!settled) { settled = true; socket.close(); reject(new Error('Время ожидания подключения к серверу истекло')) }
      }, DEFAULT_TIMEOUT)

      socket.addEventListener('open', () => this.notifyStatus())
      socket.addEventListener('message', (event) => {
        let message
        try { message = JSON.parse(event.data) } catch { console.error('Некорректное JSON-сообщение:', event.data); return }

        if (message.type === 'connection.established') {
          this.connectionId = message.payload?.connection_id ?? null
          if (!settled) { settled = true; clearTimeout(connectTimeout); resolve() }
          this.notifyStatus()
          return
        }
        if (message.type === 'response' && message.request_id) {
          const pending = this.pending.get(message.request_id)
          if (pending) {
            clearTimeout(pending.timeout)
            this.pending.delete(message.request_id)
            if (message.status === 'ok') pending.resolve(message.payload ?? {})
            else { const error = new Error(message.error?.message || 'Ошибка сервера'); error.code = message.error?.code || 'server_error'; pending.reject(error) }
          }
          return
        }
        for (const listener of this.eventListeners) listener(message)
      })
      socket.addEventListener('error', () => {
        if (!settled) { settled = true; clearTimeout(connectTimeout); reject(new Error('Не удалось подключиться к WebSocket-серверу')) }
      })
      socket.addEventListener('close', () => {
        clearTimeout(connectTimeout)
        this.connection = null
        this.sessionNickname = null
        this.connectionId = null
        this.joinPromise = null
        this.notifyStatus()
        const error = new Error('Соединение с сервером закрыто')
        for (const pending of this.pending.values()) { clearTimeout(pending.timeout); pending.reject(error) }
        this.pending.clear()
        if (!settled) { settled = true; reject(error) }
      })
    })
    return this.connection
  }

  async connect(nickname, url) {
    await this.openSocket(url)
    if (!nickname) return this.connectionInfo()
    if (this.sessionNickname === nickname) return this.connectionInfo()
    if (this.joinPromise) return this.joinPromise
    this.joinPromise = this.request('session.join', { nickname }).then((result) => {
      this.sessionNickname = result.nickname || nickname
      return this.connectionInfo()
    }).finally(() => { this.joinPromise = null })
    return this.joinPromise
  }

  connectionInfo() { return { nickname: this.sessionNickname, connectionId: this.connectionId } }

  async request(type, payload = {}, options = {}) {
    if (!this.isConnected) await this.openSocket()
    const requestId = options.requestId || createRequestId()
    const timeoutMs = options.timeout ?? DEFAULT_TIMEOUT
    const message = { type, request_id: requestId, payload }
    return new Promise((resolve, reject) => {
      const timeout = setTimeout(() => { this.pending.delete(requestId); reject(new Error(`Истекло время ожидания ответа на команду ${type}`)) }, timeoutMs)
      this.pending.set(requestId, { resolve, reject, timeout })
      try { this.socket.send(JSON.stringify(message)) } catch (error) { clearTimeout(timeout); this.pending.delete(requestId); reject(error) }
    })
  }

  disconnect(code = 1000, reason = 'Client disconnect') {
    if (this.socket && this.socket.readyState < WebSocket.CLOSING) this.socket.close(code, reason)
  }
}

export const websocket = new WebSocketClient()
