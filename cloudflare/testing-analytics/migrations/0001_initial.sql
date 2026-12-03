CREATE TABLE IF NOT EXISTS testing_users (
  user_id TEXT PRIMARY KEY,
  auth_provider TEXT NOT NULL,
  email TEXT,
  username TEXT,
  first_seen_at TEXT NOT NULL,
  last_seen_at TEXT NOT NULL,
  consented_at TEXT,
  app_version TEXT,
  device_model TEXT,
  platform TEXT NOT NULL DEFAULT 'android'
);
CREATE TABLE IF NOT EXISTS testing_events (
  event_id TEXT PRIMARY KEY,
  user_id TEXT NOT NULL,
  event_type TEXT NOT NULL,
  event_day TEXT NOT NULL,
  occurred_at TEXT NOT NULL,
  duration_seconds INTEGER NOT NULL DEFAULT 0,
  metadata_json TEXT NOT NULL DEFAULT '{}'
);
CREATE INDEX IF NOT EXISTS idx_testing_events_user_day ON testing_events(user_id,event_day,occurred_at);
CREATE INDEX IF NOT EXISTS idx_testing_events_day_type ON testing_events(event_day,event_type);
CREATE TABLE IF NOT EXISTS testing_daily (
  user_id TEXT NOT NULL,
  event_day TEXT NOT NULL,
  active_seconds INTEGER NOT NULL DEFAULT 0,
  sessions INTEGER NOT NULL DEFAULT 0,
  stream_starts INTEGER NOT NULL DEFAULT 0,
  recording_starts INTEGER NOT NULL DEFAULT 0,
  chat_messages INTEGER NOT NULL DEFAULT 0,
  party_joins INTEGER NOT NULL DEFAULT 0,
  party_hosts INTEGER NOT NULL DEFAULT 0,
  crash_sessions INTEGER NOT NULL DEFAULT 0,
  last_active_at TEXT,
  PRIMARY KEY(user_id,event_day)
);
CREATE INDEX IF NOT EXISTS idx_testing_daily_day ON testing_daily(event_day);
CREATE TABLE IF NOT EXISTS testing_admin_tokens (
  token_hash TEXT PRIMARY KEY,
  created_at TEXT NOT NULL,
  last_used_at TEXT,
  revoked_at TEXT
);
