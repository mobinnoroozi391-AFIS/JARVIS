CREATE TABLE IF NOT EXISTS devices (
  device_id TEXT PRIMARY KEY,
  label TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  last_seen_at INTEGER NOT NULL,
  revoked_at INTEGER
);
CREATE TABLE IF NOT EXISTS memories (
  memory_id TEXT PRIMARY KEY,
  kind TEXT NOT NULL CHECK(kind IN ('SHORT_TERM','LONG_TERM','OPERATIONAL')),
  text TEXT NOT NULL,
  created_at INTEGER NOT NULL,
  updated_at INTEGER NOT NULL,
  version INTEGER NOT NULL DEFAULT 1,
  deleted_at INTEGER,
  source_device_id TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_memories_updated ON memories(updated_at, memory_id);
CREATE INDEX IF NOT EXISTS idx_memories_kind_updated ON memories(kind, updated_at);
