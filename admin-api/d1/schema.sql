-- CastDoo Admin status storage (idempotent).
CREATE TABLE IF NOT EXISTS infra_servers (
 id TEXT PRIMARY KEY,name TEXT NOT NULL,provider TEXT NOT NULL,account_slot TEXT NOT NULL DEFAULT '',
 role TEXT NOT NULL DEFAULT 'api',endpoint TEXT NOT NULL,health_path TEXT NOT NULL DEFAULT '/health',
 enabled INTEGER NOT NULL DEFAULT 1,paused INTEGER NOT NULL DEFAULT 0,drain INTEGER NOT NULL DEFAULT 0,
 weight REAL NOT NULL DEFAULT 0,metadata_json TEXT NOT NULL DEFAULT '{}',updated_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS infra_status_current (
 server_id TEXT PRIMARY KEY REFERENCES infra_servers(id) ON DELETE CASCADE,health TEXT NOT NULL,
 http_status INTEGER,latency_ms INTEGER,error TEXT,checked_at INTEGER NOT NULL,payload_json TEXT NOT NULL DEFAULT '{}'
);
CREATE TABLE IF NOT EXISTS infra_status_history (
 id INTEGER PRIMARY KEY AUTOINCREMENT,server_id TEXT NOT NULL,health TEXT NOT NULL,http_status INTEGER,
 latency_ms INTEGER,error TEXT,checked_at INTEGER NOT NULL,expires_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_infra_status_history_expiry ON infra_status_history(expires_at);
CREATE INDEX IF NOT EXISTS idx_infra_status_history_server_time ON infra_status_history(server_id,checked_at);
CREATE TABLE IF NOT EXISTS infra_status_daily (
 server_id TEXT NOT NULL,day TEXT NOT NULL,checks INTEGER NOT NULL DEFAULT 0,healthy_checks INTEGER NOT NULL DEFAULT 0,
 unhealthy_checks INTEGER NOT NULL DEFAULT 0,avg_latency_ms REAL,max_latency_ms INTEGER,updated_at INTEGER NOT NULL,
 expires_at INTEGER NOT NULL,PRIMARY KEY(server_id,day)
);
CREATE INDEX IF NOT EXISTS idx_infra_status_daily_expiry ON infra_status_daily(expires_at);
CREATE TABLE IF NOT EXISTS infra_routing_config (
 id INTEGER PRIMARY KEY CHECK(id=1),render_weight REAL NOT NULL,cloudflare_1_weight REAL NOT NULL,
 cloudflare_2_weight REAL NOT NULL,auto_mode INTEGER NOT NULL,creation_paused INTEGER NOT NULL,updated_at INTEGER NOT NULL
);
INSERT INTO infra_routing_config VALUES(1,0,30,70,1,0,1796732718635) ON CONFLICT(id) DO NOTHING;
INSERT INTO infra_servers VALUES
('cf-chat-relay-1','Cloudflare Chat Relay 1','cloudflare','cloudflare-account-3','chat-relay','https://castdoo-chat-relay-01.gameyt444.workers.dev','/health',1,0,0,0,'{"worker":"castdoo-chat-relay-01","serverType":"chat-relay","accountEmail":"gameyt444@gmail.com","requestLimitPerDay":100000,"requestLimitPeriod":"UTC-day"}',1797760000000),
('cf-party-1','Cloudflare Party 1','cloudflare','cloudflare-account-1','party-rooms','https://castdoo-party-cf1.mranit66.workers.dev','/api/voice/health',1,0,0,30,'{"worker":"castdoo-party-cf1","roomPrefix":"8","accountEmail":"mranit66@gmail.com","requestLimitPerDay":100000,"requestLimitPeriod":"UTC-day","cloudflareCombinedDailyRequestLimit":200000}',1797760000000),
('cf-party-2','Cloudflare Party 2','cloudflare','cloudflare-account-2','party-rooms','https://castdoo-party-cf2.castdoo-party-edge.workers.dev','/api/voice/health',1,0,0,35,'{"worker":"castdoo-party-cf2","roomPrefix":"9","accountEmail":"riderog27@gmail.com","requestLimitPerDay":100000,"requestLimitPeriod":"UTC-day","cloudflareCombinedDailyRequestLimit":200000}',1797760000000),
('cf-party-sentinel','Cloudflare Party Sentinel','cloudflare','cloudflare-account-4','party-rooms','https://castdoo-party-sentinel.castdoo-sentinel.workers.dev','/api/voice/health',1,0,0,35,'{"worker":"castdoo-party-sentinel","serverId":"cf-party-sentinel","roomDigits":4,"roomPrefix":"10","accountEmail":"sentinelxtreme6@gmail.com"}',1797760000000),
('cf-voice-1','Cloudflare Voice 1','cloudflare','cloudflare-account-1','voice-signaling','https://streamforge-cloudflare-voice.mranit66.workers.dev','/health',1,0,0,0,'{"worker":"streamforge-cloudflare-voice","serverType":"voice-signaling","accountEmail":"mranit66@gmail.com","quotaSharedWith":"cf-party-1","requestLimitPerDay":0,"requestLimitPeriod":"UTC-day"}',1797760000000),
('firebase-party-s4','Firebase Party S4','other','firebase-s4','party-rooms','https://streamforge-admin-api-y6ie.onrender.com','/health',1,0,0,0,'{"ownerOnly":true,"roomPrefix":"11","accountEmail":"mranit66@gmail.com","databaseRegion":"asia-southeast1","partyTransport":"firestore","renderServiceId":"srv-dc40ikuq1p3s73cic420","firebaseProjectId":"castdoo-riderog-s4"}',1797760000000),
('render-admin-api','Render Admin API','render','render','admin-api','https://streamforge-admin-api-y6ie.onrender.com','/health',1,0,0,0,'{"renderServiceId":"srv-dc40ikuq1p3s73cic420"}',1797760000000),
('render-chat-api','Render Chat API','render','render','chat-api','https://streamforge-chat-api.onrender.com','/health',1,0,0,0,'{"renderServiceId":"srv-dc0ttsrm8hqs73fk4jv0"}',1797760000000),
('render-signal-a','Render Signal A','render','render','party-signaling','https://streamforge-signal-a.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3sh5uq1p3s73c6up50"}',1797760000000),
('render-signal-b','Render Signal B','render','render','party-signaling','https://streamforge-signal-b.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3sh6t6e07s73df971g"}',1797760000000),
('render-signal-c','Render Signal C','render','render','party-signaling','https://streamforge-signal-c.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3sh7s9v7es73d58b4g"}',1797760000000),
('render-signal-d','Render Signal D','render','render','party-signaling','https://streamforge-signal-d.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3u7fec6qcc73bunhb0"}',1797760000000),
('render-signal-e','Render Signal E','render','render','party-signaling','https://streamforge-signal-e.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3u7gmc6qcc73bunlb0"}',1797760000000),
('render-signal-f','Render Signal F','render','render','party-signaling','https://streamforge-signal-f.onrender.com','/health',1,0,0,0,'{"group":"render-signal","renderServiceId":"srv-dc3u7ic9v7es73da8dh0"}',1797760000000)
ON CONFLICT(id) DO NOTHING;


-- Admin APK paired-device sessions. Only token hashes are stored.
CREATE TABLE IF NOT EXISTS admin_devices (
 token_hash TEXT PRIMARY KEY,
 label TEXT NOT NULL DEFAULT 'CastDoo Admin Android',
 created_at INTEGER NOT NULL,
 last_seen_at INTEGER NOT NULL,
 revoked_at INTEGER
);
CREATE INDEX IF NOT EXISTS idx_admin_devices_active ON admin_devices(revoked_at,last_seen_at);
CREATE TABLE IF NOT EXISTS admin_pair_attempts (
 ip_hash TEXT PRIMARY KEY,
 attempt_count INTEGER NOT NULL DEFAULT 0,
 window_started_at INTEGER NOT NULL,
 blocked_until INTEGER NOT NULL DEFAULT 0
);


-- Firebase-only Admin API telemetry.
CREATE TABLE IF NOT EXISTS infra_telemetry_batches (
 id INTEGER PRIMARY KEY AUTOINCREMENT, source TEXT NOT NULL, actor_id TEXT NOT NULL,
 app_version TEXT, provider TEXT, server_id TEXT, active_rooms INTEGER NOT NULL,
 room_poll_count INTEGER NOT NULL, poll_window_seconds INTEGER NOT NULL, request_count INTEGER NOT NULL,
 error_count INTEGER NOT NULL, latency_p50_ms INTEGER, latency_p95_ms INTEGER,
 stream_bytes INTEGER NOT NULL, metadata_json TEXT NOT NULL DEFAULT '{}', created_at INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_infra_telemetry_batches_created ON infra_telemetry_batches(created_at);
