-- Документы: текущее состояние
CREATE TABLE documents (
  id            BIGSERIAL PRIMARY KEY,
  title         TEXT NOT NULL,
  content       TEXT NOT NULL DEFAULT '',
  version       INTEGER NOT NULL DEFAULT 1,
  updated_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- Батчи:
CREATE TABLE batches (
  id            TEXT PRIMARY KEY,
  document_id   BIGINT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
  request_hash  TEXT NOT NULL,
  result_json   JSONB NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_batches_document ON batches(document_id);

-- Конфликты: и решённые, и нерешённые
CREATE TABLE conflicts (
  id              TEXT PRIMARY KEY,
  document_id     BIGINT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
  batch_id        TEXT NOT NULL REFERENCES batches(id) ON DELETE CASCADE,
  position        INTEGER NOT NULL,
  original_text   TEXT NOT NULL,
  operation_ids   JSONB NOT NULL,
  variants        JSONB NOT NULL,
  status          TEXT NOT NULL
                  CHECK (status IN ('escalated_to_human',
                                    'resolved_by_bot',
                                    'resolved_by_human')),
  resolved_text   TEXT,
  resolved_by     TEXT,
  resolved_at     TIMESTAMPTZ,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX idx_conflicts_document_status ON conflicts(document_id, status);

-- Подписки на документы (in-memory реестр — источник правды,
-- таблица нужна только для восстановления после рестарта, опционально)
CREATE TABLE subscriptions (
  connection_id TEXT NOT NULL,
  document_id   BIGINT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
  user_id       TEXT NOT NULL,
  PRIMARY KEY (connection_id, document_id)
);