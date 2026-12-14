# Проверка Grammar Bot

## 1. Статические проверки

```bash
python3 -m py_compile morph/service.py
swipl -q -g "load_files('src/main.pl'), halt"
swipl -q -g "load_files('tests.pl'), run_tests, halt"
```

## 2. Проверка с CoEditor

1. Запустить CoEditor server и его PostgreSQL.
2. Установить зависимости из `requirements.txt` и запустить бота.
3. Открыть несколько документов. Для каждого документа должен появиться отдельный участник `GrammarBot-<document-id>`.
4. Создать новый документ. Бот должен подключиться не позднее следующего цикла discovery.
5. Быстро ввести несколько изменений. Проверка должна начаться после 5 секунд без текстовых операций.
6. Во время debounce и во время анализа продолжать редактирование. Все операции должны быть приняты; устаревшее исправление не должно отправляться.
7. Проверить `document.operation`, `presence.cursor`, `presence.join` и `presence.leave`: события присутствия не должны сбрасывать debounce.
8. Проверить собственное исправление: оно должно примениться один раз, без цикла повторных исправлений.
9. Проверить кириллицу, латиницу, emoji и символы вне BMP в начале текста, а также замену диапазона после emoji.
10. Удалить документ. Его worker должен завершиться, состояние документа — освободиться.
11. Перезапустить сервер/разорвать WebSocket. Worker должен переподключиться и перечитать актуальный снимок.

## 3. Проверка протокола

Сервер отправляет `connection.established` до ответов команд. Ответы имеют `type=response`, `request_id`, `status`, а успешный результат находится в `payload`. Событие `document.operation` содержит `op_id`, `nickname`, `revision`, `position`, `delete_length`, `insert_text`.

Команда редактирования использует поля `document_id`, `op_id`, `base_revision`, `position`, `delete_length`, `insert_text`. Координаты — UTF-16 code units.
