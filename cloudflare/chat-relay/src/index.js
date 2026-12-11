const MAX_TTL_MS = 7 * 24 * 60 * 60 * 1000;
const MAX_CIPHER_BYTES = 24 * 1024;
const MAX_GROUP_MEMBERS = 100;
const MAX_CALL_PARTICIPANTS = 8;
const encoder = new TextEncoder();

function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" } });
}
function b64u(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
}
function unb64u(value) {
  const s = value.replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(s + "=".repeat((4 - s.length % 4) % 4));
  return Uint8Array.from(raw, c => c.charCodeAt(0));
}
function concat(...parts) {
  const out = new Uint8Array(parts.reduce((n, p) => n + p.length, 0));
  let at = 0;
  for (const p of parts) { out.set(p, at); at += p.length; }
  return out;
}
function b64urlFromBytes(bytes) { return b64u(bytes); }
async function identity(request, env) {
  const identityStartedAt = performance.now();
  const auth = request.headers.get("authorization") || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!token || token.length > 8192) throw new Error("AUTH_REQUIRED");
  const digest = await crypto.subtle.digest("SHA-256", encoder.encode(token));
  const cacheKey = new Request("https://identity-cache.castdoo.invalid/" + b64u(new Uint8Array(digest)));
  const cache = caches.default;
  const cached = await cache.match(cacheKey);
  if (cached) {
    const value = await cached.json();
    return { profileId: value.profileId, token, identityMs: Math.round(performance.now() - identityStartedAt), identityCacheHit: true };
  }
  const response = await fetch(env.SUPABASE_URL + "/functions/v1/castdoo-social", {
    method: "POST",
    headers: { "apikey": env.SUPABASE_ANON_KEY, "authorization": "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({ action: "sync_profile" })
  });
  if (!response.ok) throw new Error("AUTH_INVALID");
  const data = await response.json();
  const profileId = data?.profile?.id;
  if (typeof profileId !== "string" || !profileId) throw new Error("PROFILE_NOT_FOUND");
  // The token was validated by the Supabase function above. Cache this exact
  // token-to-profile mapping until its JWT expiry (capped at one hour), so
  // push-triggered inbox sync does not wait on a cold profile lookup.
  let identityTtl = 300;
  try {
    const claims = JSON.parse(new TextDecoder().decode(unb64u(token.split(".")[1] || "")));
    if (Number.isFinite(Number(claims.exp))) {
      identityTtl = Math.max(1, Math.min(3600, Number(claims.exp) - Math.floor(Date.now() / 1000)));
    }
  } catch {}
  await cache.put(cacheKey, new Response(JSON.stringify({ profileId }), { headers: { "cache-control": "public, max-age=" + identityTtl } }));
  return { profileId, token, identityMs: Math.round(performance.now() - identityStartedAt), identityCacheHit: false };
}
async function requireSocialConnections(request, env, profileId, targetIds) {
  const targets = [...new Set(targetIds.filter(id => typeof id === "string" && id && id !== profileId))];
  if (!targets.length) return;
  const cacheKey = new Request("https://social-access-cache.castdoo.invalid/" +
    encodeURIComponent(profileId) + "/" + encodeURIComponent([...targets].sort().join(",")));
  const cache = caches.default;
  let allowed = await cache.match(cacheKey);
  let ids;
  if (allowed) ids = await allowed.json();
  else {
    const token = (request.headers.get("authorization") || "").slice(7).trim();
    const response = await fetch(env.SUPABASE_URL + "/functions/v1/castdoo-social", {
      method: "POST",
      headers: { "apikey": env.SUPABASE_ANON_KEY, "authorization": "Bearer " + token, "content-type": "application/json" },
      body: JSON.stringify({ action: "social_connection_check", target_ids: targets })
    });
    if (!response.ok) throw new Error("SOCIAL_CONNECTION_CHECK_FAILED");
    const data = await response.json();
    ids = data.allowed_ids || [];
    await cache.put(cacheKey, new Response(JSON.stringify(ids), { headers: { "cache-control": "public, max-age=15" } }));
  }
  const set = new Set(ids);
  if (targets.some(id => !set.has(id))) throw new Error("NOT_CONNECTED");
}
async function requireMessageAccess(request, env, senderId, recipientId) {
  const cacheKey = new Request("https://message-access-cache.castdoo.invalid/" +
    encodeURIComponent(senderId) + "/" + encodeURIComponent(recipientId));
  const cache = caches.default;
  const cached = await cache.match(cacheKey);
  if (cached) {
    const access = await cached.json();
    if (!access.allowed) throw new Error(access.reason || "MESSAGE_NOT_ALLOWED");
    return;
  }
  const token = (request.headers.get("authorization") || "").slice(7).trim();
  const response = await fetch(env.SUPABASE_URL + "/functions/v1/castdoo-social", {
    method: "POST",
    headers: { "apikey": env.SUPABASE_ANON_KEY, "authorization": "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({ action: "message_access", target_profile_id: recipientId })
  });
  if (!response.ok) throw new Error("MESSAGE_ACCESS_CHECK_FAILED");
  const access = await response.json();
  await cache.put(cacheKey, new Response(JSON.stringify(access), { headers: { "cache-control": "public, max-age=5" } }));
  if (!access.allowed) throw new Error(access.reason || "MESSAGE_NOT_ALLOWED");
}
function responseError(error) {
  const message = String(error?.message || error);
  const status = message === "AUTH_REQUIRED" || message === "AUTH_INVALID" ? 401 :
    message === "PROFILE_NOT_FOUND" ? 403 :
    message === "INBOX_FULL" ? 429 :
    message === "NOT_MEMBER" || message === "NOT_FRIEND" || message === "NOT_CONNECTED" ||
    message === "DM_DISABLED" || message === "FOLLOW_REQUIRED" || message === "MESSAGE_NOT_ALLOWED" || message === "NOT_ALLOWED" ? 403 :
    message === "NOT_FOUND" || message === "MESSAGE_NOT_FOUND" ? 404 : 400;
  return json({ ok: false, error: message }, status);
}
async function callDo(stub, path, body, method = "POST") {
  const res = await stub.fetch("https://do.castdoo" + path, {
    method, headers: { "content-type": "application/json" },
    body: body === undefined ? undefined : JSON.stringify(body)
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(data.error || "CHAT_SERVICE_ERROR");
  return data;
}
async function webPush(env, sub, payload) {
  if (!env.VAPID_PRIVATE_KEY_PKCS8 || !env.VAPID_PUBLIC_KEY) return;
  const endpoint = new URL(sub.endpoint);
  const now = Math.floor(Date.now() / 1000);
  const header = b64u(encoder.encode(JSON.stringify({ typ: "JWT", alg: "ES256" })));
  const claims = b64u(encoder.encode(JSON.stringify({ aud: endpoint.origin, exp: now + 12 * 60 * 60, sub: "mailto:support@castdoo.app" })));
  const signingKey = await crypto.subtle.importKey("pkcs8", unb64u(env.VAPID_PRIVATE_KEY_PKCS8), { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, signingKey, encoder.encode(header + "." + claims)));
  const jwt = header + "." + claims + "." + b64u(sig);

  const uaPublic = unb64u(sub.p256dh);
  const authSecret = unb64u(sub.auth);
  const ephemeral = await crypto.subtle.generateKey({ name: "ECDH", namedCurve: "P-256" }, true, ["deriveBits"]);
  const asPublic = new Uint8Array(await crypto.subtle.exportKey("raw", ephemeral.publicKey));
  const uaKey = await crypto.subtle.importKey("raw", uaPublic, { name: "ECDH", namedCurve: "P-256" }, false, []);
  const shared = new Uint8Array(await crypto.subtle.deriveBits({ name: "ECDH", public: uaKey }, ephemeral.privateKey, 256));
  const authKey = await crypto.subtle.importKey("raw", shared, "HKDF", false, ["deriveBits"]);
  const info = concat(encoder.encode("WebPush: info\u0000"), uaPublic, asPublic);
  const ikm = new Uint8Array(await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt: authSecret, info }, authKey, 256));
  const salt = crypto.getRandomValues(new Uint8Array(16));
  const ikmKey = await crypto.subtle.importKey("raw", ikm, "HKDF", false, ["deriveBits"]);
  const cek = new Uint8Array(await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt, info: encoder.encode("Content-Encoding: aes128gcm\u0000") }, ikmKey, 128));
  const nonce = new Uint8Array(await crypto.subtle.deriveBits({ name: "HKDF", hash: "SHA-256", salt, info: encoder.encode("Content-Encoding: nonce\u0000") }, ikmKey, 96));
  const aesKey = await crypto.subtle.importKey("raw", cek, "AES-GCM", false, ["encrypt"]);
  const plain = concat(encoder.encode(JSON.stringify(payload)), new Uint8Array([2]));
  const encrypted = new Uint8Array(await crypto.subtle.encrypt({ name: "AES-GCM", iv: nonce, tagLength: 128 }, aesKey, plain));
  const recordSize = new Uint8Array([0, 0, 16, 0]);
  const body = concat(salt, recordSize, new Uint8Array([asPublic.length]), asPublic, encrypted);
  const response = await fetch(sub.endpoint, {
    method: "POST",
    headers: {
      "authorization": "vapid t=" + jwt + ", k=" + env.VAPID_PUBLIC_KEY,
      "content-encoding": "aes128gcm",
      "content-type": "application/octet-stream",
      "ttl": payload.kind === "incoming_call" ? "45" : "86400",
      "urgency": "high"
    },
    body
  });
  if (response.status === 404 || response.status === 410) return false;
  if (!response.ok) throw new Error("PUSH_DELIVERY_FAILED_" + response.status);
  return true;
}

export class UserInbox {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    state.blockConcurrencyWhile(async () => {
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS pending (message_id TEXT PRIMARY KEY, sender_id TEXT NOT NULL, room_id TEXT NOT NULL, kind TEXT NOT NULL, envelope TEXT NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS receipts (message_id TEXT PRIMARY KEY, sender_id TEXT NOT NULL, room_id TEXT NOT NULL, recipient_id TEXT NOT NULL, created_at INTEGER NOT NULL, delivered_at INTEGER, read_at INTEGER, expires_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS outgoing_receipts (message_id TEXT PRIMARY KEY, room_id TEXT NOT NULL, recipient_id TEXT NOT NULL, status INTEGER NOT NULL, updated_at INTEGER NOT NULL, expires_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS message_actions (message_id TEXT NOT NULL, actor_id TEXT NOT NULL, room_id TEXT NOT NULL, action TEXT NOT NULL, value TEXT NOT NULL DEFAULT '', created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL, PRIMARY KEY(message_id,actor_id,action))");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS inbox_meta (id INTEGER PRIMARY KEY CHECK(id=1), pending_count INTEGER NOT NULL DEFAULT 0)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS schema_meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
      state.storage.sql.exec("INSERT OR IGNORE INTO inbox_meta(id,pending_count) VALUES(1,0)");
      // Expiry lookups and cleanup must use indexes; full scans exhausted the free-tier DO row-read budget.
      state.storage.sql.exec("CREATE INDEX IF NOT EXISTS idx_pending_expiry_created ON pending(expires_at,created_at)");
      state.storage.sql.exec("CREATE INDEX IF NOT EXISTS idx_receipts_expiry ON receipts(expires_at)");
      state.storage.sql.exec("CREATE INDEX IF NOT EXISTS idx_outgoing_receipts_expiry_updated ON outgoing_receipts(expires_at,updated_at DESC)");
      state.storage.sql.exec("CREATE INDEX IF NOT EXISTS idx_message_actions_expiry_created ON message_actions(expires_at,created_at)");
      // Backfill old queued messages once per inbox, not on every cold start.
      const receiptMigration = state.storage.sql.exec("SELECT value FROM schema_meta WHERE key='receipt_backfill_v1'").toArray()[0];
      if (!receiptMigration) {
        state.storage.sql.exec("INSERT OR IGNORE INTO receipts(message_id,sender_id,room_id,recipient_id,created_at,expires_at) SELECT message_id,sender_id,room_id,CASE WHEN kind='direct_message' THEN room_id ELSE '' END,created_at,expires_at FROM pending");
        state.storage.sql.exec("INSERT OR REPLACE INTO schema_meta(key,value) VALUES('receipt_backfill_v1','done')");
      }
      // Keep queue capacity as a counter so each send does not COUNT-scan the inbox.
      const countMigration = state.storage.sql.exec("SELECT value FROM schema_meta WHERE key='pending_count_v1'").toArray()[0];
      if (!countMigration) {
        const pendingCount = this.state.storage.sql.exec("SELECT COUNT(*) AS total FROM pending").one().total;
        state.storage.sql.exec("UPDATE inbox_meta SET pending_count=? WHERE id=1", pendingCount);
        state.storage.sql.exec("INSERT OR REPLACE INTO schema_meta(key,value) VALUES('pending_count_v1','done')");
      }
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS push_subscriptions (instance TEXT PRIMARY KEY, endpoint TEXT NOT NULL, p256dh TEXT NOT NULL, auth TEXT NOT NULL, updated_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS identity_key (id INTEGER PRIMARY KEY CHECK(id=1), public_key TEXT NOT NULL, updated_at INTEGER NOT NULL)");
    });
  }
  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/connect" && request.headers.get("Upgrade") === "websocket") {
      const pair = new WebSocketPair();
      const client = pair[0], server = pair[1];
      this.state.acceptWebSocket(server);
      server.serializeAttachment({ profileId: url.searchParams.get("profileId") || "" });
      const pending = this.state.storage.sql.exec("SELECT message_id, sender_id, room_id, kind, envelope, created_at, expires_at FROM pending WHERE expires_at > ? ORDER BY expires_at, created_at LIMIT 100", Date.now()).toArray();
      for (const row of pending) server.send(JSON.stringify({ type: "envelope", ...row, envelope: JSON.parse(row.envelope) }));
      const actions = this.state.storage.sql.exec("SELECT message_id,actor_id,room_id,action,value,created_at FROM message_actions WHERE expires_at>? ORDER BY expires_at, created_at LIMIT 500", Date.now()).toArray();
      for (const row of actions) server.send(JSON.stringify({ type: "message_action", ...row }));
      return new Response(null, { status: 101, webSocket: client });
    }
    if (url.pathname === "/message-meta" && request.method === "GET") {
      const messageId = url.searchParams.get("messageId") || "";
      const row = this.state.storage.sql.exec("SELECT sender_id,room_id,recipient_id FROM receipts WHERE message_id=?", messageId).toArray()[0];
      return row ? json({ ok: true, senderId: row.sender_id, roomId: row.room_id, recipientId: row.recipient_id }) : json({ error: "MESSAGE_NOT_FOUND" }, 404);
    }
    if (url.pathname === "/action" && request.method === "POST") {
      const body = await request.json();
      const messageId = String(body.messageId || "");
      const actorId = String(body.actorId || "");
      const roomId = String(body.roomId || "");
      const action = String(body.action || "");
      const value = String(body.value || "").slice(0, 16);
      if (!messageId || !actorId || !roomId || !["delete_for_everyone", "reaction"].includes(action)) return json({ error: "INVALID_MESSAGE_ACTION" }, 400);
      const now = Date.now();
      const expiresAt = now + MAX_TTL_MS;
      this.state.storage.sql.exec(
        "INSERT INTO message_actions(message_id,actor_id,room_id,action,value,created_at,expires_at) VALUES(?,?,?,?,?,?,?) ON CONFLICT(message_id,actor_id,action) DO UPDATE SET value=excluded.value,created_at=excluded.created_at,expires_at=excluded.expires_at",
        messageId, actorId, roomId, action, value, now, expiresAt
      );
      const packet = JSON.stringify({ type: "message_action", messageId, actorId, roomId, action, value, createdAt: now });
      for (const ws of this.state.getWebSockets()) { try { ws.send(packet); } catch {} }
      await this.scheduleExpiry();
      return json({ ok: true });
    }
    if (url.pathname === "/pending" && request.method === "GET") {
      const rows = this.state.storage.sql.exec(
        "SELECT message_id,sender_id,room_id,kind,envelope,created_at,expires_at FROM pending WHERE expires_at > ? ORDER BY expires_at,created_at LIMIT 100",
        Date.now()
      ).toArray();
      return json({ ok: true, items: rows.map(row => ({ ...row, envelope: JSON.parse(row.envelope) })) });
    }
    if (url.pathname === "/receipt" && request.method === "POST") {
      const body = await request.json();
      if (!body.messageId || !body.roomId || !body.status) return json({ error: "INVALID_RECEIPT" }, 400);
      const status = body.status === "read" ? 2 : body.status === "delivered" ? 1 : 0;
      const now = Date.now();
      this.state.storage.sql.exec(
        "INSERT INTO outgoing_receipts(message_id,room_id,recipient_id,status,updated_at,expires_at) VALUES(?,?,?,?,?,?) ON CONFLICT(message_id) DO UPDATE SET status=MAX(outgoing_receipts.status,excluded.status),updated_at=excluded.updated_at,expires_at=excluded.expires_at",
        String(body.messageId), String(body.roomId), String(body.recipientId || ""), status, now, now + MAX_TTL_MS
      );
      // Persist and fan out the receipt from the same sender inbox DO. This avoids
      // a second /notify hop and keeps read receipts live across all sender devices.
      const packet = JSON.stringify({
        type: body.status,
        messageId: String(body.messageId),
        roomId: String(body.roomId),
        recipientId: String(body.recipientId || "")
      });
      for (const ws of this.state.getWebSockets()) { try { ws.send(packet); } catch {} }
      await this.scheduleExpiry();
      return json({ ok: true });
    }
    if (url.pathname === "/receipts" && request.method === "GET") {
      const rows = this.state.storage.sql.exec(
        "SELECT message_id,room_id,recipient_id,status,updated_at FROM outgoing_receipts WHERE expires_at>? ORDER BY expires_at,updated_at DESC LIMIT 500",
        Date.now()
      ).toArray();
      return json({ ok: true, items: rows });
    }
    if (url.pathname === "/key" && request.method === "POST") {
      const body = await request.json();
      if (typeof body.publicKey !== "string" || body.publicKey.length > 1024) return json({ error: "INVALID_PUBLIC_KEY" }, 400);
      this.state.storage.sql.exec("INSERT INTO identity_key(id,public_key,updated_at) VALUES(1,?,?) ON CONFLICT(id) DO UPDATE SET public_key=excluded.public_key,updated_at=excluded.updated_at", body.publicKey, Date.now());
      return json({ ok: true });
    }
    if (url.pathname === "/key" && request.method === "GET") {
      const row = this.state.storage.sql.exec("SELECT public_key FROM identity_key WHERE id=1").toArray()[0];
      return row ? json({ publicKey: row.public_key }) : json({ error: "NOT_FOUND" }, 404);
    }
    if (url.pathname === "/push/remove" && request.method === "POST") {
      const body = await request.json();
      this.state.storage.sql.exec("DELETE FROM push_subscriptions WHERE instance=?", String(body.instance || "default").slice(0, 120));
      return json({ ok: true });
    }
    if (url.pathname === "/push" && request.method === "POST") {
      const body = await request.json();
      if (!body.endpoint || !body.p256dh || !body.auth) return json({ error: "INVALID_SUBSCRIPTION" }, 400);
      const instance = String(body.instance || "default").slice(0, 120);
      this.state.storage.sql.exec("INSERT INTO push_subscriptions(instance,endpoint,p256dh,auth,updated_at) VALUES(?,?,?,?,?) ON CONFLICT(instance) DO UPDATE SET endpoint=excluded.endpoint,p256dh=excluded.p256dh,auth=excluded.auth,updated_at=excluded.updated_at", instance, body.endpoint, body.p256dh, body.auth, Date.now());
      const activeSubscriptions = this.state.storage.sql.exec("SELECT COUNT(*) AS total FROM push_subscriptions").one().total;
      console.log(JSON.stringify({ event: "push_endpoint_registered", activeSubscriptions }));
      return json({ ok: true, activeSubscriptions });
    }
    if (url.pathname === "/enqueue" && request.method === "POST") {
      const body = await request.json();
      if (!body.messageId || !body.senderId || !body.roomId || !body.envelope) return json({ error: "INVALID_ENVELOPE" }, 400);
      const encoded = JSON.stringify(body.envelope);
      if (encoder.encode(encoded).length > MAX_CIPHER_BYTES) return json({ error: "MESSAGE_TOO_LARGE" }, 413);
      // Idempotency: retrying a send with the same ID must never replace/rebroadcast it.
      const existingReceipt = this.state.storage.sql.exec("SELECT message_id FROM receipts WHERE message_id=?", String(body.messageId)).toArray()[0];
      const existingPending = this.state.storage.sql.exec("SELECT message_id FROM pending WHERE message_id=?", String(body.messageId)).toArray()[0];
      if (existingReceipt || existingPending) return json({ ok: true, duplicate: true, queued: Boolean(existingPending) });
      const queue = this.state.storage.sql.exec("SELECT pending_count AS total FROM inbox_meta WHERE id=1").one();
      if (queue.total >= 1000) return json({ error: "INBOX_FULL" }, 429);
      const now = Date.now();
      const expiresAt = Math.min(Number(body.expiresAt) || now + MAX_TTL_MS, now + MAX_TTL_MS);
      if (expiresAt <= now) return json({ error: "MESSAGE_EXPIRED" }, 400);
      const recipientId = String(body.recipientId || body.roomId);
      this.state.storage.sql.exec("INSERT OR IGNORE INTO pending(message_id,sender_id,room_id,kind,envelope,created_at,expires_at) VALUES(?,?,?,?,?,?,?)", body.messageId, body.senderId, body.roomId, String(body.kind || "message"), encoded, now, expiresAt);
      this.state.storage.sql.exec("UPDATE inbox_meta SET pending_count=pending_count+1 WHERE id=1");
      this.state.storage.sql.exec("INSERT OR IGNORE INTO receipts(message_id,sender_id,room_id,recipient_id,created_at,expires_at) VALUES(?,?,?,?,?,?)", body.messageId, body.senderId, body.roomId, recipientId, now, expiresAt);
      const sockets = this.state.getWebSockets();
      const packet = JSON.stringify({ type: "envelope", messageId: body.messageId, senderId: body.senderId, senderName: String(body.senderName || "CastDoo User").slice(0, 64), roomId: body.roomId, kind: body.kind || "message", envelope: body.envelope, createdAt: now, expiresAt });
      for (const ws of sockets) { try { ws.send(packet); } catch {} }
      if (sockets.length === 0) {
        const subs = this.state.storage.sql.exec("SELECT instance,endpoint,p256dh,auth FROM push_subscriptions").toArray();
        console.log(JSON.stringify({ event: "message_push_fanout", kind: body.kind || "message", subscriberCount: subs.length, reason: "recipient_not_connected" }));
        const pushTask = Promise.all(subs.map(async sub => {
          try {
            const ok = await webPush(this.env, sub, {
              title: String(body.senderName || "New message").slice(0, 64),
              body: body.kind === "group_invite" ? "You have a group invitation." : (String(body.senderName || "A CastDoo contact") + " sent you a message."),
              campaignId: body.messageId,
              messageId: body.messageId,
              roomId: body.kind === "direct_message" ? body.senderId : body.roomId,
              messageRoomId: body.roomId,
              senderId: body.senderId,
              kind: body.kind || "message",
              ...(encoder.encode(encoded).length <= 2500 ? { envelope: body.envelope } : {}),
              createdAt: now,
              priority: "high"
            });
            if (ok === false) this.state.storage.sql.exec("DELETE FROM push_subscriptions WHERE instance=?", sub.instance);
          } catch (error) {
            console.error(JSON.stringify({ event: "push_delivery_failed", status: String(error?.message || error).slice(0, 80) }));
          }
        }));
        // Keep the push send alive after the enqueue response without making chat POST wait for it.
        this.state.waitUntil(pushTask);
      } else {
        console.log(JSON.stringify({ event: "message_push_suppressed", reason: "recipient_connected", connectedSockets: sockets.length }));
      }
      await this.scheduleExpiry();
      return json({ ok: true, queued: sockets.length === 0 });
    }
    if (url.pathname === "/notify" && request.method === "POST") {
      const body = await request.json();
      const packet = JSON.stringify(body);
      const sockets = this.state.getWebSockets();
      for (const ws of sockets) { try { ws.send(packet); } catch {} }
      if ((body.push === true || body.type === "incoming_call") && sockets.length === 0) {
        const subs = this.state.storage.sql.exec("SELECT instance,endpoint,p256dh,auth FROM push_subscriptions").toArray();
        console.log(JSON.stringify({ event: "notification_push_fanout", kind: body.kind || body.type || "message", subscriberCount: subs.length, reason: "recipient_not_connected" }));
        const pushTask = Promise.all(subs.map(async sub => {
          try {
            const ok = await webPush(this.env, sub, {
              title: String(body.title || "CastDoo"), body: String(body.body || "You have a new update."),
              campaignId: String(body.campaignId || body.callId || Date.now()),
              roomId: String(body.roomId || body.callId || ""), kind: String(body.kind || body.type || "message"),
              senderId: String(body.senderId || body.callerId || ""), senderName: String(body.senderName || body.callerName || ""),
              callerId: String(body.callerId || ""), callerName: String(body.callerName || ""), callId: String(body.callId || ""),
              priority: "high"
            });
            if (ok === false) this.state.storage.sql.exec("DELETE FROM push_subscriptions WHERE instance=?", sub.instance);
          } catch (error) { console.error(JSON.stringify({ event: "push_delivery_failed", reason: String(error?.message || error).slice(0, 80) })); }
        }));
        this.state.waitUntil(pushTask);
      } else if (body.push === true || body.type === "incoming_call") {
        console.log(JSON.stringify({ event: "notification_push_suppressed", reason: "recipient_connected", connectedSockets: sockets.length }));
      }
      return json({ ok: true });
    }
    if (url.pathname === "/ack" && request.method === "POST") {
      const body = await request.json();
      const profileId = url.searchParams.get("profileId") || "";
      const row = this.state.storage.sql.exec("SELECT sender_id,room_id,recipient_id,delivered_at,read_at FROM receipts WHERE message_id=?", String(body.messageId || "")).toArray()[0];
      if (row && (row.recipient_id === profileId || row.recipient_id === "")) {
        const now = Date.now();
        if (body.read === true && !row.read_at) {
          this.state.storage.sql.exec("UPDATE receipts SET delivered_at=COALESCE(delivered_at,?),read_at=? WHERE message_id=?", now, now, body.messageId);
          this.state.storage.sql.exec("DELETE FROM pending WHERE message_id=?", body.messageId);
          await callDo(this.env.USER_INBOX.getByName(row.sender_id), "/receipt", { messageId: body.messageId, roomId: row.room_id, recipientId: profileId, status: "read" });
        } else if (!body.read && !row.delivered_at) {
          this.state.storage.sql.exec("UPDATE receipts SET delivered_at=? WHERE message_id=?", now, body.messageId);
          this.state.storage.sql.exec("DELETE FROM pending WHERE message_id=?", body.messageId);
          await callDo(this.env.USER_INBOX.getByName(row.sender_id), "/receipt", { messageId: body.messageId, roomId: row.room_id, recipientId: profileId, status: "delivered" });
        }
      }
      await this.scheduleExpiry();
      return json({ ok: true });
    }
    return json({ error: "NOT_FOUND" }, 404);
  }
  async webSocketMessage(ws, message) {
    let data;
    try { data = JSON.parse(message); } catch { return; }
    if (data.type === "ack" && data.messageId) {
      const profileId = ws.deserializeAttachment()?.profileId || "";
      const row = this.state.storage.sql.exec("SELECT sender_id,room_id,recipient_id,delivered_at,read_at FROM receipts WHERE message_id=?", String(data.messageId)).toArray()[0];
      // Keep receipt metadata after removing ciphertext from the offline queue.
      if (row && (row.recipient_id === profileId || row.recipient_id === "")) {
        const now = Date.now();
        if (data.read === true && !row.read_at) {
          this.state.storage.sql.exec("UPDATE receipts SET delivered_at=COALESCE(delivered_at,?),read_at=? WHERE message_id=?", now, now, data.messageId);
          const removed = this.state.storage.sql.exec("DELETE FROM pending WHERE message_id=? RETURNING message_id", data.messageId).toArray();
          if (removed.length) this.state.storage.sql.exec("UPDATE inbox_meta SET pending_count=MAX(0,pending_count-1) WHERE id=1");
          await callDo(this.env.USER_INBOX.getByName(row.sender_id), "/receipt", { messageId: data.messageId, roomId: row.room_id, recipientId: profileId, status: "read" });
        } else if (!data.read && !row.delivered_at) {
          this.state.storage.sql.exec("UPDATE receipts SET delivered_at=? WHERE message_id=?", now, data.messageId);
          const removed = this.state.storage.sql.exec("DELETE FROM pending WHERE message_id=? RETURNING message_id", data.messageId).toArray();
          if (removed.length) this.state.storage.sql.exec("UPDATE inbox_meta SET pending_count=MAX(0,pending_count-1) WHERE id=1");
          await callDo(this.env.USER_INBOX.getByName(row.sender_id), "/receipt", { messageId: data.messageId, roomId: row.room_id, recipientId: profileId, status: "delivered" });
        }
      }
      await this.scheduleExpiry();
    }
  }
  async scheduleExpiry() {
    const row = this.state.storage.sql.exec("SELECT MIN(expires_at) AS at FROM (SELECT expires_at FROM pending UNION ALL SELECT expires_at FROM receipts UNION ALL SELECT expires_at FROM outgoing_receipts UNION ALL SELECT expires_at FROM message_actions)").one();
    if (row.at) await this.state.storage.setAlarm(row.at);
    else await this.state.storage.deleteAlarm();
  }
  async alarm() {
    const now = Date.now();
    const expiredPending = this.state.storage.sql.exec("SELECT COUNT(*) AS total FROM pending WHERE expires_at <= ?", now).one().total;
    this.state.storage.sql.exec("DELETE FROM pending WHERE expires_at <= ?", now);
    if (expiredPending > 0) this.state.storage.sql.exec("UPDATE inbox_meta SET pending_count=MAX(0,pending_count-?) WHERE id=1", expiredPending);
    this.state.storage.sql.exec("DELETE FROM receipts WHERE expires_at <= ?", now);
    this.state.storage.sql.exec("DELETE FROM outgoing_receipts WHERE expires_at <= ?", now);
    this.state.storage.sql.exec("DELETE FROM message_actions WHERE expires_at <= ?", now);
    await this.scheduleExpiry();
  }
}

export class GroupRoom {
  constructor(state, env) {
    this.state = state;
    this.env = env;
    state.blockConcurrencyWhile(async () => {
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS group_meta (id INTEGER PRIMARY KEY CHECK(id=1), name TEXT NOT NULL, owner_id TEXT NOT NULL, created_at INTEGER NOT NULL)");
      const columns = state.storage.sql.exec("PRAGMA table_info(group_meta)").toArray().map(row => row.name);
      if (!columns.includes("group_id")) state.storage.sql.exec("ALTER TABLE group_meta ADD COLUMN group_id TEXT");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS members (profile_id TEXT PRIMARY KEY, role TEXT NOT NULL, joined_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE TABLE IF NOT EXISTS call_sessions (call_id TEXT PRIMARY KEY, caller_id TEXT NOT NULL, callee_id TEXT NOT NULL, caller_name TEXT NOT NULL, status TEXT NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL)");
      state.storage.sql.exec("CREATE INDEX IF NOT EXISTS idx_call_sessions_expiry ON call_sessions(expires_at)");
    });
  }
  async fetch(request) {
    const url = new URL(request.url);
    if (url.pathname === "/call" && request.headers.get("Upgrade") === "websocket") {
      const profileId = request.headers.get("x-profile-id") || "";
      if (!this.isMember(profileId)) return json({ error: "NOT_MEMBER" }, 403);
      if (this.state.getWebSockets().length >= MAX_CALL_PARTICIPANTS) return json({ error: "CALL_FULL" }, 409);
      const displayName = request.headers.get("x-display-name") || profileId;
      const peers = this.state.getWebSockets().map(peer => peer.deserializeAttachment()).filter(item => item?.profileId);
      const pair = new WebSocketPair();
      const client = pair[0], server = pair[1];
      this.state.acceptWebSocket(server);
      server.serializeAttachment({ profileId, displayName });
      server.send(JSON.stringify({ type: "ready", peers: peers.map(item => ({ memberId: item.profileId, displayName: item.displayName || item.profileId, muted: false, screenSharing: false })) }));
      const joined = JSON.stringify({ type: "peer-joined", memberId: profileId, displayName });
      for (const peer of this.state.getWebSockets()) { if (peer !== server) { try { peer.send(joined); } catch {} } }
      return new Response(null, { status: 101, webSocket: client });
    }
    if (url.pathname === "/call-init" && request.method === "POST") {
      const body = await request.json();
      const callerId = String(body.callerId || "");
      const calleeId = String(body.calleeId || "");
      const callId = String(body.callId || "");
      if (!callerId || !calleeId || callerId === calleeId || !callId) return json({ error: "INVALID_CALL" }, 400);
      const now = Date.now();
      this.state.storage.sql.exec("INSERT OR REPLACE INTO group_meta(id,name,owner_id,created_at,group_id) VALUES(1,?,?,?,?)", "Private call", callerId, now, callId);
      this.state.storage.sql.exec("DELETE FROM members");
      this.state.storage.sql.exec("INSERT INTO members(profile_id,role,joined_at) VALUES(?,?,?)", callerId, "caller", now);
      this.state.storage.sql.exec("INSERT INTO members(profile_id,role,joined_at) VALUES(?,?,?)", calleeId, "callee", now);
      this.state.storage.sql.exec("INSERT OR REPLACE INTO call_sessions(call_id,caller_id,callee_id,caller_name,status,created_at,expires_at) VALUES(?,?,?,?,?,?,?)", callId, callerId, calleeId, String(body.callerName || "CastDoo User").slice(0, 64), "ringing", now, now + 45000);
      await this.state.storage.setAlarm(now + 45000);
      return json({ ok: true, callId, status: "ringing" });
    }
    if (url.pathname === "/call-meta" && request.method === "GET") {
      const profileId = url.searchParams.get("profileId") || "";
      const callId = url.searchParams.get("callId") || "";
      const row = this.state.storage.sql.exec("SELECT call_id,caller_id,callee_id,caller_name,status,created_at,expires_at FROM call_sessions WHERE call_id=?", callId).toArray()[0];
      if (!row || !this.isMember(profileId)) return json({ error: "NOT_FOUND" }, 404);
      return json({ ok: true, ...row, members: this.members() });
    }
    if (url.pathname === "/call-status" && request.method === "POST") {
      const body = await request.json();
      const row = this.state.storage.sql.exec("SELECT call_id,caller_id,callee_id,status FROM call_sessions WHERE call_id=?", String(body.callId || "")).toArray()[0];
      const actor = String(body.profileId || "");
      const next = String(body.status || "");
      if (!row || !this.isMember(actor)) return json({ error: "NOT_FOUND" }, 404);
      if (!["accepted", "declined", "ended"].includes(next)) return json({ error: "INVALID_CALL_STATUS" }, 400);
      if (["ended", "declined", "missed"].includes(row.status)) return json({ ok: true, status: row.status, callerId: row.caller_id, calleeId: row.callee_id, members: this.members() });
      if (next === "accepted" && actor === row.caller_id) return json({ error: "NOT_MEMBER" }, 403);

      // Declining an invite removes only the invited participant. Declining
      // the original incoming call still declines the pending two-person call.
      if (next === "declined" && actor !== row.callee_id && actor !== row.caller_id) {
        this.state.storage.sql.exec("DELETE FROM members WHERE profile_id=?", actor);
        const remaining = this.members();
        return json({ ok: true, status: row.status, left: true, callerId: row.caller_id, calleeId: row.callee_id, members: remaining });
      }
      if (next === "declined" && (actor === row.callee_id || actor === row.caller_id)) {
        const now = Date.now();
        this.state.storage.sql.exec("UPDATE call_sessions SET status='declined',expires_at=? WHERE call_id=?", now + 60000, body.callId);
        await this.state.storage.setAlarm(now + 60000);
        return json({ ok: true, status: "declined", callerId: row.caller_id, calleeId: row.callee_id, members: this.members() });
      }

      // A leave removes only that user. Keep the group alive while at least
      // two participants remain; close it when one or zero would remain.
      if (next === "ended") {
        this.state.storage.sql.exec("DELETE FROM members WHERE profile_id=?", actor);
        const remaining = this.members();
        const nextStatus = remaining.length <= 1 ? "ended" : "accepted";
        const now = Date.now();
        const expiresAt = nextStatus === "accepted" ? now + 4 * 60 * 60 * 1000 : now + 60000;
        this.state.storage.sql.exec("UPDATE call_sessions SET status=?,expires_at=? WHERE call_id=?", nextStatus, expiresAt, body.callId);
        await this.state.storage.setAlarm(expiresAt);
        return json({ ok: true, status: nextStatus, left: true, callerId: row.caller_id, calleeId: row.callee_id, members: remaining });
      }

      const now = Date.now();
      const expiresAt = next === "accepted" ? now + 4 * 60 * 60 * 1000 : now + 60000;
      this.state.storage.sql.exec("UPDATE call_sessions SET status=?,expires_at=? WHERE call_id=?", next, expiresAt, body.callId);
      await this.state.storage.setAlarm(expiresAt);
      return json({ ok: true, status: next, callerId: row.caller_id, calleeId: row.callee_id, members: this.members() });
    }
    if (url.pathname === "/init" && request.method === "POST") {
      const body = await request.json();
      const members = [...new Set([body.ownerId, ...(body.members || [])].filter(Boolean))];
      if (!body.ownerId || members.length > MAX_GROUP_MEMBERS) return json({ error: "INVALID_GROUP" }, 400);
      this.state.storage.sql.exec("INSERT OR REPLACE INTO group_meta(id,name,owner_id,created_at,group_id) VALUES(1,?,?,?,?)", String(body.name || "New group").slice(0, 80), body.ownerId, Date.now(), body.groupId);
      this.state.storage.sql.exec("DELETE FROM members");
      for (const id of members) this.state.storage.sql.exec("INSERT OR REPLACE INTO members(profile_id,role,joined_at) VALUES(?,?,?)", id, id === body.ownerId ? "owner" : "member", Date.now());
      return json({ ok: true, members });
    }
    if (url.pathname === "/meta" && request.method === "GET") {
      const profileId = url.searchParams.get("profileId") || "";
      if (!this.isMember(profileId)) return json({ error: "NOT_MEMBER" }, 403);
      const meta = this.state.storage.sql.exec("SELECT group_id,name,owner_id,created_at FROM group_meta WHERE id=1").toArray()[0];
      if (!meta) return json({ error: "NOT_FOUND" }, 404);
      return json({ ...meta, members: this.members() });
    }
    if (url.pathname === "/members/add" && request.method === "POST") {
      const body = await request.json();
      const meta = this.state.storage.sql.exec("SELECT owner_id FROM group_meta WHERE id=1").toArray()[0];
      const activeCall = this.state.storage.sql.exec("SELECT call_id FROM call_sessions WHERE call_id=(SELECT group_id FROM group_meta WHERE id=1) AND status IN ('ringing','accepted')").toArray()[0];
      const actorAllowed = activeCall ? this.isMember(String(body.actorId || "")) : body.actorId === meta?.owner_id;
      if (!meta || !actorAllowed) return json({ error: "NOT_MEMBER" }, 403);
      const current = this.members();
      const additions = [...new Set((body.members || []).filter((id) => typeof id === "string" && id))].filter(id => !current.includes(id));
      const memberLimit = activeCall ? MAX_CALL_PARTICIPANTS : MAX_GROUP_MEMBERS;
      if (current.length + additions.length > memberLimit) return json({ error: activeCall ? "CALL_FULL" : "GROUP_FULL" }, 409);
      for (const id of additions) this.state.storage.sql.exec("INSERT OR IGNORE INTO members(profile_id,role,joined_at) VALUES(?,?,?)", id, "member", Date.now());
      return json({ ok: true, members: this.members() });
    }
    if (url.pathname === "/members/remove" && request.method === "POST") {
      const body = await request.json();
      const meta = this.state.storage.sql.exec("SELECT owner_id FROM group_meta WHERE id=1").toArray()[0];
      const actorId = String(body.actorId || "");
      const targetId = String(body.profileId || "");
      if (!meta || !targetId || (actorId !== meta.owner_id && actorId !== targetId)) return json({ error: "NOT_MEMBER" }, 403);
      if (targetId === meta.owner_id) {
        if (actorId !== meta.owner_id) return json({ error: "NOT_ALLOWED" }, 403);
        const successor = this.state.storage.sql.exec(
          "SELECT profile_id FROM members WHERE profile_id<>? ORDER BY joined_at LIMIT 1", targetId
        ).toArray()[0];
        if (successor) {
          this.state.storage.sql.exec("UPDATE members SET role='owner' WHERE profile_id=?", successor.profile_id);
          this.state.storage.sql.exec("UPDATE group_meta SET owner_id=? WHERE id=1", successor.profile_id);
          this.state.storage.sql.exec("DELETE FROM members WHERE profile_id=?", targetId);
          return json({ ok: true, ownerId: successor.profile_id, members: this.members(), ownerTransferred: true });
        }
        this.state.storage.sql.exec("DELETE FROM members");
        this.state.storage.sql.exec("DELETE FROM group_meta WHERE id=1");
        return json({ ok: true, groupClosed: true, members: [] });
      }
      this.state.storage.sql.exec("DELETE FROM members WHERE profile_id=?", targetId);
      return json({ ok: true, ownerId: meta.owner_id, members: this.members() });
    }
    if (url.pathname === "/message" && request.method === "POST") {
      const body = await request.json();
      if (!this.isMember(body.senderId)) return json({ error: "NOT_MEMBER" }, 403);
      const members = this.members().filter(id => id !== body.senderId);
      const envelopes = Array.isArray(body.envelopes) ? body.envelopes : [];
      if (envelopes.length !== members.length || envelopes.some(e => !members.includes(e.recipientId) || !e.ciphertext)) return json({ error: "MISSING_RECIPIENT_ENVELOPES" }, 400);
      const groupId = this.state.storage.sql.exec("SELECT group_id FROM group_meta WHERE id=1").toArray()[0]?.group_id || "";
      // Fan out to all member inboxes concurrently; sequential DO hops add up to
      // noticeable 10-20s delays as groups grow.
      await Promise.all(envelopes.map(async item => {
        const recipient = this.env.USER_INBOX.getByName(item.recipientId);
        return callDo(recipient, "/enqueue", {
          messageId: body.messageId, senderId: body.senderId, senderName: String(body.senderName || "CastDoo User").slice(0, 64), recipientId: item.recipientId, roomId: groupId,
          kind: String(body.kind || "group_message"), expiresAt: body.expiresAt,
          envelope: { ciphertext: item.ciphertext, ephemeralPublicKey: item.ephemeralPublicKey || "", salt: item.salt || "", nonce: item.nonce, senderId: body.senderId }
        });
      }));
      return json({ ok: true, recipients: envelopes.length });
    }
    return json({ error: "NOT_FOUND" }, 404);
  }
  isMember(id) { return this.state.storage.sql.exec("SELECT profile_id FROM members WHERE profile_id=?", id).toArray().length > 0; }
  members() { return this.state.storage.sql.exec("SELECT profile_id FROM members ORDER BY joined_at").toArray().map(x => x.profile_id); }
  async webSocketMessage(ws, message) {
    let packet;
    try { packet = JSON.parse(message); } catch { return; }
    if (!["offer", "answer", "ice", "speaking", "mute", "screen-share", "call_join", "call_offer", "call_answer", "call_ice", "call_leave", "call_mute"].includes(packet.type)) return;
    const attachment = ws.deserializeAttachment() || {};
    const senderId = attachment.profileId || "";
    const payload = JSON.stringify({ ...packet, from: senderId, memberId: senderId, senderId });
    const targetId = typeof packet.to === "string" ? packet.to : "";
    for (const peer of this.state.getWebSockets()) {
      if (peer === ws) continue;
      const target = peer.deserializeAttachment()?.profileId || "";
      if (targetId && target !== targetId) continue;
      try { peer.send(payload); } catch {}
    }
  }
  async webSocketClose(ws) {
    const attachment = ws.deserializeAttachment() || {};
    const senderId = attachment.profileId || "";
    const payload = JSON.stringify({ type: "peer-left", memberId: senderId, senderId });
    for (const peer of this.state.getWebSockets()) { try { peer.send(payload); } catch {} }
  }
  async alarm() {
    const now = Date.now();
    const call = this.state.storage.sql.exec("SELECT call_id,caller_id,callee_id,status,expires_at FROM call_sessions ORDER BY expires_at LIMIT 1").toArray()[0];
    if (!call || call.expires_at > now) {
      if (call) await this.state.storage.setAlarm(call.expires_at);
      return;
    }
    if (call.status === "ringing") {
      this.state.storage.sql.exec("UPDATE call_sessions SET status='missed',expires_at=? WHERE call_id=?", now + 60000, call.call_id);
      try { await callDo(this.env.USER_INBOX.getByName(call.caller_id), "/notify", { type: "call_missed", callId: call.call_id, roomId: call.call_id }); } catch {}
      await this.state.storage.setAlarm(now + 60000);
      return;
    }
    this.state.storage.sql.exec("DELETE FROM members");
    this.state.storage.sql.exec("DELETE FROM group_meta");
    this.state.storage.sql.exec("DELETE FROM call_sessions");
    await this.state.storage.deleteAlarm();
  }
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: corsHeaders() });
    if (url.pathname === "/health") return json({ ok: true, service: "castdoo-chat-relay-01", version: 1, at: Date.now() });
    if (url.pathname === "/v1/config" && request.method === "GET") {
      let servers = [];
      try { servers = JSON.parse(env.CHAT_SERVER_REGISTRY || "[]"); } catch {}
      return json({ version: 1, servers: servers.filter(item => item && item.enabled && typeof item.url === "string") });
    }
    const requestStartedAt = performance.now();
    let identityResult;
    try {
      identityResult = await identity(request, env);
      const { profileId } = identityResult;
      if (request.method === "GET" && url.pathname === "/api/voice/ice-servers") {
        const turnResponse = await fetch("https://rtc.live.cloudflare.com/v1/turn/keys/" + env.TURN_KEY_ID + "/credentials/generate-ice-servers", {
          method: "POST",
          headers: { "authorization": "Bearer " + env.TURN_KEY_SECRET, "content-type": "application/json" },
          body: JSON.stringify({ ttl: 86400 })
        });
        if (!turnResponse.ok) return json({ error: "TURN_CREDENTIALS_UNAVAILABLE" }, 502);
        const turnData = await turnResponse.json();
        const iceServers = (turnData.iceServers || []).map(item => ({
          ...item,
          urls: Array.isArray(item.urls) ? item.urls.filter(value => !String(value).includes(":53")) : item.urls
        }));
        return json({ iceServers });
      }
      if (request.method === "POST" && url.pathname === "/v1/keys") {
        const body = await request.json();
        const stub = env.USER_INBOX.getByName(profileId);
        const result = await callDo(stub, "/key", body);
        return json({ ...result, profileId });
      }
      if (request.method === "GET" && url.pathname.startsWith("/v1/keys/")) {
        const target = decodeURIComponent(url.pathname.slice("/v1/keys/".length));
        const stub = env.USER_INBOX.getByName(target);
        return json(await callDo(stub, "/key", undefined, "GET"));
      }
      if (request.method === "POST" && url.pathname === "/v1/push/register") {
        const body = await request.json();
        const stub = env.USER_INBOX.getByName(profileId);
        return json(await callDo(stub, "/push", body));
      }
      if (request.method === "POST" && url.pathname === "/v1/push/unregister") {
        const body = await request.json();
        const stub = env.USER_INBOX.getByName(profileId);
        const res = await stub.fetch("https://do.castdoo/push/remove", { method: "POST", body: JSON.stringify(body) });
        return json(await res.json());
      }
      if (request.method === "GET" && url.pathname === "/api/voice/signaling") {
        const groupId = url.searchParams.get("roomId") || "";
        if (!groupId) return json({ error: "ROOM_ID_REQUIRED" }, 400);
        const stub = env.GROUP_ROOM.getByName(groupId);
        const target = new URL("https://do.castdoo/call");
        const headers = new Headers(request.headers);
        headers.set("x-profile-id", profileId);
        headers.set("x-display-name", url.searchParams.get("displayName") || profileId);
        return stub.fetch(new Request(target, { headers }));
      }
      if (request.method === "POST" && url.pathname === "/v1/calls") {
        const body = await request.json();
        const recipientId = String(body.recipientId || "");
        if (!recipientId || recipientId === profileId) return json({ error: "INVALID_CALL" }, 400);
        await requireSocialConnections(request, env, profileId, [recipientId]);
        const callId = "call_" + crypto.randomUUID();
        const callerName = String(body.displayName || "CastDoo User").slice(0, 64);
        await callDo(env.GROUP_ROOM.getByName(callId), "/call-init", { callId, callerId: profileId, calleeId: recipientId, callerName });
        await callDo(env.USER_INBOX.getByName(recipientId), "/notify", {
          type: "incoming_call", push: true, callId, roomId: callId,
          callerId: profileId, senderId: profileId, callerName, senderName: callerName,
          title: callerName, body: "is calling you on CastDoo.",
          campaignId: callId, kind: "incoming_call"
        });
        return json({ ok: true, callId, status: "ringing" }, 201);
      }
      const privateCallMatch = url.pathname.match(/^\/v1\/calls\/([^/]+)(?:\/(accept|decline|end))?$/);
      if (privateCallMatch) {
        const callId = decodeURIComponent(privateCallMatch[1]);
        const action = privateCallMatch[2] || "";
        const stub = env.GROUP_ROOM.getByName(callId);
        if (request.method === "GET" && !action) {
          const target = new URL("https://do.castdoo/call-meta?callId=" + encodeURIComponent(callId) + "&profileId=" + encodeURIComponent(profileId));
          const res = await stub.fetch(target);
          const data = await res.json().catch(() => ({}));
          return json(data, res.status);
        }
        if (request.method === "POST" && action) {
          const status = action === "accept" ? "accepted" : action === "decline" ? "declined" : "ended";
          const result = await callDo(stub, "/call-status", { callId, profileId, status });
          if (status === "accepted" && result.status !== "accepted") return json({ error: "CALL_NOT_AVAILABLE" }, 409);
          if (status === "declined" && result.status !== "declined" && !result.left) return json({ error: "CALL_NOT_AVAILABLE" }, 409);
          if (status === "ended" && !result.left) return json({ error: "CALL_NOT_AVAILABLE" }, 409);

          const recipients = status === "accepted"
            ? (result.members || []).filter(id => id !== profileId)
            : status === "ended"
              ? (result.members || []).filter(id => id !== profileId)
              : result.left
                ? (result.members || []).filter(id => id !== profileId)
                : [profileId === result.callerId ? result.calleeId : result.callerId].filter(Boolean);
          const eventType = status === "accepted"
            ? "call_accepted"
            : status === "ended"
              ? (result.status === "ended" ? "call_ended" : "call_member_left")
              : result.left ? "call_member_declined" : "call_declined";
          await Promise.all(recipients.map(otherId => callDo(env.USER_INBOX.getByName(otherId), "/notify", {
            type: eventType, callId, roomId: callId,
            callerId: result.callerId, calleeId: result.calleeId,
            remainingMembers: result.members || []
          })));
          return json(result);
        }
      }
      if (request.method === "POST" && url.pathname === "/v1/messages/action") {
        const body = await request.json();
        const targetId = String(body.targetId || "");
        const messageId = String(body.messageId || "");
        const action = String(body.action || "");
        const value = String(body.value || "").slice(0, 16);
        if (!targetId || !messageId || !["delete_for_everyone", "reaction"].includes(action)) return json({ error: "INVALID_MESSAGE_ACTION" }, 400);
        await requireSocialConnections(request, env, profileId, [targetId]);
        const peerMeta = await callDo(env.USER_INBOX.getByName(targetId), "/message-meta?messageId=" + encodeURIComponent(messageId), undefined, "GET").catch(() => null);
        const selfMeta = await callDo(env.USER_INBOX.getByName(profileId), "/message-meta?messageId=" + encodeURIComponent(messageId), undefined, "GET").catch(() => null);
        const sentByActor = peerMeta?.senderId === profileId && peerMeta?.recipientId === targetId && peerMeta?.roomId === targetId;
        const receivedByActor = selfMeta?.senderId === targetId && selfMeta?.recipientId === profileId && selfMeta?.roomId === profileId;
        if (action === "delete_for_everyone" && !sentByActor) return json({ error: "NOT_ALLOWED" }, 403);
        if (action === "reaction" && !sentByActor && !receivedByActor) return json({ error: "MESSAGE_NOT_FOUND" }, 404);
        await callDo(env.USER_INBOX.getByName(targetId), "/action", { messageId, actorId: profileId, roomId: profileId, action, value });
        return json({ ok: true });
      }
      const groupActionMatch = url.pathname.match(new RegExp("^/v1/groups/([^/]+)/actions$"));
      if (request.method === "POST" && groupActionMatch) {
        const groupId = decodeURIComponent(groupActionMatch[1]);
        const body = await request.json();
        const messageId = String(body.messageId || "");
        const action = String(body.action || "");
        const value = String(body.value || "").slice(0, 16);
        if (!messageId || !["delete_for_everyone", "reaction"].includes(action)) return json({ error: "INVALID_MESSAGE_ACTION" }, 400);
        const stub = env.GROUP_ROOM.getByName(groupId);
        const meta = await callDo(stub, "/meta?profileId=" + encodeURIComponent(profileId), undefined, "GET");
        const members = (meta.members || []).filter(id => id !== profileId);
        if (!members.length) return json({ ok: true, recipients: 0 });
        const selfMeta = await callDo(env.USER_INBOX.getByName(profileId), "/message-meta?messageId=" + encodeURIComponent(messageId), undefined, "GET").catch(() => null);
        const firstPeerMeta = await callDo(env.USER_INBOX.getByName(members[0]), "/message-meta?messageId=" + encodeURIComponent(messageId), undefined, "GET").catch(() => null);
        const sentByActor = firstPeerMeta?.senderId === profileId && firstPeerMeta?.roomId === groupId;
        const receivedByActor = selfMeta?.roomId === groupId && selfMeta?.recipientId === profileId;
        if (action === "delete_for_everyone" && !sentByActor) return json({ error: "NOT_ALLOWED" }, 403);
        if (action === "reaction" && !sentByActor && !receivedByActor) return json({ error: "MESSAGE_NOT_FOUND" }, 404);
        await Promise.all(members.map(targetId => callDo(env.USER_INBOX.getByName(targetId), "/action", {
          messageId, actorId: profileId, roomId: groupId, action, value
        })));
        return json({ ok: true, recipients: members.length });
      }
      if (request.method === "POST" && url.pathname === "/v1/chat/warm") {
        const started = performance.now();
        return json({ ok: true, warmed: true, elapsedMs: Math.round(performance.now() - started) });
      }
      if (request.method === "GET" && url.pathname === "/v1/messages/pending") {
        const result = await callDo(env.USER_INBOX.getByName(profileId), "/pending", undefined, "GET");
        return json({ ...result, profileId });
      }
      if (request.method === "GET" && url.pathname === "/v1/messages/receipts") {
        const result = await callDo(env.USER_INBOX.getByName(profileId), "/receipts", undefined, "GET");
        return json(result);
      }
      if (request.method === "POST" && url.pathname === "/v1/messages/ack") {
        const body = await request.json();
        if (!body.messageId) return json({ error: "MESSAGE_ID_REQUIRED" }, 400);
        const result = await callDo(env.USER_INBOX.getByName(profileId), "/ack?profileId=" + encodeURIComponent(profileId), body);
        return json(result);
      }
      if (request.method === "GET" && url.pathname === "/v1/ws") {
        const stub = env.USER_INBOX.getByName(profileId);
        const target = new URL("https://do.castdoo/connect?profileId=" + encodeURIComponent(profileId));
        const headers = new Headers(request.headers);
        headers.set("Upgrade", "websocket");
        return stub.fetch(new Request(target, { headers }));
      }
      if (request.method === "POST" && url.pathname === "/v1/messages/direct") {
        const body = await request.json();
        const recipientId = String(body.recipientId || "");
        if (!recipientId || recipientId === profileId || !body.messageId || !body.envelope) return json({ error: "INVALID_MESSAGE" }, 400);
        // Friend authorization is the only extra check before direct delivery.
        const authorizationStartedAt = performance.now();
        await requireMessageAccess(request, env, profileId, recipientId);
        const authorizationMs = Math.round(performance.now() - authorizationStartedAt);
        const enqueueStartedAt = performance.now();
        const recipient = env.USER_INBOX.getByName(recipientId);
        const result = await callDo(recipient, "/enqueue", {
          messageId: body.messageId, senderId: profileId, senderName: String(body.senderName || "CastDoo User").slice(0, 64), recipientId, roomId: recipientId,
          kind: "direct_message", expiresAt: body.expiresAt, envelope: body.envelope
        });
        const timing = { identityMs: identityResult.identityMs, identityCacheHit: identityResult.identityCacheHit, authorizationMs, enqueueMs: Math.round(performance.now() - enqueueStartedAt), totalMs: Math.round(performance.now() - requestStartedAt) };
        console.log(JSON.stringify({ event: "direct_message_timing", ...timing }));
        return json({ ok: true, ...result, timing });
      }
      if (request.method === "POST" && (url.pathname === "/v1/groups" || url.pathname === "/v1/groups/create")) {
        const body = await request.json();
        const members = [...new Set((Array.isArray(body.members) ? body.members : []).filter(x => typeof x === "string" && x))];
        if (members.length < 1 || members.length > MAX_GROUP_MEMBERS - 1) return json({ error: "GROUP_SIZE_INVALID" }, 400);
        await requireSocialConnections(request, env, profileId, members);
        const groupId = crypto.randomUUID();
        const stub = env.GROUP_ROOM.getByName(groupId);
        const result = await callDo(stub, "/init", { groupId, name: body.name, ownerId: profileId, members });
        return json({ ok: true, groupId, ...result }, 201);
      }
      const groupMatch = url.pathname.match(/^\/v1\/groups\/([^/]+)(?:\/(.*))?$/);
      if (groupMatch) {
        const groupId = decodeURIComponent(groupMatch[1]);
        const action = groupMatch[2] || "";
        const stub = env.GROUP_ROOM.getByName(groupId);
        if (request.method === "GET" && action === "") {
          const target = new URL("https://do.castdoo/meta?profileId=" + encodeURIComponent(profileId));
          const res = await stub.fetch(target);
          return new Response(res.body, { status: res.status, headers: { "content-type": "application/json" } });
        }
        if (request.method === "POST" && action === "messages") {
          const body = await request.json();
          const result = await callDo(stub, "/message", { ...body, senderId: profileId });
          return json(result);
        }
        if (request.method === "POST" && action === "members") {
          const body = await request.json();
          const requested = [...new Set((Array.isArray(body.members) ? body.members : []).filter(id => typeof id === "string" && id && id !== profileId))];
          await requireSocialConnections(request, env, profileId, requested);
          const before = await callDo(stub, "/meta?profileId=" + encodeURIComponent(profileId), undefined, "GET");
          const existing = new Set(before.members || []);
          const additions = requested.filter(id => !existing.has(id));
          const result = await callDo(stub, "/members/add", { ...body, members: requested, actorId: profileId });
          if (body.callInvite === true && additions.length) {
            const callerName = String(body.displayName || "CastDoo User").slice(0, 64);
            await Promise.all(additions.map(targetId => callDo(env.USER_INBOX.getByName(targetId), "/notify", {
              type: "incoming_call", push: true, callId: groupId, roomId: groupId,
              callerId: profileId, senderId: profileId, callerName, senderName: callerName,
              title: callerName, body: "invited you to join a CastDoo call.",
              campaignId: groupId + ":" + targetId, kind: "incoming_call"
            })));
          }
          return json(result);
        }
        if (request.method === "DELETE" && action.startsWith("members/")) {
          const targetId = decodeURIComponent(action.slice("members/".length));
          const result = await callDo(stub, "/members/remove", { actorId: profileId, profileId: targetId });
          return json(result);
        }
        if (request.method === "GET" && action === "call") {
          const target = new URL("https://do.castdoo/call");
          const headers = new Headers(request.headers);
          headers.set("x-profile-id", profileId);
          return stub.fetch(new Request(target, { headers }));
        }
      }
      return json({ error: "NOT_FOUND" }, 404);
    } catch (error) { return responseError(error); }
  }
};
function corsHeaders() {
  return { "access-control-allow-origin": "*", "access-control-allow-methods": "GET,POST,DELETE,OPTIONS", "access-control-allow-headers": "authorization,content-type" };
}