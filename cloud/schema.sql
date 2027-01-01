CREATE TABLE IF NOT EXISTS accounts (
  account_id TEXT PRIMARY KEY,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS rate_limits (
  bucket TEXT PRIMARY KEY,
  window_started_at INTEGER NOT NULL,
  hits INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS devices (
  device_id TEXT PRIMARY KEY,
  account_id TEXT NOT NULL,
  label TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  revoked_at INTEGER,
  FOREIGN KEY(account_id) REFERENCES accounts(account_id)
);
CREATE INDEX IF NOT EXISTS idx_devices_account ON devices(account_id, created_at);
CREATE TABLE IF NOT EXISTS memories (
  memory_id TEXT PRIMARY KEY,
  account_id TEXT NOT NULL,
  kind TEXT NOT NULL CHECK(kind IN ('SHORT_TERM','LONG_TERM','OPERATIONAL')),
  text TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  version INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  source_device_id TEXT NOT NULL,
  source_device_label TEXT NOT NULL DEFAULT 'Unknown device',
  event_at INTEGER,
  location_label TEXT,
  importance INTEGER NOT NULL DEFAULT 0,
  FOREIGN KEY(account_id) REFERENCES accounts(account_id)
);
CREATE INDEX IF NOT EXISTS idx_memories_updated ON memories(account_id, updated_at, memory_id);
CREATE INDEX IF NOT EXISTS idx_memories_kind_updated ON memories(account_id, kind, updated_at);
CREATE INDEX IF NOT EXISTS idx_memories_source_time ON memories(account_id, source_device_id, event_at);
