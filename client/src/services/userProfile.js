const STORAGE_KEY = 'coeditor.nickname'

export function getNickname() {
  return sessionStorage.getItem(STORAGE_KEY) || ''
}

export function saveNickname(value) {
  const nickname = String(value ?? '').trim()
  if (!nickname) throw new Error('Введите ник')
  if (nickname.length > 32) throw new Error('Ник должен содержать не более 32 символов')
  sessionStorage.setItem(STORAGE_KEY, nickname)
  return nickname
}