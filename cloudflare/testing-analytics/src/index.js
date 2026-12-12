const JSON_HEADERS = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };
const ALLOWED_EVENTS = new Set(["app_session", "active_time", "stream_start", "recording_start", "chat_message", "party_join", "party_host", "crash"]);
const iso = () => new Date().toISOString();
const dayInIndia = (date = new Date()) => new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit" }).format(date);
const json = (data, status = 200, extra = {}) => new Response(JSON.stringify(data), { status, headers: { ...JSON_HEADERS, ...extra } });
const sha256 = async value => {
  const bytes = new TextEncoder().encode(value);
  const digest = await crypto.subtle.digest("SHA-256", bytes);
  return [...new Uint8Array(digest)].map(x => x.toString(16).padStart(2, "0")).join("");
};
const safeEqual = (a, b) => {
  if (typeof a !== "string" || typeof b !== "string" || a.length !== b.length) return false;
  let out = 0;
  for (let i = 0; i < a.length; i++) out |= a.charCodeAt(i) ^ b.charCodeAt(i);
  return out === 0;
};
async function readBody(request) {
  const raw = await request.text();
  if (raw.length > 48_000) throw new Error("Request too large");
  return raw ? JSON.parse(raw) : {};
}
async function verifiedUser(request, env) {
  const token = (request.headers.get("authorization") || "").replace(/^Bearer\\s+/i, "");
  const provider = String(request.headers.get("x-castdoo-auth-provider") || "google").toLowerCase();
  if (!token || token.length > 12000) return null;
  if (provider === "supabase") {
    const response = await fetch("https://gpqvxqtqqsqfheecermk.supabase.co/auth/v1/user", {
      headers: {
        apikey: "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr",
        authorization: "Bearer " + token
      }
    });
    if (!response.ok) return null;
    const user = await response.json();
    if (!user?.id) return null;
    const metadata = user.user_metadata || {};
    const email = String(user.email || "").slice(0, 254);
    return {
      id: "supabase:" + String(user.id),
      authProvider: "supabase",
      email,
      username: String(metadata.username || metadata.display_name || email.split("@")[0] || "CastDoo User").slice(0, 80)
    };
  }
  if (provider !== "google" && provider !== "firebase") return null;
  const response = await fetch("https://identitytoolkit.googleapis.com/v1/accounts:lookup?key=" + encodeURIComponent(env.FIREBASE_API_KEY), {
    method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ idToken: token })
  });
  if (!response.ok) return null;
  const data = await response.json();
  const user = data.users?.[0];
  if (!user?.localId) return null;
  return {
    id: user.localId,
    authProvider: "google",
    email: String(user.email || "").slice(0, 254),
    username: String(user.displayName || user.email?.split("@")[0] || "CastDoo User").slice(0, 80)
  };
}
async function adminToken(request, env) {
  const suppliedKey = request.headers.get("x-castdoo-admin-key") || "";
  const configuredPairingCode = typeof env.ADMIN_PAIRING_CODE === "string" ? env.ADMIN_PAIRING_CODE : "";
  if (configuredPairingCode && safeEqual(suppliedKey, configuredPairingCode)) return true;
  const authorization = request.headers.get("authorization") || "";
  const suppliedToken = authorization.startsWith("Bearer ") ? authorization.slice(7) : "";
  if (!suppliedToken || suppliedToken.length > 512) return false;
  const tokenHash = await sha256(suppliedToken);
  const row = await env.DB.prepare("SELECT token_hash FROM testing_admin_tokens WHERE token_hash=? AND revoked_at IS NULL").bind(tokenHash).first();
  if (!row) return false;
  await env.DB.prepare("UPDATE testing_admin_tokens SET last_used_at=? WHERE token_hash=?").bind(iso(), tokenHash).run();
  return true;
}
async function pairAdmin(request, env) {
  if (!env.ADMIN_PAIRING_CODE) return json({ error: "Admin pairing is not configured." }, 503);
  const input = await readBody(request);
  if (!safeEqual(String(input.pairingCode || ""), env.ADMIN_PAIRING_CODE)) return json({ error: "Invalid private testing pairing code." }, 401);
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  const token = [...bytes].map(value => value.toString(16).padStart(2, "0")).join("");
  const tokenHash = await sha256(token);
  await env.DB.prepare("INSERT INTO testing_admin_tokens (token_hash,created_at,last_used_at,revoked_at) VALUES (?,?,?,NULL)")
    .bind(tokenHash, iso(), iso()).run();
  return json({ token, expiresIn: 0 });
}

const testingB64Url = bytes => btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
const testingFromB64Url = value => {
  const normalized = value.replace(/-/g, "+").replace(/_/g, "/");
  const binary = atob(normalized + "=".repeat((4 - normalized.length % 4) % 4));
  return Uint8Array.from(binary, char => char.charCodeAt(0));
};
async function createTestingSession(env) {
  const payload = testingB64Url(new TextEncoder().encode(JSON.stringify({ scope: "testing-read", exp: Math.floor(Date.now() / 1000) + 28800 })));
  const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(env.TESTING_ANALYTICS_SESSION_SECRET), { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const signature = await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(payload));
  return payload + "." + testingB64Url(new Uint8Array(signature));
}
async function validTestingSession(request, env) {
  try {
    const supplied = request.headers.get("authorization") || "";
    const token = supplied.startsWith("Bearer ") ? supplied.slice(7) : "";
    const parts = token.split(".");
    if (parts.length !== 2 || !env.TESTING_ANALYTICS_SESSION_SECRET) return false;
    const key = await crypto.subtle.importKey("raw", new TextEncoder().encode(env.TESTING_ANALYTICS_SESSION_SECRET), { name: "HMAC", hash: "SHA-256" }, false, ["verify"]);
    const verified = await crypto.subtle.verify("HMAC", key, testingFromB64Url(parts[1]), new TextEncoder().encode(parts[0]));
    if (!verified) return false;
    const payload = JSON.parse(new TextDecoder().decode(testingFromB64Url(parts[0])));
    return payload.scope === "testing-read" && Number(payload.exp) > Math.floor(Date.now() / 1000);
  } catch { return false; }
}
async function testingLogin(request, env) {
  if (!env.TESTING_ANALYTICS_PASSWORD || !env.TESTING_ANALYTICS_SESSION_SECRET) return json({ error: "Testing login is not configured." }, 503);
  const input = await readBody(request);
  const supplied = String(input.password || "");
  if (!safeEqual(supplied, env.TESTING_ANALYTICS_PASSWORD)) return json({ error: "Incorrect testing password." }, 401);
  return json({ token: await createTestingSession(env), expiresIn: 28800 });
}

async function cleanupOldData(env) {
  const cutoff = new Date(Date.now() - 20 * 86400000);
  const cutoffIso = cutoff.toISOString();
  const cutoffDay = dayInIndia(cutoff);
  await env.DB.batch([
    env.DB.prepare("DELETE FROM testing_events WHERE occurred_at < ?").bind(cutoffIso),
    env.DB.prepare("DELETE FROM testing_daily WHERE event_day < ?").bind(cutoffDay),
    env.DB.prepare("DELETE FROM testing_users WHERE last_seen_at < ?").bind(cutoffIso)
  ]);
}
async function ingest(request, env) {
  const user = await verifiedUser(request, env);
  if (!user) return json({ error: "A valid CastDoo sign-in is required." }, 401);
  const input = await readBody(request);
  const events = Array.isArray(input.events) ? input.events.slice(0, 30) : [];
  if (!events.length) return json({ error: "At least one event is required." }, 400);
  const now = new Date();
  const day = dayInIndia(now);
  const displayName = String(input.username || user.username).trim().slice(0, 80) || user.username;
  const statements = [];
  statements.push(env.DB.prepare(
    "INSERT INTO testing_users (user_id, auth_provider, email, username, first_seen_at, last_seen_at, consented_at, app_version, device_model, platform) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, 'android') ON CONFLICT(user_id) DO UPDATE SET email=excluded.email, username=excluded.username, last_seen_at=excluded.last_seen_at, consented_at=COALESCE(testing_users.consented_at, excluded.consented_at), app_version=excluded.app_version, device_model=excluded.device_model"
  ).bind(user.id, user.authProvider || "google", user.email, displayName, day + "T00:00:00+05:30", iso(), iso(), String(input.appVersion || "").slice(0, 40), String(input.deviceModel || "").slice(0, 100)));
  const remainingByDay = new Map();
  for (const item of events) {
    const type = String(item.type || "");
    if (!ALLOWED_EVENTS.has(type)) continue;
    const occurred = item.occurredAt && Number.isFinite(Date.parse(item.occurredAt)) ? new Date(item.occurredAt) : now;
    const eventDay = dayInIndia(occurred);
    let duration = Math.max(0, Math.min(3600, Math.floor(Number(item.durationSeconds) || 0)));
    if (type === "active_time") {
      if (!remainingByDay.has(eventDay)) {
        const prior = await env.DB.prepare("SELECT active_seconds FROM testing_daily WHERE user_id=? AND event_day=?").bind(user.id, eventDay).first();
        remainingByDay.set(eventDay, Math.max(0, 900 - Number(prior?.active_seconds || 0)));
      }
      const remaining = remainingByDay.get(eventDay);
      duration = Math.min(duration, remaining);
      remainingByDay.set(eventDay, remaining - duration);
    }
    const eventId = crypto.randomUUID();
    const metadata = item.metadata && typeof item.metadata === "object" && !Array.isArray(item.metadata) ? JSON.stringify(item.metadata).slice(0, 2000) : "{}";
    statements.push(env.DB.prepare("INSERT INTO testing_events (event_id,user_id,event_type,event_day,occurred_at,duration_seconds,metadata_json) VALUES (?,?,?,?,?,?,?)")
      .bind(eventId, user.id, type, eventDay, occurred.toISOString(), duration, metadata));
    statements.push(env.DB.prepare(
      "INSERT INTO testing_daily (user_id,event_day,active_seconds,sessions,stream_starts,recording_starts,chat_messages,party_joins,party_hosts,crash_sessions,last_active_at) VALUES (?,?,?,?,?,?,?,?,?,?,?) ON CONFLICT(user_id,event_day) DO UPDATE SET active_seconds=MIN(900, active_seconds+excluded.active_seconds), sessions=sessions+excluded.sessions, stream_starts=stream_starts+excluded.stream_starts, recording_starts=recording_starts+excluded.recording_starts, chat_messages=chat_messages+excluded.chat_messages, party_joins=party_joins+excluded.party_joins, party_hosts=party_hosts+excluded.party_hosts, crash_sessions=crash_sessions+excluded.crash_sessions, last_active_at=excluded.last_active_at"
    ).bind(user.id, eventDay, type === "active_time" ? duration : 0, type === "app_session" ? 1 : 0, type === "stream_start" ? 1 : 0, type === "recording_start" ? 1 : 0, type === "chat_message" ? 1 : 0, type === "party_join" ? 1 : 0, type === "party_host" ? 1 : 0, type === "crash" ? 1 : 0, occurred.toISOString()));
  }
  if (statements.length === 1) return json({ error: "No supported events supplied." }, 400);
  await env.DB.batch(statements);
  return json({ accepted: events.length, day, userId: user.id, retentionDays: 20 }, 202);
}
async function adminOverview(env, days) {
  const safeDays = Math.max(1, Math.min(30, Number(days) || 20));
  const since = dayInIndia(new Date(Date.now() - safeDays * 86400000));
  const [users, totals, daily, today, firstSeen] = await Promise.all([
    env.DB.prepare("SELECT COUNT(*) AS total, SUM(CASE WHEN last_seen_at >= ? THEN 1 ELSE 0 END) AS recently_active FROM testing_users").bind(new Date(Date.now() - safeDays * 86400000).toISOString()).first(),
    env.DB.prepare("SELECT COUNT(DISTINCT CASE WHEN active_seconds >= 300 THEN user_id END) AS testers, SUM(active_seconds) AS active_seconds, SUM(sessions) AS sessions, SUM(stream_starts) AS stream_starts, SUM(recording_starts) AS recording_starts FROM testing_daily WHERE event_day >= ?").bind(since).first(),
    env.DB.prepare("SELECT event_day, COUNT(DISTINCT CASE WHEN active_seconds >= 300 THEN user_id END) AS active_users, SUM(active_seconds) AS active_seconds, SUM(sessions) AS sessions, SUM(stream_starts) AS stream_starts, SUM(recording_starts) AS recording_starts FROM testing_daily WHERE event_day >= ? GROUP BY event_day ORDER BY event_day DESC").bind(since).all(),
    env.DB.prepare("SELECT COUNT(DISTINCT user_id) AS active_users FROM testing_daily WHERE event_day = ? AND active_seconds >= 300").bind(dayInIndia()).first(),
    env.DB.prepare("SELECT MIN(first_seen_at) AS first_seen_at FROM testing_users").first()
  ]);
  const firstDate = firstSeen?.first_seen_at ? new Date(firstSeen.first_seen_at) : null;
  const currentDay = firstDate ? Math.min(20, Math.max(1, Math.floor((Date.now() - firstDate.getTime()) / 86400000) + 1)) : 0;
  return { rangeDays: safeDays, totalUsers: users?.total || 0, testerCount: users?.total || 0, targetTesters: null, currentDay, totalDays: 20, status: currentDay >= 20 ? "REVIEW" : "LIVE", activeToday: today?.active_users || 0, totalActiveSeconds: totals?.active_seconds || 0, recentlyActive: users?.recently_active || 0, testersWithActivity: totals?.testers || 0, activeSeconds: totals?.active_seconds || 0, sessions: totals?.sessions || 0, streamStarts: totals?.stream_starts || 0, recordingStarts: totals?.recording_starts || 0, daily: daily.results || [] };
}
async function handleAdmin(request, env, url) {
  if (request.method === "GET") {
    if (!(await validTestingSession(request, env)) && !(await adminToken(request, env))) return json({ error: "Testing password required." }, 401);
  } else if (!(await adminToken(request, env))) return json({ error: "Admin pairing required." }, 401);
  if (request.method === "GET" && url.pathname === "/admin/overview") {
    return json(await adminOverview(env, url.searchParams.get("days") || "20"));
  }
  if (request.method === "GET" && url.pathname === "/admin/users") {
    const days = Math.max(1, Math.min(30, Number(url.searchParams.get("days")) || 20));
    const since = dayInIndia(new Date(Date.now() - days * 86400000));
    const [rows, dailyRows] = await Promise.all([
      env.DB.prepare("SELECT u.user_id AS userId,u.username,u.email,u.first_seen_at AS firstSeenAt,u.last_seen_at AS lastSeenAt,u.app_version AS appVersion,u.device_model AS deviceModel,COALESCE(SUM(d.active_seconds),0) AS activeSeconds,COALESCE(SUM(d.sessions),0) AS sessions,COALESCE(SUM(d.stream_starts),0) AS streamStarts,COALESCE(SUM(d.recording_starts),0) AS recordingStarts,COALESCE(SUM(d.chat_messages),0) AS chatMessages,COALESCE(SUM(d.party_joins),0) AS partyJoins,COALESCE(SUM(d.party_hosts),0) AS partyHosts,COALESCE(SUM(d.crash_sessions),0) AS crashes FROM testing_users u LEFT JOIN testing_daily d ON d.user_id=u.user_id AND d.event_day>=? GROUP BY u.user_id ORDER BY u.last_seen_at DESC ").bind(since).all(),
      env.DB.prepare("SELECT user_id AS userId,event_day AS day,active_seconds AS activeSeconds,sessions,stream_starts AS streamStarts,recording_starts AS recordingStarts,chat_messages AS chatMessages,party_joins AS partyJoins,party_hosts AS partyHosts,crash_sessions AS crashes,last_active_at AS lastActiveAt FROM testing_daily WHERE event_day>=? ORDER BY event_day ASC").bind(since).all()
    ]);
    const dailyByUser = new Map();
    for (const row of (dailyRows.results || [])) { if (!dailyByUser.has(row.userId)) dailyByUser.set(row.userId, []); dailyByUser.get(row.userId).push(row); }
    const users = (rows.results || []).map(row => {
      const daily = dailyByUser.get(row.userId) || [];
      const first = new Date(row.firstSeenAt);
      const byDay = new Map(daily.map(item => [item.day, item]));
      const days = Array.from({ length: 20 }, (_, index) => {
        const date = new Date(first.getTime() + index * 86400000);
        const dayKey = dayInIndia(date);
        const activeSeconds = Number(byDay.get(dayKey)?.activeSeconds || 0);
        const today = dayInIndia();
        const state = activeSeconds >= 300 ? "PASS" : dayKey > today || (dayKey === today && activeSeconds === 0) ? "NOT_STARTED" : dayKey === today ? "WORKING" : "FAIL";
        return { day: index + 1, date: dayKey, activeSeconds: Math.min(900, activeSeconds), passed: activeSeconds >= 300, state };
      });
      return { ...row, daily, days };
    });
    return json({ users, rangeDays: days, privacy: "private-admin" });
  }
  if (request.method === "GET" && url.pathname.startsWith("/admin/users/")) {
    const id = decodeURIComponent(url.pathname.slice("/admin/users/".length));
    const [user, days, events] = await Promise.all([
      env.DB.prepare("SELECT user_id AS userId,username,email,first_seen_at AS firstSeenAt,last_seen_at AS lastSeenAt,app_version AS appVersion,device_model AS deviceModel FROM testing_users WHERE user_id=?").bind(id).first(),
      env.DB.prepare("SELECT event_day AS day,active_seconds AS activeSeconds,sessions,stream_starts AS streamStarts,recording_starts AS recordingStarts,chat_messages AS chatMessages,party_joins AS partyJoins,party_hosts AS partyHosts,crash_sessions AS crashes,last_active_at AS lastActiveAt FROM testing_daily WHERE user_id=? ORDER BY event_day DESC LIMIT 30").bind(id).all(),
      env.DB.prepare("SELECT event_type AS type,event_day AS day,occurred_at AS occurredAt,duration_seconds AS durationSeconds,metadata_json AS metadata FROM testing_events WHERE user_id=? ORDER BY occurred_at DESC LIMIT 200").bind(id).all()
    ]);
    if (!user) return json({ error: "Tester not found." }, 404);
    return json({ user, daily: days.results || [], events: events.results || [] });
  }
  if (request.method === "POST" && url.pathname === "/admin/revoke") {
    if (!(await adminToken(request, env))) return json({ error: "Not found." }, 404);
    const input = await readBody(request);
    const hash = String(input.tokenHash || "");
    if (!/^[a-f0-9]{64}$/.test(hash)) return json({ error: "Invalid token hash." }, 400);
    await env.DB.prepare("UPDATE testing_admin_tokens SET revoked_at=? WHERE token_hash=?").bind(iso(), hash).run();
    return json({ revoked: true });
  }
  return json({ error: "Not found." }, 404);
}
async function ensureAnalyticsIndexes(env) {
  await env.DB.batch([
    env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_testing_events_occurred_at ON testing_events(occurred_at)"),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_testing_events_user_occurred ON testing_events(user_id, occurred_at DESC)"),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_testing_users_last_seen ON testing_users(last_seen_at)"),
    env.DB.prepare("CREATE INDEX IF NOT EXISTS idx_testing_users_first_seen ON testing_users(first_seen_at)")
  ]);
}

export default {
  async scheduled(_event, env, ctx) {
    ctx.waitUntil((async () => {
      await ensureAnalyticsIndexes(env);
      await cleanupOldData(env);
    })());
  },
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: { ...JSON_HEADERS, "access-control-allow-origin": "*", "access-control-allow-headers": "authorization,content-type,x-castdoo-admin-key,x-castdoo-auth-provider", "access-control-allow-methods": "GET,POST,OPTIONS" } });
    try {
      if (url.pathname === "/health") return json({ ok: true, service: "castdoo-testing-analytics", storage: "cloudflare-d1" });
      if (url.pathname === "/testing/login" && request.method === "POST") return await testingLogin(request, env);
      if (url.pathname === "/admin/pair" && request.method === "POST") return await pairAdmin(request, env);
      if (url.pathname === "/v1/events" && request.method === "POST") return await ingest(request, env);
      if (url.pathname.startsWith("/admin/")) return await handleAdmin(request, env, url);
      return json({ error: "Not found." }, 404);
    } catch (error) {
      const detail = String(error?.message || error);
      const quotaExhausted = /exceeded D1's free tier daily row read limit/i.test(detail);
      console.error("CastDoo testing analytics request failed", {
        path: url.pathname,
        method: request.method,
        error: String(error?.stack || detail).slice(0, 1200)
      });
      if (quotaExhausted) {
        return json({
          error: "Testing analytics is temporarily paused because the Cloudflare D1 daily read limit was reached. It will resume after the daily quota reset.",
          code: "D1_READ_LIMIT",
          detail: detail.slice(0, 180)
        }, 503);
      }
      return json({ error: "Analytics service error.", detail: detail.slice(0, 180) }, 500);
    }
  }
};
