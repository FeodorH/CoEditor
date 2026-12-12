# CoEditor Server

Сервер для совместного редактирования документов с ботом-ассистентом. Отвечает за WebSocket-соединения с клиентами, хранение документов и конфликтов в PostgreSQL, а также за взаимодействие с ботом по TCP (NDJSON).

## 📋 Требования

- **Java 21+** (или 17+, но рекомендуется 21)
- **Clojure CLI** (установленный через `deps.clj`, официальный установщик или SDKMAN)
- **Docker Desktop** (для PostgreSQL и, опционально, для самого сервера)
- **Git**

## 🗂️ Структура проекта

```
server/
├── deps.edn              # Зависимости Clojure
├── build.clj             # Сборка uberjar (опционально)
├── Dockerfile            # Образ сервера
├── docker-compose.yml    # Оркестрация: PostgreSQL + сервер
├── resources/
│   ├── config.edn        # Конфигурация (порты, DSN, таймауты)
│   ├── logback.xml       # Настройки логирования
│   └── migrations/       # SQL-миграции (Migratus)
├── src/coeditor/
│   ├── main.clj          # Точка входа (-main)
│   ├── config.clj        # Чтение конфигурации
│   ├── db/               # Слой БД (documents, batches, conflicts, subscriptions)
│   ├── ws/               # WebSocket (server, router, events, registry)
│   ├── transport/        # TCP-клиенты (ndjson, bot)
│   ├── service/          # Бизнес-логика (documents, conflicts, submit, scheduler)
│   └── util/             # Утилиты (ids, json, text)
└── tests/                # Тесты (плоские namespace'ы)
```

## 🚀 Быстрый старт

### 1. Клонировать репозиторий

```bash
git clone <URL-репозитория>
cd CoEditor/server
```

### 2. Запустить PostgreSQL

```bash
docker compose up -d db
```

Это создаст контейнер `coeditor-db` с базой `coeditor` (пользователь `coeditor`, пароль `coeditor`) на порту `5432`.

Проверить, что контейнер запущен:
```bash
docker compose ps
```

### 3. Настроить конфигурацию

Откройте `resources/config.edn`. По умолчанию:

```clojure
{:server {:host "0.0.0.0" :port 8081}
 :db     {:jdbc-url "jdbc:postgresql://localhost:5432/coeditor"
          :user "coeditor"
          :password "coeditor"
          :pool-size 10}
 :worker {:host "localhost" :port 5050 :timeout-ms 15000}
 :bot    {:host "localhost" :port 5051 :timeout-ms 15000}}
```

> **Важно:** параметры можно переопределить через переменные окружения (`COEDITOR_PORT`, `COEDITOR_DB_URL`, `COEDITOR_BOT_HOST` и т.д.). Это удобно для Docker.

### 4. Запустить сервер

#### Вариант А: через Docker Compose (рекомендуется)

```bash
docker compose up --build
```

Это соберёт образ сервера и запустит его вместе с PostgreSQL. Сервер будет доступен на порту `8081`.

#### Вариант Б: локально через Clojure CLI

```bash
clojure -M:run
```

Или через REPL (VS Code + Calva):
```clojure
(require 'coeditor.main)
(coeditor.main/-main)
```

При старте сервер:
1. Подключается к PostgreSQL.
2. Применяет миграции (создаёт таблицы).
3. Пытается подключиться к боту (`localhost:5051`). Если бот не запущен — логирует `WARN` и продолжает работу.
4. Запускает WebSocket-сервер на порту `8081`.

**Ожидаемый вывод:**
```
INFO coeditor.main - Запуск CoEditor Server...
INFO coeditor.db.core - Пул соединений с БД создан: jdbc:postgresql://localhost:5432/coeditor
INFO coeditor.db.core - Применяю миграции...
INFO migratus.core - Starting migrations
INFO migratus.core - Ending migrations
INFO coeditor.db.core - Миграции применены
INFO coeditor.ws.server - Запуск WebSocket-сервера на порту 8081
INFO coeditor.main - Сервер готов. WebSocket слушает порт 8081
```

Если бот недоступен, вы увидите:
```
WARN coeditor.main - Bot недоступен на localhost:5051. Сервер запустится, но submit_changes будет возвращать ошибку.
```

## 🧪 Проверка работоспособности

### Проверить WebSocket

Используйте PowerShell-скрипт `test-websocket.ps1` (в корне проекта) или любой WebSocket-клиент.

**Через PowerShell:**
```powershell
.\test-websocket.ps1
```

**Через `wscat` (если установлен Node.js):**
```bash
npx wscat -c ws://localhost:8081
```

Отправьте:
```json
{"type":"document.list","request_id":"req-1","payload":{}}
```

Ожидаемый ответ:
```json
{"type":"response","request_id":"req-1","status":"ok","payload":{"documents":[]}}
```

### Проверить `submit_changes` (требуется бот)

Если бот запущен на `localhost:5051`, отправьте:
```json
{"type":"document.submit_changes","request_id":"req-2","payload":{"document_id":1,"batch_id":"batch-1","base_version":1,"operations":[{"operation_id":"op-001","type":"insert","position":0,"delete_length":0,"insert_text":"Hello "}]}}
```

Ожидаемый ответ:
```json
{"type":"response","request_id":"req-2","status":"ok","payload":{"version":2,"content":"Hello ","processed_operation_ids":["op-001"],"created_conflict_ids":[]}}
```

Если бот не запущен:
```json
{"type":"response","request_id":"req-2","status":"error","error":{"code":"bot_unavailable","message":"Бот не подключён"}}
```

## 🔌 Взаимодействие с ботом

Сервер подключается к боту по **TCP NDJSON** на `localhost:5051` (порт настраивается в `config.edn`). Формат запроса и ответа — см. в `transport/bot.clj`.

**Важно:**
- Бот должен быть запущен **до** старта сервера (или сервер нужно перезапустить после запуска бота).
- Бот должен отвечать на NDJSON (одна строка JSON + `\n`).
- Если бот недоступен при старте, сервер всё равно запустится, но `submit_changes` будет возвращать `bot_unavailable`.

## 🗄️ Работа с БД

### Применить миграции вручную

Миграции применяются автоматически при старте сервера. Если нужно применить вручную:

```bash
docker exec -i coeditor-db psql -U coeditor -d coeditor < resources/migrations/001-init.up.sql
```

### Посмотреть таблицы

```bash
docker exec -it coeditor-db psql -U coeditor -d coeditor -c "\dt"
```

### Очистить БД (осторожно!)

```bash
docker compose down -v   # удалит том с данными
docker compose up -d db
```

## ⚙️ Переменные окружения

| Переменная | По умолчанию | Описание |
|---|---|---|
| `COEDITOR_PORT` | `8081` | Порт WebSocket-сервера |
| `COEDITOR_DB_URL` | `jdbc:postgresql://localhost:5432/coeditor` | DSN PostgreSQL |
| `COEDITOR_DB_USER` | `coeditor` | Пользователь БД |
| `COEDITOR_DB_PASSWORD` | `coeditor` | Пароль БД |
| `COEDITOR_BOT_HOST` | `localhost` | Хост бота |
| `COEDITOR_BOT_PORT` | `5051` | Порт бота |

## 🐳 Docker

### Собрать образ

```bash
docker build -t coeditor-server .
```

### Запустить только сервер (без Compose)

```bash
docker run -d \
  --name coeditor-server \
  -p 8081:8081 \
  -e COEDITOR_DB_URL="jdbc:postgresql://host.docker.internal:5432/coeditor" \
  -e COEDITOR_BOT_HOST="host.docker.internal" \
  coeditor-server
```

> `host.docker.internal` — специальный хост, который позволяет контейнеру обращаться к `localhost` хост-машины (где запущены PostgreSQL и бот).

## 🛠️ Troubleshooting

### `Address already in use: bind`

Порт `8081` уже занят. Остановите предыдущий процесс:
```powershell
netstat -ano | findstr :8081
taskkill /PID <PID> /F
```
Или измените порт в `config.edn` / через `COEDITOR_PORT`.

### `Connection refused` при подключении к боту

Бот не запущен или слушает другой порт. Проверьте:
```powershell
netstat -ano | findstr :5051
```
Если порт не слушается — запустите бота.

### `relation "documents" does not exist`

Миграции не применились. Проверьте, что контейнер `coeditor-db` запущен, и перезапустите сервер (миграции применяются при старте). Или примените вручную (см. выше).

### `UnsupportedClassVersionError`

Сервер запускается на старой Java. Установите JDK 21 и убедитесь, что `JAVA_HOME` указывает на неё.

### `No such namespace: ...` в REPL

После перезапуска REPL все `require` нужно выполнять заново. Используйте `(require 'coeditor.main)` (без `:reload`) или перезапустите Jack-in.