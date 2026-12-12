-- Bound retention cleanup and admin history queries so they do not scan every row.
CREATE INDEX IF NOT EXISTS idx_testing_events_occurred_at ON testing_events(occurred_at);
CREATE INDEX IF NOT EXISTS idx_testing_events_user_occurred ON testing_events(user_id, occurred_at DESC);
CREATE INDEX IF NOT EXISTS idx_testing_users_last_seen ON testing_users(last_seen_at);
CREATE INDEX IF NOT EXISTS idx_testing_users_first_seen ON testing_users(first_seen_at);
