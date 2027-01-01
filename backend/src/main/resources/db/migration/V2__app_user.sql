CREATE TABLE app_user (
  id BIGSERIAL PRIMARY KEY,
  username TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  role TEXT NOT NULL CHECK (role IN ('ADMIN', 'VIEWER')),
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
