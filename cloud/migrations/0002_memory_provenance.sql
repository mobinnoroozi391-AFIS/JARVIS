-- One-time migration for the existing jarvis-memory D1 database.
-- Already applied to the connected production database on 2026-12-31.
ALTER TABLE memories ADD COLUMN source_device_label TEXT NOT NULL DEFAULT 'Unknown device';
ALTER TABLE memories ADD COLUMN event_at INTEGER;
ALTER TABLE memories ADD COLUMN location_label TEXT;
ALTER TABLE memories ADD COLUMN importance INTEGER NOT NULL DEFAULT 0;
CREATE INDEX IF NOT EXISTS idx_memories_source_time ON memories(account_id, source_device_id, event_at);
