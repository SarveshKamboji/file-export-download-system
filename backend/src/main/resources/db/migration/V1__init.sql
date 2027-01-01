CREATE TABLE invoice (
  id BIGSERIAL PRIMARY KEY,
  invoice_no TEXT NOT NULL UNIQUE,
  customer_name TEXT NOT NULL,
  amount NUMERIC(14,2) NOT NULL,
  currency CHAR(3) NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('DRAFT','SENT','PAID','OVERDUE')),
  issued_on DATE NOT NULL,
  due_on DATE NOT NULL
);
CREATE INDEX ON invoice (issued_on);
CREATE INDEX ON invoice (status, issued_on);

CREATE TABLE export_definition (
  id BIGSERIAL PRIMARY KEY,
  owner TEXT NOT NULL,
  name TEXT NOT NULL,
  columns JSONB NOT NULL,
  filters JSONB NOT NULL,
  format TEXT NOT NULL DEFAULT 'CSV' CHECK (format = 'CSV'),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  deleted_at TIMESTAMPTZ
);
CREATE INDEX ON export_definition (owner, created_at DESC) WHERE deleted_at IS NULL;

CREATE TABLE export_job (
  id BIGSERIAL PRIMARY KEY,
  definition_id BIGINT NOT NULL REFERENCES export_definition(id),
  owner TEXT NOT NULL,
  columns JSONB NOT NULL,
  filters JSONB NOT NULL,
  status TEXT NOT NULL CHECK (status IN ('QUEUED','RUNNING','READY','FAILED','EXPIRED')),
  attempts INT NOT NULL DEFAULT 0,
  next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  locked_at TIMESTAMPTZ,
  row_count BIGINT,
  file_key TEXT,
  file_size BIGINT,
  expires_at TIMESTAMPTZ,
  last_error TEXT,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  finished_at TIMESTAMPTZ
);
CREATE INDEX ON export_job (owner, created_at DESC, id DESC);
CREATE INDEX ON export_job (owner, status, created_at DESC, id DESC);
CREATE INDEX ON export_job (next_attempt_at) WHERE status = 'QUEUED';
CREATE INDEX ON export_job (locked_at) WHERE status = 'RUNNING';
CREATE INDEX ON export_job (expires_at) WHERE status = 'READY';
