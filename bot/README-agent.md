# CoEditor Bot Agent

Отдельный Prolog WebSocket-клиент для разрешения конфликтов. Существующий Prolog Worker не меняется: агент не подключается к порту 5050 и не использует его алгоритм.

## Что делает

1. Подключается к WebSocket-серверу CoEditor (`ws://app:8081` по умолчанию).
2. Регистрируется командой `bot.register` и ожидает событие `bot.conflict_assigned`.
3. Собирает итоговый текст из вариантов конфликта.
4. Отправляет обычную команду `conflict.resolve` от собственного `user_id`.
5. При разрыве соединения переподключается через 2 секунды.

## Протокол назначения

Сервер регистрирует соединение агента через `bot.register`. Клиент назначает конфликт командой `bot.assign_conflict` с `document_id` и `conflict_id`. Сервер проверяет, что конфликт ещё не разрешён, и адресно отправляет агенту событие следующего формата:

```json
{
  "type": "bot.conflict_assigned",
  "payload": {
    "document_id": 15,
    "conflict_id": "conflict-15-1",
    "conflict": {
      "original_text": "исходный текст",
      "variants": [
        {"user_id": "user-1", "text": "вариант А"},
        {"user_id": "user-2", "text": "вариант Б"}
      ]
    }
  }
}
```

Ответ агента — стандартный запрос, уже поддерживаемый вашим сервером:

```json
{
  "type": "conflict.resolve",
  "request_id": "UUID",
  "payload": {
    "document_id": 15,
    "conflict_id": "conflict-15-1",
    "resolution_text": "итоговый текст"
  }
}
```

## Стратегия разрешения

`src/strategy.pl` сохраняет все уникальные непустые тексты вариантов в исходном порядке, разделяя их пустой строкой. Если вариантов нет — возвращает `original_text`. Это детерминированная стратегия без потери целых вариантов, но она не может гарантировать семантически правильное слияние взаимоисключающих редакций. В частности, бот гарантирует сформировать и отправить текстовый результат, а не гарантирует, что результат будет редакторски идеальным.

## Запуск в Docker Compose

Добавьте в `docker-compose.yml` рядом с `app`:

```yaml
  bot-agent:
    build: ./bot/agent
    container_name: coeditor-bot-agent
    environment:
      COEDITOR_WS_URL: "ws://app:8081"
    depends_on:
      - app
    restart: unless-stopped
```

Архив распаковывается в корень проекта, где уже находятся каталоги `server/`, `client/`, `bot/`. После добавления сервиса пересоберите его:

```bash
docker compose build bot-agent
docker compose up -d bot-agent
docker compose logs -f bot-agent
```

Если ваш Compose-файл находится в `server/`, измените build context на `../bot/agent` (или перенесите сервисный блок в корневой Compose-файл).

## Локальный запуск

Нужен SWI-Prolog с библиотекой `http/websocket`:

```bash
COEDITOR_WS_URL=ws://localhost:8081 swipl -q -s bot/agent/src/main.pl -g coeditor_agent:main
```

## Тест стратегии

```bash
swipl -q -g "load_files('bot/agent/test/strategy_tests.pl'), run_tests, halt"
```
