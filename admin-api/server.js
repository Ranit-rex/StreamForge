import http from "node:http";
import { MongoClient, ObjectId } from "mongodb";
import crypto from "node:crypto";
import webpush from "web-push";
import { initializeApp, cert, getApps } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getMessaging } from "firebase-admin/messaging";
import { getFirestore } from "firebase-admin/firestore";
import { createPartyS4Transport } from "./party-s4.js";

const PORT = Number(process.env.PORT || 3000);
const URI = (process.env.MONGODB_URI || "").trim();
const DB_NAME = process.env.MONGODB_DATABASE || "streamforge";
const ROLE_DEFAULTS = {
  owner: ["*"],
  admin: ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","users.view","users.manage","reports.view","reports.manage","devices.view","devices.manage","growth.view","growth.manage","versions.view","versions.manage","settings.view","settings.manage","ai_ops.view","ai_ops.manage","testing.view","testing.manage","audit.view","roles.view"],
  operator: ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","devices.view","testing.view","audit.view"],
  analyst: ["dashboard.view","analytics.view","infra.view","actions.view","devices.view","testing.view","audit.view"],
  support: ["dashboard.view","users.view","users.manage","reports.view","reports.manage","devices.view","audit.view"],
  viewer: ["dashboard.view","analytics.view","infra.view","actions.view","operations.view","users.view","reports.view","devices.view","growth.view","versions.view","settings.view","ai_ops.view","testing.view","audit.view","roles.view"]
};
const ALL_ADMIN_PERMISSIONS = ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","users.view","users.manage","reports.view","reports.manage","devices.view","devices.manage","growth.view","growth.manage","versions.view","versions.manage","settings.view","settings.manage","ai_ops.view","ai_ops.manage","testing.view","testing.manage","audit.view","roles.view","roles.manage"];
function requiredAdminPermission(req, pathname) {
  const method=req.method, view=method==="GET";
  if(pathname.startsWith("/api/admin/infrastructure")) return view?"infra.view":"infra.manage";
  if(pathname.startsWith("/api/admin/actions")) return "actions.view";
  if(pathname.startsWith("/api/admin/operations")) return view?"operations.view":"operations.manage";
  if(pathname.startsWith("/api/admin/roles")||pathname.startsWith("/api/admin/admin-devices")) return view?"roles.view":"roles.manage";
  if(pathname.startsWith("/api/admin/users")) return view?"users.view":"users.manage";
  if(pathname.startsWith("/api/admin/reports")) return view?"reports.view":"reports.manage";
  if(pathname.startsWith("/api/admin/devices")) return view?"devices.view":"devices.manage";
  if(pathname.startsWith("/api/admin/announcements")||pathname.startsWith("/api/admin/campaigns")||pathname.startsWith("/api/push")) return view?"growth.view":"growth.manage";
  if(pathname.startsWith("/api/admin/versions")||pathname.startsWith("/api/admin/releases")) return view?"versions.view":"versions.manage";
  if(pathname.startsWith("/api/admin/settings")) return view?"settings.view":"settings.manage";
  if(pathname.startsWith("/api/admin/ai-ops")||pathname.startsWith("/api/admin/ai")) return view?"ai_ops.view":"ai_ops.manage";
  if(pathname.startsWith("/api/admin/testing")) return view?"testing.view":"testing.manage";
  if(pathname.startsWith("/api/analytics/")) return "analytics.view";
  if(pathname==="/api/admin/audit") return "audit.view";
  return view?"dashboard.view":"admin.manage";
}
function hasAdminPermission(req, permission) {
  const permissions=req.adminPermissions||[];
  if(permissions.includes("*")||permissions.includes(permission))return true;
  const [scope,action]=String(permission).split(".");
  return action==="view"&&permissions.includes(scope+".manage");
}
function istDayStart(date=new Date()) {
  const day=new Intl.DateTimeFormat("en-CA",{timeZone:"Asia/Kolkata",year:"numeric",month:"2-digit",day:"2-digit"}).format(date);
  return new Date(day+"T00:00:00+05:30");
}

function readServiceAccount() {
  const raw = (process.env.FIREBASE_SERVICE_ACCOUNT_CASTDOO || process.env.FIREBASE_SERVICE_ACCOUNT_CASTDOO_JSON || process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed.project_id && parsed.project_id !== "castdoo") {
      console.error("firebase_admin_project_mismatch");
      return null;
    }
    return parsed;
  } catch (error) {
    console.error("firebase_admin_credentials_invalid_json");
    return null;
  }
}
const SERVICE_ACCOUNT = readServiceAccount();
if (SERVICE_ACCOUNT && !getApps().length) initializeApp({ credential: cert(SERVICE_ACCOUNT), projectId: "castdoo" });
const PAIRING_CODE = (process.env.CASTDOO_ADMIN_PAIRING_CODE || "").trim();
const ADMIN_API_KEY = (process.env.ADMIN_API_KEY || "").trim();
const ADMIN_CONTROL_TOKEN = (process.env.CASTDOO_ADMIN_CONTROL_TOKEN || "").trim();
const OWNER_ADMIN_EMAIL = "mranit66@gmail.com";
// Firebase S4 is a Party-only Firebase project. It is deliberately isolated
// from the primary CastDoo login/FCM Firebase Admin app.
const PARTY_S4_PROJECT_ID = "castdoo-riderog-s4";
const PARTY_S4_DATABASE_URL = "https://castdoo-riderog-s4-default-rtdb.asia-southeast1.firebasedatabase.app/";
const PARTY_S4_SERVICE_ACCOUNT = (() => {
  const raw = (process.env.FIREBASE_SERVICE_ACCOUNT_CASTDOO_S4 || "").trim();
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed.project_id !== PARTY_S4_PROJECT_ID) {
      console.error("party_s4_firebase_project_mismatch");
      return null;
    }
    return parsed;
  } catch (error) {
    console.error("party_s4_firebase_credentials_invalid_json", error.message);
    return null;
  }
})();
let partyS4AdminApp = null;
function getPartyS4AdminApp() {
  if (!PARTY_S4_SERVICE_ACCOUNT) return null;
  if (partyS4AdminApp) return partyS4AdminApp;
  partyS4AdminApp = getApps().find(app => app.name === "castdoo-party-s4")
    || initializeApp({
      credential: cert(PARTY_S4_SERVICE_ACCOUNT),
      projectId: PARTY_S4_PROJECT_ID,
      databaseURL: PARTY_S4_DATABASE_URL
    }, "castdoo-party-s4");
  return partyS4AdminApp;
}
const PAIRING_CODE = (process.env.CASTDOO_ADMIN_PAIRING_CODE || "").trim();
const ADMIN_API_KEY = (process.env.ADMIN_API_KEY || "").trim();
const ADMIN_CONTROL_TOKEN = (process.env.CASTDOO_ADMIN_CONTROL_TOKEN || "").trim();
const VAPID_PUBLIC_KEY = (process.env.WEB_PUSH_PUBLIC_KEY || "").trim();
const VAPID_PRIVATE_KEY = (process.env.WEB_PUSH_PRIVATE_KEY || "").trim();
const VAPID_SUBJECT = (process.env.WEB_PUSH_SUBJECT || "mailto:support@castdoo.app").trim();
const unifiedPushConfigured = () => Boolean(VAPID_PUBLIC_KEY && VAPID_PRIVATE_KEY);
const fcmConfigured = () => Boolean(SERVICE_ACCOUNT);
const pushConfigured = () => unifiedPushConfigured() || fcmConfigured();
if (unifiedPushConfigured()) webpush.setVapidDetails(VAPID_SUBJECT, VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY);
const partyS4Transport = PARTY_S4_SERVICE_ACCOUNT ? createPartyS4Transport(getPartyS4AdminApp(), ADMIN_CONTROL_TOKEN) : null;
const VAPID_PUBLIC_KEY = (process.env.WEB_PUSH_PUBLIC_KEY || "").trim();
const VAPID_PRIVATE_KEY = (process.env.WEB_PUSH_PRIVATE_KEY || "").trim();
const VAPID_SUBJECT = (process.env.WEB_PUSH_SUBJECT || "mailto:support@castdoo.app").trim();
const SUPABASE_URL = (process.env.SUPABASE_URL || "https://gpqvxqtqqsqfheecermk.supabase.co").replace(/\/+$/, "");
const SUPABASE_SERVICE_KEY = (process.env.SUPABASE_SERVICE_ROLE_KEY || process.env.SUPABASE_SECRET_KEY || process.env.SUPABASE_SERVICE_KEY || "").trim();
const SUPABASE_PUBLIC_KEY = (process.env.SUPABASE_ANON_KEY || process.env.SUPABASE_PUBLISHABLE_KEY || SUPABASE_SERVICE_KEY).trim();
const RENDER_API_KEY = (process.env.RENDER_API_KEY || "").trim();
const CLOUDFLARE_API_TOKEN_1 = (process.env.CLOUDFLARE_API_TOKEN_1 || "").trim();
const CLOUDFLARE_API_TOKEN_2 = (process.env.CLOUDFLARE_API_TOKEN_2 || "").trim();
const CLOUDFLARE_API_TOKEN_3 = (process.env.CLOUDFLARE_API_TOKEN_3 || "").trim();
const CLOUDFLARE_ACCOUNT_IDS = {
  "cloudflare-account-1": "fe793a2f83a4e897558b6d5b025d646b",
  "cloudflare-account-2": "d12c9617e118ee79bda2c9d3dc6936df",
  "cloudflare-account-3": "abccb1ad04b3f18db45739c44a693d61"
};
const cloudflareTokenFor = slot => ({"cloudflare-account-1":CLOUDFLARE_API_TOKEN_1,"cloudflare-account-2":CLOUDFLARE_API_TOKEN_2,"cloudflare-account-3":CLOUDFLARE_API_TOKEN_3})[slot] || "";
let infraMetricCollectionAt = 0;
let infraMetricCollectionPromise = null;
let cloudflareDailyUsageCache = { dayStart: "", expiresAt: 0, values: new Map() };
let cloudflareDailyUsagePromise = null;
let publicPartyControlCache = null;
let publicPartyControlCacheAt = 0;
const pushConfigured = () => Boolean(VAPID_PUBLIC_KEY && VAPID_PRIVATE_KEY);
if (pushConfigured()) webpush.setVapidDetails(VAPID_SUBJECT, VAPID_PUBLIC_KEY, VAPID_PRIVATE_KEY);
let client;
let db;
let connecting;

async function database() {
  if (!URI) throw Object.assign(new Error("MongoDB connection is not configured on the admin service."), { status: 503 });
  if (db) return db;
  if (!connecting) connecting = (async () => {
    const c = new MongoClient(URI, { serverSelectionTimeoutMS: 8000, maxPoolSize: 5 });
    await c.connect();
    client = c;
    db = c.db(DB_NAME);
    await Promise.all([
      db.collection("admin_announcements").createIndex({ createdAt: -1 }),
      db.collection("admin_events").createIndex({ createdAt: -1 }),
      db.collection("admin_audit_logs").createIndex({ createdAt: -1 }),
      db.collection("push_devices").createIndex({ uid: 1, endpoint: 1 }, { unique: true, partialFilterExpression: { endpoint: { $type: "string" } } }),
      db.collection("admin_devices").createIndex({ tokenHash: 1 }, { unique: true }),
      db.collection("notifications").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("notification_campaigns").createIndex({ createdAt: -1 }),
      db.collection("app_users").createIndex({ lastSeenAt: -1 }),
      db.collection("app_users").createIndex({ firstSeenAt: -1 }),
      db.collection("app_users").createIndex({ authProvider: 1, platform: 1, firstSeenAt: -1 }),
      db.collection("app_telemetry_events").createIndex({ sessionId: 1, type: 1, occurredAt: -1 }),
      db.collection("app_telemetry_events").createIndex({ eventId: 1 }, { unique: true }),
      db.collection("app_telemetry_events").createIndex({ createdAt: 1 }, { expireAfterSeconds: 7776000 }),
      db.collection("app_telemetry_events").createIndex({ uid: 1, occurredAt: -1 }),
      db.collection("app_telemetry_events").createIndex({ type: 1, occurredAt: -1 }),
      db.collection("castdoo_profiles").createIndex({ uid: 1 }, { unique: true }),
      db.collection("castdoo_profiles").createIndex({ email: 1 }, { unique: true }),
      db.collection("castdoo_friend_requests").createIndex({ requestId: 1 }, { unique: true }),
      db.collection("castdoo_friend_requests").createIndex({ recipientEmail: 1, status: 1, createdAt: -1 }),
      db.collection("castdoo_friend_requests").createIndex({ senderUid: 1, status: 1, createdAt: -1 }),
      db.collection("user_blocks").createIndex({ actorUid: 1, targetRef: 1 }, { unique: true }),
      db.collection("user_blocks").createIndex({ actorUid: 1, createdAt: -1 }),
      db.collection("support_reports").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("user_blocks").createIndex({ actorId: 1, targetProfileId: 1 }, { unique: true }),
      db.collection("user_blocks").createIndex({ actorId: 1, createdAt: -1 }),
      db.collection("admin_pairing_attempts").createIndex({ expireAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("admin_pairing_attempts").createIndex({ ipHash: 1 }, { unique: true })
    ]);
    return db;
  })().catch(error => { connecting = null; throw error; });
  return connecting;
}
function send(res, status, data) {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "access-control-allow-origin": "*", "access-control-allow-headers": "content-type,authorization,x-admin-key,x-castdoo-auth-provider", "access-control-allow-methods": "GET,POST,PATCH,DELETE,OPTIONS" });
  res.end(JSON.stringify(data));
}
async function body(req) {
  let raw = "";
  for await (const chunk of req) { raw += chunk; if (raw.length > 20000) throw Object.assign(new Error("Request too large"), { status: 413 }); }
  return raw ? JSON.parse(raw) : {};
}
async function supabaseRest(path, options = {}) {
  if (!SUPABASE_SERVICE_KEY) throw Object.assign(new Error("Supabase service key is not configured."), { status: 503 });
  const response = await fetch(`${SUPABASE_URL}/rest/v1/${path}`, {
    ...options,
    headers: {
      apikey: SUPABASE_SERVICE_KEY,
      ...(SUPABASE_SERVICE_KEY.startsWith("sb_secret_") ? {} : { authorization: `Bearer ${SUPABASE_SERVICE_KEY}` }),
      "content-type": "application/json",
      ...(options.headers || {})
    },
    signal: AbortSignal.timeout(12000)
  });
  const raw = await response.text();
  const data = raw ? JSON.parse(raw) : null;
  if (!response.ok) throw Object.assign(new Error(`Supabase request failed (${response.status})`), { status: 502 });
  return data;
}
function metricSeriesMap(series) {
  const result = new Map();
  for (const item of Array.isArray(series) ? series : []) {
    const labels = Array.isArray(item.labels) ? item.labels : [];
    const resourceId = labels.find(label => ["service", "resource"].includes(label.field))?.value;
    const values = Array.isArray(item.values) ? item.values : [];
    const latest = values.filter(point => Number.isFinite(Number(point.value))).sort((a,b) => Date.parse(a.timestamp)-Date.parse(b.timestamp)).at(-1);
    if (resourceId && latest) result.set(String(resourceId), { value:Number(latest.value), unit:String(latest.unit || item.unit || ""), timestamp:latest.timestamp });
  }
  return result;
}

function metricBytes(metric) {
  if (!metric || !Number.isFinite(Number(metric.value))) return null;
  const unit = String(metric.unit || "").toLowerCase();
  const value = Number(metric.value);
  if (unit.includes("gb")) return Math.round(value * 1e9);
  if (unit.includes("mb")) return Math.round(value * 1e6);
  if (unit.includes("kb")) return Math.round(value * 1e3);
  if (unit.includes("byte") || unit === "b") return Math.round(value);
  return null;
}

function render5xxByService(series) {
  const result = new Map();
  for (const item of Array.isArray(series) ? series : []) {
    const labels = Array.isArray(item.labels) ? item.labels : [];
    const resourceId = labels.find(label => ["service", "resource"].includes(label.field))?.value;
    const status = Number(labels.find(label => label.field === "statusCode")?.value || 0);
    if (!resourceId || status < 500) continue;
    const values = Array.isArray(item.values) ? item.values : [];
    const latest = values.filter(point => Number.isFinite(Number(point.value))).sort((a,b) => Date.parse(a.timestamp)-Date.parse(b.timestamp)).at(-1);
    if (latest) result.set(String(resourceId),(result.get(String(resourceId))||0)+Math.max(0,Number(latest.value)||0));
  }
  return result;
}

async function renderMetricSeries(metric, resourceIds, start, end, extra = {}) {
  if (!RENDER_API_KEY || !resourceIds.length) return [];
  const params = new URLSearchParams({
    resource: resourceIds.join(","),
    startTime: start,
    endTime: end,
    resolutionSeconds: "60",
    ...extra
  });
  const response = await fetch("https://api.render.com/v1/metrics/" + metric + "?" + params.toString(), {
    headers: { authorization: "Bearer " + RENDER_API_KEY, accept: "application/json" },
    signal: AbortSignal.timeout(12000)
  });
  const data = await response.json().catch(() => []);
  if (!response.ok) throw new Error("Render metrics API returned " + response.status);
  return Array.isArray(data) ? data : data?.items || [];
}

async function cloudflareWorkerMetrics(accountSlot, scriptName, start, end, limit = 100) {
  const token = cloudflareTokenFor(accountSlot);
  const accountId = CLOUDFLARE_ACCOUNT_IDS[accountSlot];
  if (!token || !accountId || !scriptName) return null;
  const query = `query {
    viewer {
      accounts(filter: { accountTag: "${accountId}" }) {
        workersInvocationsAdaptive(limit: ${Math.max(1,Math.min(10000,Number(limit)||100))}, filter: {
          scriptName: "${String(scriptName).replace(/"/g, "")}",
          datetime_geq: "${start}",
          datetime_leq: "${end}"
        }) {
          sum { requests errors responseBodySize }
          quantiles { cpuTimeP50 cpuTimeP99 memoryUsageBytesP50 memoryUsageBytesP99 }
          dimensions { datetime }
        }
      }
    }
  }`;
  const response = await fetch("https://api.cloudflare.com/client/v4/graphql", {
    method: "POST",
    headers: { authorization: "Bearer " + token, "content-type": "application/json", accept: "application/json" },
    body: JSON.stringify({ query }),
    signal: AbortSignal.timeout(12000)
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok || data.errors?.length) throw new Error("Cloudflare analytics query failed");
  return data.data?.viewer?.accounts?.[0]?.workersInvocationsAdaptive || [];
}

async function cloudflareWorkerDailyUsage(accountSlot, scriptName, start, end) {
  const token=cloudflareTokenFor(accountSlot);
  const accountId=CLOUDFLARE_ACCOUNT_IDS[accountSlot];
  if(!token||!accountId||!scriptName)return null;
  const query=`query {
    viewer {
      accounts(filter: { accountTag: "${accountId}" }) {
        workersInvocationsAdaptive(limit: 1, filter: {
          scriptName: "${String(scriptName).replace(/"/g,"")}",
          datetime_geq: "${start}",
          datetime_leq: "${end}"
        }) { sum { requests errors } }
      }
    }
  }`;
  const response=await fetch("https://api.cloudflare.com/client/v4/graphql",{
    method:"POST",
    headers:{authorization:"Bearer "+token,"content-type":"application/json",accept:"application/json"},
    body:JSON.stringify({query}),
    signal:AbortSignal.timeout(12000)
  });
  const data=await response.json().catch(()=>({}));
  if(!response.ok||data.errors?.length)throw new Error("Cloudflare daily analytics query failed");
  const rows=data.data?.viewer?.accounts?.[0]?.workersInvocationsAdaptive||[];
  return rows.reduce((total,row)=>({
    requests:total.requests+Math.max(0,Number(row.sum?.requests)||0),
    errors:total.errors+Math.max(0,Number(row.sum?.errors)||0)
  }),{requests:0,errors:0});
}

async function collectCloudflareDailyUsage(servers, dayStartUtc, end) {
  if (cloudflareDailyUsageCache.dayStart===dayStartUtc && Date.now()<cloudflareDailyUsageCache.expiresAt) return cloudflareDailyUsageCache.values;
  if (cloudflareDailyUsagePromise) return cloudflareDailyUsagePromise;
  cloudflareDailyUsagePromise = (async()=>{
    const entries = await Promise.all((servers||[]).filter(server=>server.provider==="cloudflare"&&server.metadata?.worker).map(async server=>{
      try {
        const value = await cloudflareWorkerDailyUsage(String(server.account_slot||""),String(server.metadata.worker),dayStartUtc,end);
        return value ? [server.id,value] : null;
      } catch { return null; }
    }));
    const values = new Map(entries.filter(Boolean));
    cloudflareDailyUsageCache = {dayStart:dayStartUtc,expiresAt:Date.now()+60000,values};
    return values;
  })().finally(()=>{cloudflareDailyUsagePromise=null;});
  return cloudflareDailyUsagePromise;
}

async function cloudflareR2Metrics(accountSlot) {
  const token = cloudflareTokenFor(accountSlot);
  const accountId = CLOUDFLARE_ACCOUNT_IDS[accountSlot];
  if (!token || !accountId) return null;
  const response = await fetch("https://api.cloudflare.com/client/v4/accounts/" + accountId + "/r2/metrics", {
    headers: { authorization: "Bearer " + token, accept: "application/json" },
    signal: AbortSignal.timeout(10000)
  });
  const data = await response.json().catch(() => ({}));
  if (!response.ok || data.success === false) return null;
  const result = data.result || {};
  const classes = [result.standard?.published, result.infrequentAccess?.published].filter(Boolean);
  return {
    storageBytes: classes.reduce((total,item)=>total+Number(item.payloadSize||0)+Number(item.metadataSize||0),0),
    objectCount: classes.reduce((total,item)=>total+Number(item.objects||0),0)
  };
}

// Do not probe user-facing server health endpoints from the admin metrics collector.
// Those probes are real inbound requests and inflate provider request usage while nobody
// is using CastDoo. CPU, memory, request and error metrics are read out-of-band from
// Render/Cloudflare provider APIs. Room/member presence must be event-driven instead.
async function readServerHealth(_server) {
  return {};
}

async function collectProviderMetrics(servers) {
  if (infraMetricCollectionPromise) return infraMetricCollectionPromise;
  if (Date.now() - infraMetricCollectionAt < 60000) return { throttled: true };
  infraMetricCollectionPromise = (async () => {
    const now = new Date();
    const end = now.toISOString();
    const start = new Date(now.getTime() - 60000).toISOString();
    const samples = [];
    const renderServers = (servers || []).filter(server => server.provider === "render" && server.metadata?.renderServiceId);
    const cloudflareServers = (servers || []).filter(server => server.provider === "cloudflare" && server.metadata?.worker);
    const healthByServer = new Map(await Promise.all((servers || []).map(async server => [server.id, await readServerHealth(server)])));
    const status = {
      render: RENDER_API_KEY ? "connected" : "missing RENDER_API_KEY",
      cloudflare1: CLOUDFLARE_API_TOKEN_1 ? "connected" : "missing CLOUDFLARE_API_TOKEN_1",
      cloudflare2: CLOUDFLARE_API_TOKEN_2 ? "connected" : "missing CLOUDFLARE_API_TOKEN_2",
      cloudflare3: CLOUDFLARE_API_TOKEN_3 ? "connected" : "missing CLOUDFLARE_API_TOKEN_3"
    };

    if (RENDER_API_KEY && renderServers.length) {
      const ids = renderServers.map(server => String(server.metadata.renderServiceId));
      const safeRenderMetric = async (name, extra = {}) => {
        try { return await renderMetricSeries(name, ids, start, end, extra); }
        catch (error) {
          const detail = String(error?.message || "provider error");
          if (detail.includes("returned 400") && (name === "http-latency" || name === "http-requests")) {
            status.render = "connected · HTTP request/latency metrics restricted by current Render plan; CPU, memory and bandwidth continue";
          } else {
            status.render = "partial metrics: " + name + " unavailable (" + detail.slice(0, 100) + ")";
          }
          return [];
        }
      };
      try {
        const [cpu, cpuLimit, memory, memoryLimit, requests, requestStatuses, latency, bandwidth, disk, diskCapacity] = await Promise.all([
          safeRenderMetric("cpu"),
          safeRenderMetric("cpu-limit"),
          safeRenderMetric("memory"),
          safeRenderMetric("memory-limit"),
          safeRenderMetric("http-requests"),
          safeRenderMetric("http-requests", { aggregateBy:"statusCode" }),
          safeRenderMetric("http-latency", { quantile: "0.95" }),
          safeRenderMetric("bandwidth"),
          safeRenderMetric("disk-usage"),
          safeRenderMetric("disk-capacity")
        ]);
        const maps = [cpu,cpuLimit,memory,memoryLimit,requests,latency,bandwidth,disk,diskCapacity].map(metricSeriesMap);
        const errorCounts = render5xxByService(requestStatuses);
        for (const server of renderServers) {
          const id = String(server.metadata.renderServiceId);
          const health = healthByServer.get(server.id) || {};
          const cpuValue = maps[0].get(id);
          const cpuLimitValue = maps[1].get(id);
          const memoryValue = maps[2].get(id);
          const memoryLimitValue = maps[3].get(id);
          const bandwidthValue = maps[6].get(id);
          const diskValue = maps[7].get(id);
          const diskCapacityValue = maps[8].get(id);
          const memoryBytes = metricBytes(memoryValue);
          const memoryLimitBytes = metricBytes(memoryLimitValue);
          const diskBytes = metricBytes(diskValue);
          const diskLimitBytes = metricBytes(diskCapacityValue);
          const networkValue = metricBytes(bandwidthValue);
          const cpuPercent = cpuValue && cpuLimitValue && cpuLimitValue.value > 0
            ? Number((cpuValue.value / cpuLimitValue.value * 100).toFixed(2)) : null;
          samples.push({
            server_id: server.id, provider: "render", account_slot: "render", captured_at: end,
            cpu_percent: cpuPercent,
            memory_used_bytes: memoryBytes, memory_limit_bytes: memoryLimitBytes,
            memory_percent: memoryBytes !== null && memoryLimitBytes > 0 ? Number((memoryBytes / memoryLimitBytes * 100).toFixed(2)) : null,
            disk_used_bytes: diskBytes, disk_capacity_bytes: diskLimitBytes,
            disk_percent: diskBytes !== null && diskLimitBytes > 0 ? Number((diskBytes / diskLimitBytes * 100).toFixed(2)) : null,
            requests: Math.round(maps[4].get(id)?.value || 0), errors: errorCounts.get(id) || 0,
            latency_p95_ms: maps[5].get(id)?.value ?? null,
            network_out_bytes: networkValue === null ? null : Math.round(networkValue),
            active_rooms: Number.isFinite(health.active_rooms) ? health.active_rooms : null,
            connected_members: Number.isFinite(health.connected_members) ? health.connected_members : null,
            metadata: { cpuUnit:cpuValue?.unit||"", memoryUnit:memoryValue?.unit||"", cpuReported:Boolean(cpuPercent!==null), memoryReported:Boolean(memoryBytes!==null), diskReported:Boolean(diskValue), requestsReported:Boolean(maps[4].get(id)), errorsReported:(requestStatuses||[]).some(item=>(item.labels||[]).some(label=>label.field==="statusCode")), metricWindow:"1m" }
          });
        }
      } catch {
        status.render = "metrics API error";
        for (const server of renderServers) {
          const health = healthByServer.get(server.id) || {};
          if (health.active_rooms === null && health.connected_members === null) continue;
          samples.push({
            server_id:server.id,provider:"render",account_slot:"render",captured_at:end,
            active_rooms:health.active_rooms??null,connected_members:health.connected_members??null,
            metadata:{source:"health-only",cpuReported:false,memoryReported:false,requestsReported:false,errorsReported:false}
          });
        }
      }
    } else {
      for (const server of renderServers) {
        const health = healthByServer.get(server.id) || {};
        if (health.active_rooms === null && health.connected_members === null) continue;
        samples.push({
          server_id:server.id,provider:"render",account_slot:"render",captured_at:end,
          active_rooms:health.active_rooms??null,connected_members:health.connected_members??null,
          metadata:{source:"health-only",cpuReported:false,memoryReported:false,requestsReported:false,errorsReported:false}
        });
      }
    }

    for (const server of cloudflareServers) {
      const accountSlot = String(server.account_slot || "");
      const cfStatusKey = accountSlot === "cloudflare-account-1" ? "cloudflare1" : accountSlot === "cloudflare-account-2" ? "cloudflare2" : "cloudflare3";
      const health = healthByServer.get(server.id) || {};
      const rows = await cloudflareWorkerMetrics(accountSlot, server.metadata.worker, start, end).catch(error => {
        status[cfStatusKey] = "metrics API error: " + String(error?.message || "provider error").slice(0, 100);
        return null;
      });
      if (!rows) {
        if (health.active_rooms !== null || health.connected_members !== null) {
          samples.push({
            server_id:server.id,provider:"cloudflare",account_slot:accountSlot,captured_at:end,
            active_rooms:health.active_rooms??null,connected_members:health.connected_members??null,
            metadata:{worker:server.metadata.worker,source:"health-only",cpuReported:false,memoryReported:false,requestsReported:false,errorsReported:false,storageStatus:"R2 metrics unavailable; enable R2 in Cloudflare Dashboard"}
          });
        }
        continue;
      }
      const latest = rows.slice().sort((a,b)=>Date.parse(a.dimensions?.datetime||0)-Date.parse(b.dimensions?.datetime||0)).at(-1) || {};
      const sums = rows.reduce((acc,row)=>({
        requests:acc.requests + Number(row.sum?.requests || 0),
        errors:acc.errors + Number(row.sum?.errors || 0),
        responseBytes:acc.responseBytes + Number(row.sum?.responseBodySize || 0)
      }),{requests:0,errors:0,responseBytes:0});
      const q = latest.quantiles || {};
      const r2 = await cloudflareR2Metrics(accountSlot).catch(() => null);
      // Health-only room/member counts were fetched for every provider above, even when metrics credentials are absent.
      const memoryBytes = Number(q.memoryUsageBytesP99);
      samples.push({
        server_id:server.id, provider:"cloudflare", account_slot:accountSlot, captured_at:end,
        cpu_percent:null, cpu_time_p50_us:Number(q.cpuTimeP50)||null, cpu_time_p99_us:Number(q.cpuTimeP99)||null,
        memory_used_bytes:Number.isFinite(memoryBytes)?Math.round(memoryBytes):null,
        memory_limit_bytes:128*1024*1024,
        memory_percent:Number.isFinite(memoryBytes)?Number((memoryBytes/(128*1024*1024)*100).toFixed(2)):null,
        disk_used_bytes:r2 ? Math.round(r2.storageBytes) : null,
        requests:sums.requests, errors:sums.errors, network_out_bytes:sums.responseBytes,
        active_rooms:health.active_rooms ?? null, connected_members:health.connected_members ?? null,
        metadata:{ worker:server.metadata.worker, metricWindow:"1m", cpuMetric:"p50/p99 invocation CPU time", memoryMetric:"p99 isolate memory", requestsReported:true, errorsReported:true, r2StorageBytes:r2?.storageBytes??null, r2ObjectCount:r2?.objectCount??null, storageStatus:r2?"R2 usage available":"R2 metrics unavailable; enable R2 in Cloudflare Dashboard" }
      });
    }
    if (samples.length) {
      try {
        await supabaseRest("castdoo_infra_metric_samples", {
          method:"POST", headers:{Prefer:"return=minimal"}, body:JSON.stringify(samples)
        });
      } catch (error) {
        status.supabase = "sample write failed: " + String(error?.message || "database error").slice(0, 100);
      }
    }
    infraMetricCollectionAt = Date.now();
    return { status, sampleCount:samples.length, capturedAt:end };
  })().finally(() => { infraMetricCollectionPromise = null; });
  return infraMetricCollectionPromise;
}

async function supabaseProfiles(query = "") {
  if (!SUPABASE_SERVICE_KEY) throw Object.assign(new Error("Supabase server key is not configured on Render. Set SUPABASE_SERVICE_ROLE_KEY (server-side only)."), { status: 503 });
  const params = new URLSearchParams({ select: "id,auth_provider,auth_user_id,firebase_uid,public_id,username,display_name,avatar_url,is_online,last_seen_at,created_at", order: "created_at.desc", limit: "500" });
  if (query) params.set("or", `(public_id.ilike.*${query}*,firebase_uid.ilike.*${query}*,username.ilike.*${query}*,display_name.ilike.*${query}*)`);
  const response = await fetch(`${SUPABASE_URL}/rest/v1/profiles?${params}`, { headers: { apikey: SUPABASE_SERVICE_KEY, authorization: `Bearer ${SUPABASE_SERVICE_KEY}` }, signal: AbortSignal.timeout(12000) });
  const data = await response.json().catch(() => []);
  if (!response.ok) throw Object.assign(new Error(`Supabase profiles query failed (${response.status})`), { status: 502 });
  return Array.isArray(data) ? data : [];
}
async function canonicalPushDevices(d) {
  const [records, profiles] = await Promise.all([
    d.collection("push_devices").find({enabled:true,$or:[{fcmToken:{$type:"string"}},{endpoint:{$type:"string"}}]}).sort({updatedAt:-1}).limit(1000).toArray(),
    supabaseProfiles("").catch(() => [])
  ]);
  const byIdentity = new Map();
  for (const profile of profiles) {
    if (profile.firebase_uid) byIdentity.set(String(profile.firebase_uid), profile);
    if (profile.auth_user_id) byIdentity.set(String(profile.auth_user_id), profile);
  }
  const grouped = new Map();
  for (const device of records) {
    const uid = String(device.uid || "");
    const profile = byIdentity.get(uid);
    const canonicalUid = String(profile?.firebase_uid || profile?.auth_user_id || uid || device._id);
    const installation = String(device.installationId || "").trim();
    const key = installation ? "installation:" + installation : "account:" + canonicalUid;
    let row = grouped.get(key);
    if (!row) {
      row = {
        uid: canonicalUid, firebaseUid: profile?.firebase_uid || canonicalUid,
        supabaseId: profile?.public_id || "", authProvider: profile?.auth_provider || "firebase",
        displayName: profile?.display_name || "", username: profile?.username || "",
        platform: device.platform || "Android", transports: new Set(), linkedUids: new Set(),
        enabled: false, createdAt: device.createdAt || null,
        updatedAt: device.updatedAt || null, lastSeenAt: device.lastSeenAt || null
      };
      grouped.set(key, row);
    }
    if (uid) row.linkedUids.add(uid);
    row.transports.add(device.fcmToken || device.transport === "fcm" ? "FCM" : "UnifiedPush");
    row.enabled = row.enabled || device.enabled === true;
    if (!row.createdAt || (device.createdAt && new Date(device.createdAt) < new Date(row.createdAt))) row.createdAt = device.createdAt;
    if (device.updatedAt && (!row.updatedAt || new Date(device.updatedAt) > new Date(row.updatedAt))) row.updatedAt = device.updatedAt;
    if (device.lastSeenAt && (!row.lastSeenAt || new Date(device.lastSeenAt) > new Date(row.lastSeenAt))) row.lastSeenAt = device.lastSeenAt;
  }
  return [...grouped.values()].map(row => ({ ...row, linkedAccounts: row.linkedUids.size, transport: [...row.transports].join(" + ") }));
}
async function firebaseUser(req) {
  if (!SERVICE_ACCOUNT || !getApps().length) throw Object.assign(new Error("CastDoo Firebase Admin service-account credentials are missing on the server."), {status:503});
  const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
  if (!match) return null;
  try { return await getAuth().verifyIdToken(match[1]); } catch { return null; }
}

async function verifiedAppIdentity(req) {
  const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
  if (!match) return null;
  const token = match[1];

  // Firebase ID tokens are verified with Firebase Admin.
  if (SERVICE_ACCOUNT && getApps().length) {
    try {
      const firebase = await getAuth().verifyIdToken(token);
      if (firebase?.uid) return { id: String(firebase.uid), provider: "firebase", email: String(firebase.email || "").trim().toLowerCase() };
    } catch {}
  }

  // Supabase access tokens are verified by the Supabase Auth user endpoint.
  if (!SUPABASE_PUBLIC_KEY) return null;
  try {
    const response = await fetch(`${SUPABASE_URL}/auth/v1/user`, {
      headers: {
        apikey: SUPABASE_PUBLIC_KEY,
        authorization: "Bearer " + token
      },
      signal: AbortSignal.timeout(8000)
    });
    if (!response.ok) return null;
    const user = await response.json().catch(() => null);
    if (!user?.id) return null;
    return { id: String(user.id), provider: "supabase", email: String(user.email || "").trim().toLowerCase() };
  } catch {
    return null;
  }
}
async function googleProfile(req) {
  const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
  if (!match) throw Object.assign(new Error("Sign in with Google to continue."), { status: 401 });
  const response = await fetch("https://www.googleapis.com/oauth2/v3/userinfo", {
    headers: { authorization: "Bearer " + match[1] },
    signal: AbortSignal.timeout(8000)
  });
  if (!response.ok) throw Object.assign(new Error("Google sign-in expired. Please reconnect your account."), { status: 401 });
  const data = await response.json();
  if (!data.sub || !data.email || data.email_verified !== true) {
    throw Object.assign(new Error("Google did not provide a verified account identity."), { status: 401 });
  }
  return {
    uid: String(data.sub),
    email: String(data.email).trim().toLowerCase(),
    name: String(data.name || data.given_name || "CastDoo user").trim().slice(0, 80),
    photoUrl: String(data.picture || "").startsWith("https://") ? String(data.picture).slice(0, 1000) : ""
  };
}
async function syncGoogleProfile(d, user) {
  await d.collection("castdoo_profiles").updateOne(
    { uid: user.uid },
    { $set: { email: user.email, name: user.name, photoUrl: user.photoUrl, updatedAt: new Date() },
      $setOnInsert: { uid: user.uid, friends: [], createdAt: new Date() } },
    { upsert: true }
  );
  return d.collection("castdoo_profiles").findOne({ uid: user.uid });
}
async function friendRoutes(req, res, url) {
  const user = await googleProfile(req);
  const d = await database();
  const profiles = d.collection("castdoo_profiles");
  const requests = d.collection("castdoo_friend_requests");
  const me = await syncGoogleProfile(d, user);

  if (req.method === "GET" && url.pathname === "/api/friends") {
    const ids = Array.isArray(me.friends) ? me.friends.slice(0, 6) : [];
    const friends = ids.length ? await profiles.find({ uid: { $in: ids } }, { projection: { uid: 1, email: 1, name: 1, photoUrl: 1 } }).toArray() : [];
    const [incoming, outgoing] = await Promise.all([
      requests.find({ recipientEmail: user.email, status: "pending" }).sort({ createdAt: -1 }).limit(30).toArray(),
      requests.find({ senderUid: user.uid, status: "pending" }).sort({ createdAt: -1 }).limit(30).toArray()
    ]);
    const senderIds = [...new Set(incoming.map(item => item.senderUid))];
    const senders = senderIds.length ? await profiles.find({ uid: { $in: senderIds } }, { projection: { uid: 1, email: 1, name: 1, photoUrl: 1 } }).toArray() : [];
    const senderMap = new Map(senders.map(item => [item.uid, item]));
    return send(res, 200, {
      profile: { uid: user.uid, email: user.email, name: user.name, photoUrl: user.photoUrl },
      friends: friends.map(({ _id, ...item }) => item),
      incomingRequests: incoming.map(item => ({ requestId: item.requestId, createdAt: item.createdAt, sender: senderMap.get(item.senderUid) || { uid: item.senderUid, name: "CastDoo user", email: "" } })),
      outgoingRequests: outgoing.map(item => ({ requestId: item.requestId, recipientEmail: item.recipientEmail, createdAt: item.createdAt })),
      friendLimit: 6
    });
  }

  if (req.method === "POST" && url.pathname === "/api/friends/request") {
    const input = await body(req);
    const email = String(input.email || "").trim().toLowerCase();
    if (!/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(email) || email.length > 254) return send(res, 400, { error: "Enter a valid Google account email." });
    if (email === user.email) return send(res, 400, { error: "You cannot add your own account." });
    if ((me.friends || []).length >= 6) return send(res, 409, { error: "Friend limit reached. CastDoo allows up to 6 friends." });
    const target = await profiles.findOne({ email }, { projection: { uid: 1, friends: 1 } });
    if (target && (target.friends || []).includes(user.uid)) return send(res, 409, { error: "You are already friends." });
    const existing = await requests.findOne({ senderUid: user.uid, recipientEmail: email, status: "pending" });
    if (existing) return send(res, 409, { error: "A friend request is already pending." });
    const reverse = await requests.findOne({ senderUid: target?.uid || "", recipientEmail: user.email, status: "pending" });
    if (reverse) return send(res, 409, { error: "This person has already sent you a request. Accept it from Incoming requests." });
    const requestId = crypto.randomUUID();
    await requests.insertOne({ requestId, senderUid: user.uid, senderEmail: user.email, recipientUid: target?.uid || null,
      recipientEmail: email, status: "pending", createdAt: new Date() });
    return send(res, 201, { ok: true, requestId, message: "Friend request sent." });
  }

  if (req.method === "POST" && url.pathname === "/api/friends/requests/accept") {
    const input = await body(req);
    const requestId = String(input.requestId || "");
    if (!requestId || requestId.length > 80) return send(res, 400, { error: "Invalid friend request." });
    const request = await requests.findOne({ requestId, recipientEmail: user.email, status: "pending" });
    if (!request) return send(res, 404, { error: "Friend request not found or already handled." });
    const sender = await profiles.findOne({ uid: request.senderUid });
    if (!sender) return send(res, 404, { error: "The sender profile is no longer available." });
    const session = client.startSession();
    try {
      await session.withTransaction(async () => {
        const currentMe = await profiles.findOne({ uid: user.uid }, { session });
        const currentSender = await profiles.findOne({ uid: request.senderUid }, { session });
        if (!currentMe || !currentSender) throw Object.assign(new Error("Both users must have an active CastDoo profile."), { status: 409 });
        if ((currentMe.friends || []).includes(request.senderUid)) {
          await requests.updateOne({ requestId, status: "pending" }, { $set: { status: "accepted", handledAt: new Date() } }, { session });
          return;
        }
        const max = { $expr: { $lt: [{ $size: { $ifNull: ["$friends", []] } }, 6] } };
        const a = await profiles.updateOne({ uid: user.uid, ...max }, { $addToSet: { friends: request.senderUid }, $set: { updatedAt: new Date() } }, { session });
        const b = await profiles.updateOne({ uid: request.senderUid, ...max }, { $addToSet: { friends: user.uid }, $set: { updatedAt: new Date() } }, { session });
        if (a.modifiedCount !== 1 || b.modifiedCount !== 1) throw Object.assign(new Error("One of the accounts has reached the 6 friend limit."), { status: 409 });
        await requests.updateOne({ requestId, status: "pending" }, { $set: { status: "accepted", handledAt: new Date() } }, { session });
      });
      return send(res, 200, { ok: true, message: "Friend added." });
    } finally {
      await session.endSession();
    }
  }

  if (req.method === "POST" && url.pathname === "/api/friends/requests/decline") {
    const input = await body(req);
    const requestId = String(input.requestId || "");
    const result = await requests.updateOne({ requestId, recipientEmail: user.email, status: "pending" }, { $set: { status: "declined", handledAt: new Date() } });
    return result.modifiedCount ? send(res, 200, { ok: true }) : send(res, 404, { error: "Friend request not found or already handled." });
  }

  const removeMatch = url.pathname.startsWith("/api/friends/") ? url.pathname.slice("/api/friends/".length) : "";
  if (req.method === "DELETE" && removeMatch) {
    const friendUid = decodeURIComponent(removeMatch).slice(0, 200);
    if (friendUid === user.uid) return send(res, 400, { error: "Invalid friend." });
    const session = client.startSession();
    try {
      await session.withTransaction(async () => {
        await profiles.updateOne({ uid: user.uid }, { $pull: { friends: friendUid }, $set: { updatedAt: new Date() } }, { session });
        await profiles.updateOne({ uid: friendUid }, { $pull: { friends: user.uid }, $set: { updatedAt: new Date() } }, { session });
      });
      return send(res, 200, { ok: true });
    } finally {
      await session.endSession();
    }
  }
  return send(res, 404, { error: "Friend endpoint not found." });
}
async function authorized(req) {
  const apiKey = String(req.headers["x-admin-key"] || "");
  if (ADMIN_API_KEY && apiKey && apiKey.length === ADMIN_API_KEY.length &&
      crypto.timingSafeEqual(Buffer.from(apiKey), Buffer.from(ADMIN_API_KEY))) {
    req.adminRole="owner"; req.adminPermissions=["*"]; return true;
  }
  const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
  if (!match) return false;
  const bearer = match[1];
  if (bearer.length >= 40 && URI) {
    try {
      const d = await database();
      const tokenHash = crypto.createHash("sha256").update(bearer).digest("hex");
      const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null });
      if (device) {
        await d.collection("admin_devices").updateOne({ _id: device._id }, { $set: { lastSeenAt: new Date() } });
        req.adminDeviceId=String(device._id);
        req.adminEmail=OWNER_ADMIN_EMAIL;
        req.adminRole="owner";
        req.adminPermissions=["*"];
        return true;
      }
      const session=await d.collection("admin_sessions").findOne({tokenHash,revokedAt:null,expiresAt:{$gt:new Date()}});
      if(session){
        const email=String(session.email||"").toLowerCase();
        const assignment=email===OWNER_ADMIN_EMAIL?{role:"owner"}:await d.collection("admin_users").findOne({email,active:true});
        if(!assignment)return false;
        const role=String(assignment.role||"viewer").toLowerCase();
        const custom=ROLE_DEFAULTS[role]?null:await d.collection("admin_roles").findOne({name:role,active:true});
        req.adminSessionId=String(session._id);req.adminEmail=email;req.adminRole=role;
        req.adminPermissions=role==="owner"?["*"]:(custom?.permissions||ROLE_DEFAULTS[role]||["dashboard.view"]);
        await d.collection("admin_sessions").updateOne({_id:session._id},{$set:{lastSeenAt:new Date()}});
        return true;
      }
    } catch { return false; }
  }
  const decoded = await firebaseUser(req);
  const email=String(decoded?.email||"").trim().toLowerCase();
  if(!email)return false;
  if(email===OWNER_ADMIN_EMAIL){req.adminEmail=email;req.adminRole="owner";req.adminPermissions=["*"];return true;}
  if(!URI)return false;
  try{
    const d=await database();
    const assignment=await d.collection("admin_users").findOne({email,active:true});
    if(!assignment)return false;
    const role=String(assignment.role||"viewer").toLowerCase();
    const custom=ROLE_DEFAULTS[role]?null:await d.collection("admin_roles").findOne({name:role,active:true});
    req.adminEmail=email;req.adminRole=role;
    req.adminPermissions=custom?.permissions||ROLE_DEFAULTS[role]||["dashboard.view"];
    return true;
  }catch{return false;}
}
async function handler(req,res) {
  if (req.method === "OPTIONS") return send(res,204,{});
  const url = new URL(req.url,"http://localhost");
  if (partyS4Transport) {
    const s4ProtectedRoute =
      (req.method === "POST" && ["/api/voice/rooms", "/api/voice/rooms/join", "/api/voice/rooms/leave"].includes(url.pathname)) ||
      (req.method === "GET" && /^\/api\/voice\/rooms\/11\d{4}$/.test(url.pathname));
    const s4Identity = s4ProtectedRoute ? await verifiedAppIdentity(req) : null;
    if (s4ProtectedRoute && !s4Identity) {
      return send(res, 401, { error: "A valid signed-in CastDoo session is required for Party S4." });
    }
    if (await partyS4Transport.handle(req, res, url, body, s4Identity)) return;
  }
  if (url.pathname === "/health") return send(res,200,{ok:true,service:"streamforge-admin-api",databaseConfigured:Boolean(URI),authConfigured:Boolean(SERVICE_ACCOUNT),firebaseAdminConfigured:Boolean(SERVICE_ACCOUNT),firebaseProject:SERVICE_ACCOUNT?.project_id || null,partyS4Configured:Boolean(PARTY_S4_SERVICE_ACCOUNT),partyS4Project:PARTY_S4_PROJECT_ID,fcmConfigured:Boolean(SERVICE_ACCOUNT),webPushConfigured:pushConfigured(),pushTransport:"FCM + Web Push"});
  if(req.method==="POST"&&url.pathname==="/api/admin/email-login"){
    try{
      const input=await body(req);
      const email=String(input.email||"").trim().toLowerCase();
      const password=String(input.password||"");
      if(!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)||!password)return send(res,400,{error:"Enter your CastDoo email and password."});
      if(!SUPABASE_PUBLIC_KEY)return send(res,503,{error:"Admin email sign-in is not configured."});
      const response=await fetch(SUPABASE_URL+"/auth/v1/token?grant_type=password",{
        method:"POST",headers:{apikey:SUPABASE_PUBLIC_KEY,"content-type":"application/json"},
        body:JSON.stringify({email,password}),signal:AbortSignal.timeout(12000)
      });
      const auth=await response.json().catch(()=>({}));
      if(!response.ok||!auth.access_token||!auth.user?.email)return send(res,401,{error:"Email or password is incorrect."});
      const verifiedEmail=String(auth.user.email).trim().toLowerCase();
      const d=await database();
      const assignment=verifiedEmail===OWNER_ADMIN_EMAIL?{role:"owner"}:await d.collection("admin_users").findOne({email:verifiedEmail,active:true});
      if(!assignment)return send(res,403,{error:"This email has no CastDoo Admin role. Ask the Owner to assign one."});
      const role=String(assignment.role||"viewer").toLowerCase();
      const token=crypto.randomBytes(36).toString("base64url");
      const expiresAt=new Date(Date.now()+30*24*60*60*1000);
      await d.collection("admin_sessions").insertOne({
        tokenHash:crypto.createHash("sha256").update(token).digest("hex"),
        email:verifiedEmail,createdAt:new Date(),expiresAt,lastSeenAt:new Date()
      });
      await d.collection("admin_audit_logs").insertOne({action:"admin_user.login",email:verifiedEmail,role,createdAt:new Date()});
      return send(res,200,{token,email:verifiedEmail,role,expiresAt:expiresAt.toISOString()});
    }catch(error){
      console.error("admin_email_login_failed",String(error?.message||error).slice(0,140));
      return send(res,Number(error.status)||500,{error:error.status?error.message:"Admin sign-in is temporarily unavailable."});
    }
  }
  // Read-only party control document consumed by every room-creation edge.
  // It contains routing policy only; admin mutations remain authenticated below.
  if (req.method === "GET" && url.pathname === "/api/public/party/control") {
    try {
      if (publicPartyControlCache && Date.now() - publicPartyControlCacheAt < 3000) {
        return send(res,200,publicPartyControlCache);
      }
      const [configs, servers, metricRows] = await Promise.all([
        supabaseRest("castdoo_party_routing_config?select=render_weight,cloudflare_1_weight,cloudflare_2_weight,creation_paused,auto_mode,updated_at&id=eq.1"),
        supabaseRest("castdoo_infra_servers?select=id,name,provider,account_slot,role,endpoint,enabled,paused,drain,weight,metadata&order=provider.asc,name.asc"),
        supabaseRest("castdoo_infra_metric_samples?select=server_id,cpu_percent,cpu_time_p50_us,cpu_time_p99_us,memory_used_bytes,memory_limit_bytes,memory_percent,disk_used_bytes,disk_capacity_bytes,disk_percent,requests,errors,latency_p95_ms,active_rooms,connected_members,captured_at,metadata&order=captured_at.desc&limit=500")
      ]);
      const config = configs?.[0];
      if (!config) return send(res,503,{ok:false,error:"Party routing policy is not initialized"});
      const latestByServer = new Map();
      const loadFields = ["cpu_percent","cpu_time_p50_us","cpu_time_p99_us","memory_used_bytes","memory_limit_bytes","memory_percent","disk_used_bytes","disk_capacity_bytes","disk_percent","requests","errors","latency_p95_ms","active_rooms","connected_members"];
      for (const sample of metricRows || []) {
        const id = String(sample.server_id);
        let merged = latestByServer.get(id);
        if (!merged) {
          merged = {...sample,metadata:{...(sample.metadata||{})}};
          latestByServer.set(id,merged);
        }
        for (const field of loadFields) {
          if ((merged[field] === null || merged[field] === undefined) && sample[field] !== null && sample[field] !== undefined) {
            merged[field] = sample[field];
            merged[field + "_captured_at"] = sample.captured_at;
            if (field === "cpu_percent" || field === "cpu_time_p99_us") merged.metadata.cpuReported = true;
            if (field === "memory_percent" || field === "memory_used_bytes") merged.metadata.memoryReported = true;
            if (field === "requests") merged.metadata.requestsReported = sample.metadata?.requestsReported !== false;
            if (field === "errors") merged.metadata.errorsReported = sample.metadata?.errorsReported !== false;
          }
        }
      }
      const payload = {
        ok:true,
        config:{
          render_weight:Number(config.render_weight)||0,
          cloudflare_1_weight:Number(config.cloudflare_1_weight)||0,
          cloudflare_2_weight:Number(config.cloudflare_2_weight)||0,
          creation_paused:Boolean(config.creation_paused),
          auto_mode:Boolean(config.auto_mode),
          updated_at:config.updated_at
        },
        servers:(servers||[]).filter(server=>server.role==="party-rooms").map(server=>({
          id:server.id,name:server.name,provider:server.provider,account_slot:server.account_slot,
          role:server.role,endpoint:server.endpoint,enabled:server.enabled!==false,
          paused:Boolean(server.paused),drain:Boolean(server.drain),weight:Number(server.weight)||0,
          metadata:server.metadata||{},latestMetrics:latestByServer.get(String(server.id))||null
        })),
        generatedAt:Date.now()
      };
      publicPartyControlCache = payload;
      publicPartyControlCacheAt = Date.now();
      return send(res,200,payload);
    } catch(error) {
      console.error("public_party_control_unavailable");
      return send(res,503,{ok:false,error:"Party routing control is temporarily unavailable"});
    }
  }

  // One lobby request from the app. The API fans out once to each Party server,
  // then returns a merged directory; voice/video media continues peer-to-peer.
  if (req.method === "GET" && url.pathname === "/api/public/party/rooms") {
    try {
      const allServers = await supabaseRest("castdoo_infra_servers?select=id,name,provider,role,endpoint,enabled,paused,drain&order=provider.asc,name.asc");
      const hosting = (allServers || []).filter(server =>
        server.role === "party-rooms" && String(server.endpoint || "").startsWith("https://")
      );
      const directorySource = {
        id: "cf-party-directory", name: "Cloudflare Render room directory",
        provider: "cloudflare", role: "directory",
        endpoint: "https://streamforge-cloudflare-voice.mranit66.workers.dev"
      };
      const sources = [...hosting, directorySource];
      const ownerByEndpoint = new Map((allServers || []).map(server => [
        String(server.endpoint || "").replace(/\/+$/, ""), server
      ]));
      const snapshots = await Promise.all(sources.map(async source => {
        const sourceEndpoint = String(source.endpoint).replace(/\/+$/, "");
        try {
          const response = await fetch(sourceEndpoint + "/api/voice/monitor/rooms", {
            headers: { accept: "application/json" },
            signal: AbortSignal.timeout(7000)
          });
          if (!response.ok) throw new Error("HTTP " + response.status);
          const payload = await response.json();
          const rooms = (Array.isArray(payload.rooms) ? payload.rooms : []).map(room => {
            const ownerEndpoint = String(room.endpoint || sourceEndpoint).replace(/\/+$/, "");
            const owner = ownerByEndpoint.get(ownerEndpoint) || source;
            return {
              ...room, endpoint: ownerEndpoint, serverId: String(owner.id),
              provider: String(owner.provider || source.provider || ""),
              serverName: String(owner.name || source.name || owner.id)
            };
          });
          return { serverId: String(source.id), available: true, rooms };
        } catch (error) {
          return { serverId: String(source.id), available: false, error: String(error.message || "Unavailable").slice(0, 100), rooms: [] };
        }
      }));
      const rooms = [...new Map(snapshots.flatMap(snapshot => snapshot.rooms).map(room => [String(room.roomId), room])).values()];
      const availableServers = snapshots.filter(snapshot => snapshot.available).length;
      return send(res, 200, {
        ok: true, rooms, availableServers,
        unavailableServers: snapshots.length - availableServers,
        generatedAt: Date.now()
      });
    } catch (error) {
      console.error("public_party_rooms_unavailable");
      return send(res, 503, { ok: false, error: "Party lobby is temporarily unavailable." });
    }
  }
  if (url.pathname === "/api/friends" || url.pathname.startsWith("/api/friends/")) {
    try { return await friendRoutes(req, res, url); }
    catch (error) {
      console.error("castdoo_friends_request_failed");
      return send(res, Number(error.status) || 500, { error: error.message || "Friends service is temporarily unavailable." });
    }
  }
  // Legacy Render release/version API retired. The Cloudflare version service is now authoritative.
  if (url.pathname.startsWith("/api/releases/")) {
    if (req.method === "GET" && /^\/api\/releases\/(stable|beta|admin)$/.test(url.pathname)) {
      const track = url.pathname.split("/").pop();
      return send(res, 200, { track, versionName: "", versionCode: 1, minimumVersionCode: 1, forceUpdate: false, updateType: "mini", updateUrl: "", releaseNotes: "", disabled: true });
    }
    return send(res, 410, { error: "Legacy Render release/version management has been retired." });
  }

  if (req.method === "POST" && url.pathname === "/api/admin/pair") {
    try {
      if (!PAIRING_CODE) return send(res,503,{error:"Admin device pairing is not configured on the server"});
      const input = await body(req);
      const supplied = String(input.code || "").trim();
      const ip = String(req.socket.remoteAddress || "unknown");
      const ipHash = crypto.createHash("sha256").update(ip).digest("hex");
      const d = await database();
      const attempts = d.collection("admin_pairing_attempts");
      const now = new Date();
      let attempt = await attempts.findOne({ ipHash });
      if (!attempt || !attempt.expireAt || attempt.expireAt <= now) {
        attempt = { ipHash, count: 0, expireAt: new Date(now.getTime() + 10 * 60 * 1000) };
      }
      if (attempt.count >= 8) return send(res,429,{error:"Too many pairing attempts. Try again in 10 minutes."});
      if (!supplied || supplied.length !== PAIRING_CODE.length ||
          !crypto.timingSafeEqual(Buffer.from(supplied), Buffer.from(PAIRING_CODE))) {
        await attempts.updateOne(
          { ipHash },
          { $set: { count: attempt.count + 1, expireAt: attempt.expireAt, updatedAt: now } },
          { upsert: true }
        );
        return send(res,401,{error:"Invalid pairing code"});
      }
      await attempts.deleteOne({ ipHash });
      const token = crypto.randomBytes(32).toString("base64url");
      const activeAdminDevices=await d.collection("admin_devices").countDocuments({revokedAt:null});
      await d.collection("admin_devices").insertOne({
        role:activeAdminDevices===0?"owner":"viewer",
        tokenHash: crypto.createHash("sha256").update(token).digest("hex"),
        label: String(input.label || "CastDoo Admin Android").slice(0,80),
        createdAt: now, lastSeenAt: now, revokedAt: null
      });
      return send(res,200,{paired:true,token});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Device pairing failed"}); }
  }

  if (req.method === "POST" && url.pathname === "/api/usage/session") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res,401,{error:"Sign in required"});
      const input = await body(req);
      const d = await database();
      const now = new Date();
      const uid = identity.id;
      const platform = String(input.platform || "android").slice(0,24);
      const appVersion = String(input.appVersion || "").slice(0,40) || null;
      const previous = await d.collection("app_users").findOne({uid},{projection:{lastSeenAt:1}});
      const releaseTrack = String(input.releaseTrack || "").slice(0,24) || null;
      await d.collection("app_users").updateOne(
        {uid},
        {$set:{uid,platform,authProvider:identity.provider,lastSeenAt:now,...(appVersion?{appVersion}:{}),...(releaseTrack?{releaseTrack}:{})},$setOnInsert:{firstSeenAt:now}},
        {upsert:true}
      );
      const lastSeen = previous?.lastSeenAt ? new Date(previous.lastSeenAt).getTime() : 0;
      if (!lastSeen || now.getTime() - lastSeen >= 10 * 60 * 1000) {
        await d.collection("admin_events").insertOne({type:"app.session",uid,platform,authProvider:identity.provider,appVersion,releaseTrack,createdAt:now});
      }
      return send(res,200,{tracked:true,source:"authenticated_app_session",provider:identity.provider});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"App session tracking failed"}); }
  }

  if (req.method === "POST" && url.pathname === "/api/usage/events") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res,401,{error:"Sign in required"});
      const input = await body(req);
      if (input.consent !== true || Number(input.consentVersion) !== 2) return send(res,403,{error:"Current optional usage analytics consent is required"});
      const events = Array.isArray(input.events) ? input.events.slice(0,30) : [];
      if (!events.length) return send(res,400,{error:"At least one telemetry event is required"});
      const allowedTypes = new Set([
        "app_session","active_time","screen_view","feature_used","stream_start","stream_end",
        "recording_start","recording_end","party_join","party_host","chat_message","app_error","api_error"
      ]);
      const now = new Date();
      const minTime = now.getTime() - 30 * 86400000;
      const maxTime = now.getTime() + 5 * 60000;
      const clean = new Map();
      for (const event of events) {
        if (!event || typeof event !== "object" || Array.isArray(event)) continue;
        const eventId = String(event.eventId || "").slice(0,64);
        const type = String(event.type || "");
        const occurredAt = new Date(event.occurredAt || now);
        if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(eventId)) continue;
        if (!allowedTypes.has(type) || !Number.isFinite(occurredAt.getTime()) || occurredAt.getTime() < minTime || occurredAt.getTime() > maxTime) continue;
        const durationSeconds = Number.isSafeInteger(Number(event.durationSeconds)) ? Math.max(0,Math.min(3600,Number(event.durationSeconds))) : 0;
        const screen = /^[a-z0-9_-]{1,48}$/i.test(String(event.screen || "")) ? String(event.screen) : null;
        const feature = /^[a-z0-9_-]{1,64}$/i.test(String(event.feature || "")) ? String(event.feature) : null;
        const statusCode = Number.isInteger(Number(event.statusCode)) && Number(event.statusCode) >= 100 && Number(event.statusCode) <= 599 ? Number(event.statusCode) : null;
        const latencyMs = Number.isInteger(Number(event.latencyMs)) && Number(event.latencyMs) >= 0 && Number(event.latencyMs) <= 600000 ? Number(event.latencyMs) : null;
        clean.set(eventId,{
          eventId,uid:identity.id,authProvider:identity.provider,type,occurredAt,createdAt:now,
          durationSeconds,screen,feature,statusCode,latencyMs,
          sessionId:String(event.sessionId || input.sessionId || "").slice(0,64) || null,
          platform:String(input.platform || "android").slice(0,24),
          appVersion:String(input.appVersion || "").slice(0,40) || null,
          releaseTrack:String(event.releaseTrack || input.releaseTrack || "").slice(0,24) || null
        });
      }
      if (!clean.size) return send(res,400,{error:"No valid telemetry events were supplied"});
      const d = await database();
      const operations = [...clean.values()].map(doc=>({
        updateOne:{filter:{eventId:doc.eventId},update:{$setOnInsert:doc},upsert:true}
      }));
      const result = await d.collection("app_telemetry_events").bulkWrite(operations,{ordered:false});
      return send(res,202,{accepted:true,received:events.length,inserted:Number(result.upsertedCount||0)});
    } catch(error) {
      if (error?.code === 11000 || error?.writeErrors?.every(item=>item.code===11000)) return send(res,202,{accepted:true,duplicateEvents:true});
      return send(res,error.status||500,{error:error.status?error.message:"Telemetry ingestion failed"});
    }
  }

  if (req.method === "POST" && url.pathname === "/api/devices/fcm/register") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "CastDoo Firebase Admin credentials are not configured on the server."});
      const input = await body(req);
      const token = String(input.token || "").trim();
      if (token.length < 40 || token.length > 4096) return send(res,400,{error:"A valid Firebase messaging token is required"});
      const d = await database();
      const now = new Date();
      await d.collection("push_devices").updateOne(
        {uid:identity.uid,endpoint:`fcm:${token}`},
        {$set:{uid:identity.uid,endpoint:`fcm:${token}`,fcmToken:token,token,platform:"android",transport:"fcm",enabled:true,updatedAt:now,lastSeenAt:now},$setOnInsert:{createdAt:now}},
        {upsert:true}
      );
      await d.collection("app_users").updateOne(
        {uid:identity.uid},
        {$set:{uid:identity.uid,platform:"android",lastSeenAt:now},$setOnInsert:{firstSeenAt:now}},
        {upsert:true}
      );
      await d.collection("admin_events").insertOne({type:"push.fcm_device_registered",uid:identity.uid,platform:"android",createdAt:now});
      return send(res,200,{registered:true,transport:"FCM",tracked:true});
    } catch(error) { console.error("fcm_device_registration_failed"); return send(res,error.status||500,{error:error.status?error.message:"FCM device registration failed"}); }
  }
  if (req.method === "POST" && url.pathname === "/api/devices/register") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,401,{error:"Sign in required"});
      const input = await body(req);
      const endpoint = String(input.endpoint || "").trim();
      const p256dh = String(input.p256dh || "").trim();
      const auth = String(input.auth || "").trim();
      if (!endpoint.startsWith("https://") || endpoint.length > 4096 ||
          !p256dh || p256dh.length > 512 || !auth || auth.length > 256) {
        return send(res,400,{error:"A valid UnifiedPush endpoint and Web Push keys are required"});
      }
      const d = await database();
      await d.collection("push_devices").updateOne(
        {uid: identity.uid, endpoint},
        {$set:{uid:identity.uid,endpoint,keys:{p256dh,auth},instance:String(input.instance || "default"),platform:"android",enabled:true,updatedAt:new Date()},$setOnInsert:{createdAt:new Date()}},
        {upsert:true}
      );
      return send(res,200,{registered:true});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Device registration failed"}); }
  }
  if (req.method === "DELETE" && url.pathname === "/api/account") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are not configured."});
      const uid = identity.uid;
      const email = String(identity.email || "").trim().toLowerCase();
      const d = await database();
      const firestore = getFirestore();
      const userRef = firestore.collection("users").doc(uid);
      const [friendships, publicIds] = await Promise.all([
        firestore.collection("friendships").where("members", "array-contains", uid).get(),
        firestore.collection("publicIds").where("uid", "==", uid).get()
      ]);
      const batch = firestore.batch();
      batch.delete(userRef);
      batch.delete(firestore.collection("publicProfiles").doc(uid));
      friendships.docs.forEach(doc => batch.delete(doc.ref));
      publicIds.docs.forEach(doc => batch.delete(doc.ref));
      await batch.commit();

      await Promise.all([
        d.collection("castdoo_profiles").updateMany({friends:uid},{$pull:{friends:uid}}),
        d.collection("castdoo_profiles").deleteOne({uid}),
        d.collection("castdoo_friend_requests").deleteMany({$or:[
          {senderUid:uid},{recipientUid:uid},
          ...(email ? [{senderEmail:email},{recipientEmail:email}] : [])
        ]}),
        d.collection("app_users").deleteMany({uid}),
        d.collection("push_devices").deleteMany({uid}),
        d.collection("notifications").deleteMany({uid}),
        d.collection("support_reports").deleteMany({uid}),
        d.collection("admin_events").deleteMany({uid})
      ]);

      if (SUPABASE_SERVICE_KEY) {
        const params = new URLSearchParams({firebase_uid:"eq." + uid});
        const response = await fetch(SUPABASE_URL + "/rest/v1/profiles?" + params.toString(), {
          method:"DELETE",
          headers:{
            apikey:SUPABASE_SERVICE_KEY,
            ...(SUPABASE_SERVICE_KEY.startsWith("sb_secret_") ? {} : {authorization:"Bearer " + SUPABASE_SERVICE_KEY}),
            Prefer:"return=minimal"
          },
          signal:AbortSignal.timeout(12000)
        });
        if (!response.ok) throw Object.assign(new Error("Could not remove the linked CastDoo profile."),{status:502});
      }

      await getAuth().deleteUser(uid).catch(error => {
        if (error?.code !== "auth/user-not-found") throw error;
      });
      return send(res,200,{deleted:true});
    } catch(error) {
      console.error("account_deletion_failed", error?.message || error);
      return send(res,error.status||500,{error:error.status ? error.message : "Account deletion could not be completed. Please try again."});
    }
  }

  if (url.pathname.startsWith("/api/user-safety/")) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res,401,{error:"Sign in to use safety controls."});
      const d = await database();
      if (url.pathname === "/api/user-safety/report" && req.method === "POST") {
        const input = await body(req);
        const targetProfileId = String(input.targetProfileId || "").trim().slice(0,128);
        const targetName = String(input.targetName || "CastDoo user").trim().slice(0,80);
        const reason = String(input.reason || "").trim().slice(0,80);
        const details = String(input.details || "").trim().slice(0,1000);
        const source = String(input.source || "app").trim().slice(0,40);
        if (!targetProfileId || targetProfileId === identity.id) return send(res,400,{error:"Choose another user to report."});
        if (!reason) return send(res,400,{error:"Choose a report reason."});
        const since = new Date(Date.now() - 24 * 60 * 60 * 1000);
        const recent = await d.collection("support_reports").countDocuments({uid:identity.id,category:"user_safety",createdAt:{$gte:since}});
        if (recent >= 10) return send(res,429,{error:"Daily report limit reached. Please try again later."});
        const report = {
          reportId:crypto.randomUUID(),uid:identity.id,authProvider:identity.provider,
          category:"user_safety",reportType:"user_report",targetProfileId,targetName,source,reason,
          description:details || reason,status:"open",createdAt:new Date()
        };
        await d.collection("support_reports").insertOne(report);
        await d.collection("admin_events").insertOne({type:"user_safety.report_created",uid:identity.id,targetProfileId,createdAt:report.createdAt});
        return send(res,201,{submitted:true,message:"Report submitted. Thank you for helping keep CastDoo safe."});
      }
      if (url.pathname === "/api/user-safety/block" && req.method === "POST") {
        const input = await body(req);
        const targetProfileId = String(input.targetProfileId || "").trim().slice(0,128);
        const targetName = String(input.targetName || "CastDoo user").trim().slice(0,80);
        if (!targetProfileId || targetProfileId === identity.id) return send(res,400,{error:"You cannot block your own account."});
        if (input.blocked === false) {
          await d.collection("user_blocks").deleteOne({actorId:identity.id,targetProfileId});
          return send(res,200,{blocked:false,message:"User unblocked."});
        }
        await d.collection("user_blocks").updateOne(
          {actorId:identity.id,targetProfileId},
          {$set:{actorId:identity.id,authProvider:identity.provider,targetProfileId,targetName,updatedAt:new Date()},$setOnInsert:{createdAt:new Date()}},
          {upsert:true}
        );
        await d.collection("admin_events").insertOne({type:"user_safety.user_blocked",uid:identity.id,targetProfileId,createdAt:new Date()});
        return send(res,200,{blocked:true,message:"User blocked."});
      }
      if (url.pathname === "/api/user-safety/blocks" && req.method === "GET") {
        const blocks = await d.collection("user_blocks").find({actorId:identity.id}).sort({createdAt:-1}).limit(200).toArray();
        return send(res,200,{blocks:blocks.map(({_id,actorId,...item})=>item)});
      }
      return send(res,404,{error:"Safety endpoint not found."});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"User safety request failed."}); }
  }

  if (req.method === "POST" && url.pathname === "/api/admin/unpair") {
    try {
      const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
      if (!match) return send(res,401,{error:"Admin device token required"});
      const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
      const d = await database();
      const result = await d.collection("admin_devices").updateOne({tokenHash,revokedAt:null},{$set:{revokedAt:new Date()}});
      return send(res,result.modifiedCount ? 200 : 404,{revoked:Boolean(result.modifiedCount)});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Device unpair failed"}); }
  }
  if (req.method === "POST" && url.pathname === "/api/infra/telemetry") {
    try {
      const identity = await firebaseUser(req).catch(() => null);
      if (!identity?.uid) return send(res,401,{error:"Sign in required"});
      const input = await body(req);
      const integer = (value,max=1000000000) => Number.isSafeInteger(Number(value)) && Number(value)>=0 && Number(value)<=max ? Number(value) : null;
      const activeRooms=integer(input.activeRooms,1000000);
      const roomPollCount=integer(input.roomPollCount,100000000);
      const pollWindowSeconds=integer(input.pollWindowSeconds,3600);
      const requestCount=integer(input.requestCount,100000000);
      const errorCount=integer(input.errorCount,100000000);
      const streamBytes=integer(input.streamBytes,Number.MAX_SAFE_INTEGER);
      if([activeRooms,roomPollCount,pollWindowSeconds,requestCount,errorCount,streamBytes].some(value=>value===null)||pollWindowSeconds<1||errorCount>requestCount) {
        return send(res,400,{error:"Invalid telemetry batch"});
      }
      const latencyP50=input.latencyP50Ms==null?null:integer(input.latencyP50Ms,600000);
      const latencyP95=input.latencyP95Ms==null?null:integer(input.latencyP95Ms,600000);
      if((input.latencyP50Ms!=null&&latencyP50===null)||(input.latencyP95Ms!=null&&latencyP95===null)) return send(res,400,{error:"Invalid latency values"});
      await supabaseRest("castdoo_infra_telemetry_batches",{
        method:"POST",headers:{Prefer:"return=minimal"},
        body:JSON.stringify({
          source:"android",actor_id:identity.uid,identity_provider:"firebase",
          app_version:String(input.appVersion||"").slice(0,40)||null,
          provider:String(input.provider||"").slice(0,40)||null,
          server_id:String(input.serverId||"").slice(0,120)||null,
          active_rooms:activeRooms,room_poll_count:roomPollCount,poll_window_seconds:pollWindowSeconds,
          request_count:requestCount,error_count:errorCount,latency_p50_ms:latencyP50,
          latency_p95_ms:latencyP95,stream_bytes:streamBytes,
          metadata:input.metadata&&typeof input.metadata==="object"&&!Array.isArray(input.metadata)?input.metadata:{}
        })
      });
      return send(res,202,{accepted:true});
    } catch(error) {
      return send(res,error.status||500,{error:error.status?error.message:"Telemetry ingestion failed"});
    }
  }

  if(req.method==="POST"&&url.pathname==="/api/infra/server-telemetry"){
    const supplied=String(req.headers.authorization||"").replace(/^Bearer\s+/i,"");
    const expected=Buffer.from(ADMIN_CONTROL_TOKEN),actual=Buffer.from(supplied);
    if(!ADMIN_CONTROL_TOKEN||expected.length!==actual.length||!crypto.timingSafeEqual(expected,actual))return send(res,401,{error:"Internal telemetry authorization required"});
    try{
      const input=await body(req);
      const integer=(value,max=1000000000)=>Number.isSafeInteger(Number(value))&&Number(value)>=0&&Number(value)<=max?Number(value):null;
      const requestCount=integer(input.requestCount,100000000);
      const errorCount=integer(input.errorCount,100000000);
      const activeRooms=integer(input.activeRooms,1000000);
      const pollWindowSeconds=integer(input.pollWindowSeconds,3600);
      const streamBytes=integer(input.streamBytes,Number.MAX_SAFE_INTEGER);
      if([requestCount,errorCount,activeRooms,pollWindowSeconds,streamBytes].some(value=>value===null)||pollWindowSeconds<1||errorCount>requestCount)return send(res,400,{error:"Invalid server telemetry batch"});
      const serverId=String(input.serverId||"").slice(0,120);
      const provider=String(input.provider||"").slice(0,40);
      if(!serverId||!["render","cloudflare"].includes(provider))return send(res,400,{error:"A valid server ID and provider are required"});
      const p50=input.latencyP50Ms==null?null:integer(input.latencyP50Ms,600000);
      const p95=input.latencyP95Ms==null?null:integer(input.latencyP95Ms,600000);
      if((input.latencyP50Ms!=null&&p50===null)||(input.latencyP95Ms!=null&&p95===null))return send(res,400,{error:"Invalid latency values"});
      await supabaseRest("castdoo_infra_telemetry_batches",{method:"POST",headers:{Prefer:"return=minimal"},body:JSON.stringify({
        source:"server",identity_provider:"internal",provider,server_id:serverId,
        active_rooms:activeRooms,room_poll_count:integer(input.roomPollCount,100000000)||0,
        poll_window_seconds:pollWindowSeconds,request_count:requestCount,error_count:errorCount,
        latency_p50_ms:p50,latency_p95_ms:p95,stream_bytes:streamBytes,
        metadata:input.metadata&&typeof input.metadata==="object"&&!Array.isArray(input.metadata)?input.metadata:{}
      })});
      return send(res,202,{accepted:true,serverId});
    }catch(error){return send(res,error.status||500,{error:error.message||"Server telemetry ingestion failed"});}
  }
  if(req.method==="POST"&&url.pathname==="/api/infra/events"){
    const supplied=String(req.headers.authorization||"").replace(/^Bearer\s+/i,"");
    const expected=Buffer.from(ADMIN_CONTROL_TOKEN),actual=Buffer.from(supplied);
    if(!ADMIN_CONTROL_TOKEN||expected.length!==actual.length||!crypto.timingSafeEqual(expected,actual))return send(res,401,{error:"Internal event authorization required"});
    try{
      const input=await body(req);
      const allowed=new Set(["party.room_created","party.member_joined","party.member_left","party.room_stopped","party.room_deleted","call.started","call.ended","call.signal","chat.message","auth.token_issued"]);
      const type=String(input.type||"");
      if(!allowed.has(type))return send(res,400,{error:"Unsupported event type"});
      const d=await database();
      await d.collection("admin_events").insertOne({
        type,serverId:String(input.serverId||"").slice(0,80)||"unknown",
        provider:String(input.provider||"").slice(0,30)||"unknown",
        roomId:String(input.roomId||"").slice(0,16)||null,
        createdAt:new Date(),source:"party-server"
      });
      return send(res,202,{accepted:true});
    }catch(error){return send(res,error.status||500,{error:error.message||"Event ingestion failed"});}
  }
  if (!url.pathname.startsWith("/api/")) return send(res,404,{error:"Not found"});
  if (!(await authorized(req))) return send(res,401,{error:"Admin account not authorized"});
  const requiredPermission=requiredAdminPermission(req,url.pathname);
  if(!hasAdminPermission(req,requiredPermission)) return send(res,403,{error:"Permission denied",requiredPermission,role:req.adminRole||"viewer"});

  const testingAnalyticsProxy = async (path, res) => {
    const key = String(process.env.CASTDOO_TESTING_ADMIN_KEY || PAIRING_CODE || "").trim();
    if (!key) return send(res,503,{error:"Beta testing analytics is not connected to the admin service"});
    try {
      const response = await fetch("https://castdoo-testing-analytics.mranit66.workers.dev" + path, {
        method: "GET",
        headers: { "X-CastDoo-Admin-Key": key, "Accept": "application/json" },
        signal: AbortSignal.timeout(12000)
      });
      const raw = await response.text();
      let data;
      try { data = JSON.parse(raw); } catch { data = { error: "Testing analytics returned an invalid response" }; }
      if (!response.ok) return send(res,response.status,{error:data.error || "Testing analytics request failed"});
      return send(res,200,data);
    } catch(error) {
      console.error("testing_analytics_proxy_failed",String(error?.message || error).slice(0,160));
      return send(res,502,{error:"Testing analytics service is temporarily unavailable"});
    }
  };
  if(req.method==="GET" && url.pathname==="/api/admin/testing/overview") return testingAnalyticsProxy("/admin/overview?days=20",res);
  if(req.method==="GET" && url.pathname==="/api/admin/testing/users") return testingAnalyticsProxy("/admin/users?days=20",res);
  const testingUserMatch=url.pathname.match(/^\/api\/admin\/testing\/users\/([^/]+)$/);
  if(req.method==="GET" && testingUserMatch) return testingAnalyticsProxy("/admin/users/"+encodeURIComponent(decodeURIComponent(testingUserMatch[1])),res);

  // Infrastructure control-plane data lives in Supabase, not MongoDB.
  if (url.pathname.startsWith("/api/admin/infrastructure/")) {
    try {
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/servers") {
        const servers = await supabaseRest("castdoo_infra_servers?select=*&order=provider.asc,name.asc");
        return send(res,200,{servers});
      }
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/config") {
        const rows = await supabaseRest("castdoo_party_routing_config?select=*&id=eq.1");
        return send(res,200,{config:rows?.[0] || null,appliedToPartyWorkers:true,note:"Live room-admission policy is enforced by all Render Party nodes and both Cloudflare Party Workers."});
      }
      if (req.method === "PUT" && url.pathname === "/api/admin/infrastructure/config") {
        const input = await body(req);
        const values = [Number(input.render_weight),Number(input.cloudflare_1_weight),Number(input.cloudflare_2_weight)];
        if (values.some(v=>!Number.isFinite(v)||v<0||v>100) || Math.abs(values.reduce((a,b)=>a+b,0)-100)>0.001) return send(res,400,{error:"Traffic weights must be valid percentages that total exactly 100."});
        const currentConfigRows = await supabaseRest("castdoo_party_routing_config?select=creation_paused,auto_mode&id=eq.1");
        const currentConfig = currentConfigRows?.[0] || {};
        const paused = typeof input.creation_paused === "boolean" ? input.creation_paused : Boolean(currentConfig.creation_paused);
        const autoMode = typeof input.auto_mode === "boolean" ? input.auto_mode : Boolean(currentConfig.auto_mode);
        const partyRows = (await supabaseRest("castdoo_infra_servers?select=id,provider,account_slot,role,weight&role=eq.party-rooms")) || [];
        const groups = [
          {provider:"render",accountSlot:null,target:values[0]},
          {provider:"cloudflare",accountSlot:"cloudflare-account-1",target:values[1]},
          {provider:"cloudflare",accountSlot:"cloudflare-account-2",target:values[2]}
        ];
        for (const group of groups) {
          const members = partyRows.filter(row=>row.provider===group.provider && (!group.accountSlot || row.account_slot===group.accountSlot));
          if (!members.length && group.target > 0) return send(res,400,{error:"Cannot allocate traffic to a provider with no registered Party servers."});
          const currentTotal = members.reduce((sum,row)=>sum+Math.max(0,Number(row.weight)||0),0);
          let allocated = 0;
          for (let i=0;i<members.length;i++) {
            const row=members[i];
            const share = i===members.length-1
              ? Math.round((group.target-allocated)*100)/100
              : Math.round(((currentTotal>0 ? group.target*(Math.max(0,Number(row.weight)||0)/currentTotal) : group.target/members.length))*100)/100;
            allocated += share;
            await supabaseRest("castdoo_infra_servers?id=eq."+encodeURIComponent(row.id),{
              method:"PATCH",headers:{Prefer:"return=minimal"},body:JSON.stringify({weight:share,updated_at:new Date().toISOString()})
            });
          }
        }
        const rows = await supabaseRest("castdoo_party_routing_config?on_conflict=id",{
          method:"POST",headers:{Prefer:"resolution=merge-duplicates,return=representation"},
          body:JSON.stringify({id:1,render_weight:values[0],cloudflare_1_weight:values[1],cloudflare_2_weight:values[2],creation_paused:paused,auto_mode:autoMode,updated_by:"admin",updated_at:new Date().toISOString()})
        });
        await supabaseRest("castdoo_infra_audit_logs",{method:"POST",headers:{Prefer:"return=minimal"},body:JSON.stringify({action:"party.routing_config.updated",target_id:"party-routing",details:{render:values[0],cloudflare1:values[1],cloudflare2:values[2],creationPaused:paused,autoMode,allocationMode:"global-per-server"}})});
        publicPartyControlCache = null;
        return send(res,200,{config:rows?.[0] || null,appliedToPartyWorkers:true,note:"Global traffic shares updated. The Main APK now selects servers using these per-server percentages."});
      }
      const serverMatch=url.pathname.match(/^\/api\/admin\/infrastructure\/servers\/([a-zA-Z0-9_-]+)$/);
      if (serverMatch && req.method === "PATCH") {
        const input=await body(req);
        const patch={updated_at:new Date().toISOString()};
        for (const key of ["enabled","paused","drain"]) if (typeof input[key]==="boolean") patch[key]=input[key];
        if (input.name!==undefined) patch.name=String(input.name).trim().slice(0,80);
        if (input.endpoint!==undefined) {
          const endpoint=String(input.endpoint);
          if (!endpoint.startsWith("https://")) return send(res,400,{error:"Server endpoint must use HTTPS."});
          patch.endpoint=endpoint.slice(0,500);
        }
        let updatedServer = null;
        if (input.weight!==undefined) {
          const weight=Number(input.weight);
          if (!Number.isFinite(weight)||weight<0||weight>100) return send(res,400,{error:"Global traffic share must be between 0 and 100."});
          if (serverMatch[1] === "render-admin-api") return send(res,400,{error:"The Admin API is not a Party traffic node."});
          const partyRows=(await supabaseRest("castdoo_infra_servers?select=id,provider,account_slot,role,weight&role=eq.party-rooms"))||[];
          const target=partyRows.find(row=>row.id===serverMatch[1]);
          if(!target||target.role!=="party-rooms")return send(res,404,{error:"Only Party room servers can receive room-routing weights."});
          const others=partyRows.filter(row=>row.id!==target.id);
          const remaining=Math.max(0,100-weight);
          if(!others.length && remaining>0)return send(res,400,{error:"No other Party nodes are available to receive the remaining share."});
          const otherTotal=others.reduce((sum,row)=>sum+Math.max(0,Number(row.weight)||0),0);
          let allocated=0;
          const otherUpdates=others.map((row,index)=>{
            const share=index===others.length-1
              ? Math.round((remaining-allocated)*100)/100
              : Math.round(((otherTotal>0 ? remaining*(Math.max(0,Number(row.weight)||0)/otherTotal) : remaining/others.length))*100)/100;
            allocated+=share;
            return {id:row.id,weight:share};
          });
          const [targetRows] = await Promise.all([
            supabaseRest("castdoo_infra_servers?id=eq."+encodeURIComponent(target.id),{method:"PATCH",headers:{Prefer:"return=representation"},body:JSON.stringify({...patch,weight})}),
            ...otherUpdates.map(row=>supabaseRest("castdoo_infra_servers?id=eq."+encodeURIComponent(row.id),{method:"PATCH",headers:{Prefer:"return=minimal"},body:JSON.stringify({weight:row.weight,updated_at:new Date().toISOString()})}))
          ]);
          updatedServer=targetRows?.[0]||null;
          const updatedWeights=partyRows.map(row=>{
            const nextWeight=row.id===target.id ? weight : (otherUpdates.find(item=>item.id===row.id)?.weight ?? (Number(row.weight)||0));
            return {...row,weight:nextWeight};
          });
          const totals=updatedWeights.reduce((acc,row)=>{
            const value=Math.max(0,Number(row.weight)||0);
            if(row.provider==="render")acc.render_weight+=value;
            else if(row.provider==="cloudflare"&&row.account_slot==="cloudflare-account-1")acc.cloudflare_1_weight+=value;
            else if(row.provider==="cloudflare"&&row.account_slot==="cloudflare-account-2")acc.cloudflare_2_weight+=value;
            return acc;
          },{render_weight:0,cloudflare_1_weight:0,cloudflare_2_weight:0});
          const currentConfigRows=await supabaseRest("castdoo_party_routing_config?select=creation_paused,auto_mode&id=eq.1");
          const currentConfig=currentConfigRows?.[0]||{};
          await supabaseRest("castdoo_party_routing_config?on_conflict=id",{
            method:"POST",headers:{Prefer:"resolution=merge-duplicates,return=minimal"},
            body:JSON.stringify({id:1,...totals,creation_paused:Boolean(currentConfig.creation_paused),auto_mode:Boolean(currentConfig.auto_mode),updated_by:"admin",updated_at:new Date().toISOString()})
          });
        } else {
          const rows=await supabaseRest("castdoo_infra_servers?id=eq."+encodeURIComponent(serverMatch[1]),{method:"PATCH",headers:{Prefer:"return=representation"},body:JSON.stringify(patch)});
          updatedServer=rows?.[0]||null;
        }
        if(!updatedServer)return send(res,404,{error:"Server not found."});
        await supabaseRest("castdoo_infra_audit_logs",{method:"POST",headers:{Prefer:"return=minimal"},body:JSON.stringify({action:"infrastructure.server.updated",target_id:serverMatch[1],details:{...patch,globalTrafficShare:updatedServer.weight}})});
        publicPartyControlCache = null;
        return send(res,200,{server:updatedServer,appliedToRoomAdmission:true,appliedToProvider:false,note:"Global server share is live in Main APK routing. New room admission is enforced on this node; existing rooms stay active."});
      }
      const serverDataDeleteMatch=url.pathname.match(/^\/api\/admin\/infrastructure\/servers\/([a-zA-Z0-9_-]+)\/data$/);
      if(req.method==="DELETE"&&serverDataDeleteMatch){
        const serverId=serverDataDeleteMatch[1];
        await Promise.all([
          supabaseRest("castdoo_infra_metric_samples?server_id=eq."+encodeURIComponent(serverId),{method:"DELETE",headers:{Prefer:"return=minimal"}}),
          supabaseRest("castdoo_infra_telemetry_batches?server_id=eq."+encodeURIComponent(serverId),{method:"DELETE",headers:{Prefer:"return=minimal"}})
        ]);
        const archives=await supabaseRest("castdoo_infra_daily_archives?select=archive_date,metric_rows,telemetry_rows&limit=120");
        let archivesUpdated=0;
        for(const archive of archives||[]){
          const metrics=Array.isArray(archive.metric_rows)?archive.metric_rows:[];
          const telemetry=Array.isArray(archive.telemetry_rows)?archive.telemetry_rows:[];
          const filteredMetrics=metrics.filter(row=>String(row.server_id||row.serverId||"")!==serverId);
          const filteredTelemetry=telemetry.filter(row=>String(row.server_id||row.serverId||"")!==serverId);
          if(filteredMetrics.length!==metrics.length||filteredTelemetry.length!==telemetry.length){
            await supabaseRest("castdoo_infra_daily_archives?archive_date=eq."+encodeURIComponent(archive.archive_date),{
              method:"PATCH",headers:{Prefer:"return=minimal"},body:JSON.stringify({
                metric_rows:filteredMetrics,telemetry_rows:filteredTelemetry,
                metric_count:filteredMetrics.length,telemetry_count:filteredTelemetry.length,
                generated_at:new Date().toISOString(),checksum_md5:null
              })
            });
            archivesUpdated++;
          }
        }
        await supabaseRest("castdoo_infra_audit_logs",{method:"POST",headers:{Prefer:"return=minimal"},body:JSON.stringify({action:"infrastructure.server_data_deleted",target_id:serverId,details:{source:"admin-app",archivesUpdated}})});
        return send(res,200,{deleted:true,serverId,archivesUpdated,message:"Saved live and archived telemetry for this server was deleted. The live server was not stopped."});
      }
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/archives") {
        const archives = await supabaseRest("castdoo_infra_daily_archives?select=archive_date,generated_at,metric_count,telemetry_count,checksum_md5&order=archive_date.desc&limit=90");
        return send(res,200,{archives:archives||[]});
      }
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/export") {
        const requestedDate = String(url.searchParams.get("date") || "");
        const serverId = String(url.searchParams.get("serverId") || "");
        const todayIst = new Date(Date.now() + 19800000).toISOString().slice(0,10);
        const archiveDate = requestedDate || todayIst;
        if (!/^\\d{4}-\\d{2}-\\d{2}$/.test(archiveDate)) return send(res,400,{error:"Use date=YYYY-MM-DD."});
        let metricRows = [];
        let telemetryRows = [];
        if (archiveDate < todayIst) {
          const archives = await supabaseRest("castdoo_infra_daily_archives?select=archive_date,metric_rows,telemetry_rows,checksum_md5&archive_date=eq." + archiveDate);
          const archive = archives?.[0];
          if (!archive) return send(res,404,{error:"No archived infrastructure report exists for this date."});
          metricRows = Array.isArray(archive.metric_rows) ? archive.metric_rows : [];
          telemetryRows = Array.isArray(archive.telemetry_rows) ? archive.telemetry_rows : [];
        } else {
          const start = new Date(Date.parse(archiveDate + "T00:00:00+05:30")).toISOString();
          const end = new Date(Date.parse(archiveDate + "T00:00:00+05:30") + 86400000).toISOString();
          const metricParams = new URLSearchParams({select:"*",order:"captured_at.asc",limit:"20000"});
          metricParams.append("captured_at","gte."+start);
          metricParams.append("captured_at","lt."+end);
          const telemetryParams = new URLSearchParams({select:"*",order:"created_at.asc",limit:"20000"});
          telemetryParams.append("created_at","gte."+start);
          telemetryParams.append("created_at","lt."+end);
          metricRows = await supabaseRest("castdoo_infra_metric_samples?" + metricParams.toString());
          telemetryRows = await supabaseRest("castdoo_infra_telemetry_batches?" + telemetryParams.toString());
        }
        if (serverId) {
          metricRows = metricRows.filter(row=>String(row.server_id||"")===serverId);
          telemetryRows = telemetryRows.filter(row=>String(row.server_id||"")===serverId);
        }
        const columns = ["source","server_id","provider","account_slot","timestamp","cpu_percent","cpu_time_p50_us","cpu_time_p99_us","memory_used_bytes","memory_limit_bytes","memory_percent","disk_used_bytes","disk_capacity_bytes","disk_percent","requests","errors","latency_p50_ms","latency_p95_ms","network_in_bytes","network_out_bytes","active_rooms","connected_members","room_poll_count","poll_window_seconds","stream_bytes","app_version"];
        const exportRows = [
          ...metricRows.map(row=>({
            source:"provider",server_id:row.server_id,provider:row.provider,account_slot:row.account_slot,timestamp:row.captured_at,
            cpu_percent:row.cpu_percent,cpu_time_p50_us:row.cpu_time_p50_us,cpu_time_p99_us:row.cpu_time_p99_us,
            memory_used_bytes:row.memory_used_bytes,memory_limit_bytes:row.memory_limit_bytes,memory_percent:row.memory_percent,
            disk_used_bytes:row.disk_used_bytes,disk_capacity_bytes:row.disk_capacity_bytes,disk_percent:row.disk_percent,
            requests:row.requests,errors:row.errors,latency_p50_ms:row.latency_p50_ms,latency_p95_ms:row.latency_p95_ms,
            network_in_bytes:row.network_in_bytes,network_out_bytes:row.network_out_bytes,active_rooms:row.active_rooms,connected_members:row.connected_members
          })),
          ...telemetryRows.map(row=>({
            source:"app-telemetry",server_id:row.server_id,provider:row.provider,account_slot:"",timestamp:row.created_at,
            active_rooms:row.active_rooms,room_poll_count:row.room_poll_count,poll_window_seconds:row.poll_window_seconds,
            requests:row.request_count,errors:row.error_count,latency_p50_ms:row.latency_p50_ms,latency_p95_ms:row.latency_p95_ms,
            stream_bytes:row.stream_bytes,app_version:row.app_version
          }))
        ].sort((a,b)=>Date.parse(a.timestamp||0)-Date.parse(b.timestamp||0));
        const escapeCsv = value => {
          if (value === null || value === undefined) return "";
          const textValue = String(value);
          return /[",\r\n]/.test(textValue) ? '"' + textValue.replace(/"/g,'""') + '"' : textValue;
        };
        const csvRows = exportRows.length
          ? exportRows.map(row=>columns.map(column=>escapeCsv(row[column])).join(","))
          : ["NO_DATA,,,,,,,,,,,,,,,,,,,,,,,,,"];
        const csv = "\uFEFF" + [columns.join(","),...csvRows].join("\r\n") + "\r\n";
        const suffix = serverId ? "-" + serverId : "-all-servers";
        res.writeHead(200,{
          "content-type":"text/csv; charset=utf-8",
          "content-disposition":'attachment; filename="castdoo-infra-'+archiveDate+suffix+'.csv"',
          "content-length":Buffer.byteLength(csv,"utf8"),
          "cache-control":"no-store"
        });
        res.end(csv);
        return;
      }
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/metrics") {
        const since = new Date(Date.now() - 5 * 60 * 1000).toISOString();
        const telemetryParams = new URLSearchParams({
          select:"provider,server_id,active_rooms,room_poll_count,poll_window_seconds,request_count,error_count,latency_p50_ms,latency_p95_ms,stream_bytes,created_at",
          created_at:"gte." + since,order:"created_at.desc",limit:"2000"
        });
        const todayIst = new Date(Date.now() + 19800000).toISOString().slice(0,10);
        const dayStartIst = new Date(Date.parse(todayIst + "T00:00:00+05:30")).toISOString();
        const utcNow = new Date();
        const dayStartUtc = new Date(Date.UTC(utcNow.getUTCFullYear(),utcNow.getUTCMonth(),utcNow.getUTCDate())).toISOString();
        const dailyQueryStart = dayStartIst < dayStartUtc ? dayStartIst : dayStartUtc;
        const dailyParams = new URLSearchParams({select:"server_id,provider,requests,errors,metadata,captured_at",order:"captured_at.asc",limit:"20000"});
        dailyParams.append("captured_at","gte." + dailyQueryStart);
        const dailyTelemetryParams = new URLSearchParams({select:"server_id,provider,request_count,error_count,created_at",order:"created_at.asc",limit:"20000"});
        dailyTelemetryParams.append("created_at","gte." + dailyQueryStart);
        const [rows,servers,dailySamples,dailyTelemetry] = await Promise.all([
          supabaseRest("castdoo_infra_telemetry_batches?" + telemetryParams.toString()),
          supabaseRest("castdoo_infra_servers?select=*&order=provider.asc,name.asc"),
          supabaseRest("castdoo_infra_metric_samples?" + dailyParams.toString()),
          supabaseRest("castdoo_infra_telemetry_batches?" + dailyTelemetryParams.toString())
        ]);
        const collection = await collectProviderMetrics(servers || []).catch(() => ({status:{render:"collector error",cloudflare1:"collector error",cloudflare2:"collector error",cloudflare3:"collector error"},sampleCount:0}));
        const range = String(url.searchParams.get("range") || "24h");
        const rangeMs = ({ "1h":3600000, "24h":86400000, "7d":604800000, "30d":2592000000 })[range] || 86400000;
        const historySince = new Date(Date.now() - rangeMs).toISOString();
        const bucketSeconds = range === "1h" ? 30 : range === "24h" ? 120 : range === "7d" ? 900 : 3600;
        const history = await supabaseRest("rpc/castdoo_infra_metric_history",{
          method:"POST",headers:{"content-type":"application/json"},
          body:JSON.stringify({p_since:historySince,p_until:new Date().toISOString(),p_bucket_seconds:bucketSeconds})
        });
        const sum = key => (rows||[]).reduce((total,row)=>total + Math.max(0,Number(row[key])||0),0);
        const requests=sum("request_count"), errors=sum("error_count"), polls=sum("room_poll_count");
        const pollSeconds=(rows||[]).reduce((total,row)=>total+Math.max(0,Number(row.poll_window_seconds)||0),0);
        const latestRooms=new Map();
        for (const row of rows||[]) {
          const key=String(row.server_id||row.provider||"unknown");
          if (!latestRooms.has(key) && row.active_rooms !== null && row.active_rooms !== undefined) latestRooms.set(key,Math.max(0,Number(row.active_rooms)||0));
        }
        const p50=(rows||[]).filter(row=>row.latency_p50_ms!==null&&row.latency_p50_ms!==undefined).map(row=>Number(row.latency_p50_ms)).filter(value=>Number.isFinite(value)&&value>=0);
        const p95=(rows||[]).filter(row=>row.latency_p95_ms!==null&&row.latency_p95_ms!==undefined).map(row=>Number(row.latency_p95_ms)).filter(value=>Number.isFinite(value)&&value>=0);
        const grouped=new Map();
        for (const row of rows||[]) {
          const name=String(row.provider||"unknown");
          const item=grouped.get(name)||{provider:name,requests:0,errors:0,latencyP95Ms:-1};
          item.requests+=Math.max(0,Number(row.request_count)||0);
          item.errors+=Math.max(0,Number(row.error_count)||0);
          const latency=Number(row.latency_p95_ms);
          if(Number.isFinite(latency)&&latency>=0)item.latencyP95Ms=Math.max(item.latencyP95Ms,latency);
          grouped.set(name,item);
        }
        const dailyByServer = new Map();
        for (const sample of dailySamples || []) {
          const sampleStart = sample.provider === "cloudflare" ? dayStartUtc : dayStartIst;
          if (Date.parse(sample.captured_at || 0) < Date.parse(sampleStart)) continue;
          const meta = sample.metadata || {};
          if (meta.requestsReported === false || sample.requests === null || sample.requests === undefined) continue;
          const key = String(sample.server_id || "");
          const current = dailyByServer.get(key) || { requests:0, errors:0, samples:0 };
          current.requests += Math.max(0, Number(sample.requests) || 0);
          if (meta.errorsReported !== false) current.errors += Math.max(0, Number(sample.errors) || 0);
          current.samples += 1;
          dailyByServer.set(key, current);
        }
        const dailyTelemetryByServer = new Map();
        for (const row of dailyTelemetry || []) {
          const rowStart = row.provider === "cloudflare" ? dayStartUtc : dayStartIst;
          if (Date.parse(row.created_at || 0) < Date.parse(rowStart)) continue;
          const key=String(row.server_id||"");
          if(!key)continue;
          const current=dailyTelemetryByServer.get(key)||{requests:0,errors:0,samples:0};
          current.requests+=Math.max(0,Number(row.request_count)||0);
          current.errors+=Math.max(0,Number(row.error_count)||0);
          current.samples+=1;
          dailyTelemetryByServer.set(key,current);
        }
        const dailyCombinedByServer = new Map(dailyByServer);
        for (const [key, telemetry] of dailyTelemetryByServer) {
          const provider=dailyCombinedByServer.get(key);
          dailyCombinedByServer.set(key,provider?{
            requests:Math.max(provider.requests,telemetry.requests),
            errors:Math.max(provider.errors,telemetry.errors),
            samples:provider.samples+telemetry.samples
          }:telemetry);
        }
        const cloudflareDailyUsage = await collectCloudflareDailyUsage(servers||[],dayStartUtc,new Date().toISOString());
        for (const [serverId,usage] of cloudflareDailyUsage) {
          const current = dailyCombinedByServer.get(serverId) || {requests:0,errors:0,samples:0};
          dailyCombinedByServer.set(serverId,{
            requests:Math.max(current.requests,usage.requests),
            errors:Math.max(current.errors,usage.errors),
            samples:Math.max(current.samples,1)
          });
        }
        const unassignedDailyTelemetry=(dailyTelemetry||[]).filter(row=>!String(row.server_id||"") && Date.parse(row.created_at||0)>=Date.parse(row.provider==="cloudflare"?dayStartUtc:dayStartIst));
        const unassignedRequests=unassignedDailyTelemetry.reduce((sum,row)=>sum+Math.max(0,Number(row.request_count)||0),0);
        const unassignedErrors=unassignedDailyTelemetry.reduce((sum,row)=>sum+Math.max(0,Number(row.error_count)||0),0);
        const dailyTotal=[...dailyCombinedByServer.values()].reduce((acc,item)=>({
          requests:acc.requests+item.requests,errors:acc.errors+item.errors
        }),{requests:unassignedRequests,errors:unassignedErrors});
        const serverMetrics=(servers||[]).map(server=>{
          const daily = dailyCombinedByServer.get(String(server.id)) || null;
          const providerSamples=(history||[]).filter(sample=>sample.server_id===server.id);
          const serverTelemetry=(dailyTelemetry||[]).filter(row=>row.server_id===server.id).map(row=>({
            ...row,captured_at:row.created_at,requests:row.request_count,errors:row.error_count,
            metadata:{...(row.metadata||{}),requestsReported:true,errorsReported:true}
          }));
          const samples=[...providerSamples,...serverTelemetry].sort((a,b)=>new Date(a.captured_at)-new Date(b.captured_at));
          let latest=samples.length ? {...samples[samples.length-1]} : null;
          if(latest) {
            const metricFields=["cpu_percent","cpu_time_p50_us","cpu_time_p99_us","memory_used_bytes","memory_limit_bytes","memory_percent","disk_used_bytes","disk_capacity_bytes","disk_percent","requests","errors","latency_p50_ms","latency_p95_ms","network_in_bytes","network_out_bytes","active_rooms","connected_members"];
            const mergedMetadata={...(latest.metadata||{})};
            for(const field of metricFields) {
              const source=[...samples].reverse().find(sample=>sample[field]!==null && sample[field]!==undefined);
              if(source) {
                latest[field]=source[field];
                latest[field+"_captured_at"]=source.captured_at;
                if(field==="cpu_percent"||field==="cpu_time_p99_us")mergedMetadata.cpuReported=true;
                if(field==="memory_percent"||field==="memory_used_bytes")mergedMetadata.memoryReported=true;
                if(field==="requests")mergedMetadata.requestsReported=source.metadata?.requestsReported!==false;
                if(field==="errors")mergedMetadata.errorsReported=source.metadata?.errorsReported!==false;
              }
            }
            latest.metadata=mergedMetadata;
          }
          const peak=key=>{
            const values=samples.map(sample=>Number(sample[key])).filter(value=>Number.isFinite(value)&&value>=0);
            return values.length?Math.max(...values):null;
          };
          return {
            ...server,
            dailyRequests:daily?.requests ?? null,
            dailyErrors:daily?.errors ?? null,
            dailyRequestLimit:Number(server.metadata?.requestLimitPerDay)||null,
            dailyRequestStatus:daily?("live"):(server.provider==="cloudflare"?(cloudflareTokenFor(String(server.account_slot||""))?"analytics unavailable":"analytics token missing"):"telemetry pending"),
            dailySamples:daily?.samples ?? 0,
            latest,
            peaks:{
              cpuPercent:peak("cpu_percent"),
              memoryPercent:peak("memory_percent"),
              diskPercent:peak("disk_percent"),
              requests:peak("requests"),
              latencyP95Ms:peak("latency_p95_ms"),
              activeRooms:peak("active_rooms"),
              memoryBytes:peak("memory_used_bytes")
            },
            series:samples
          };
        });
        const currentSamples=serverMetrics.map(server=>server.latest).filter(Boolean);
        const cpuValues=currentSamples.filter(sample=>sample.cpu_percent!==null&&sample.cpu_percent!==undefined).map(sample=>Number(sample.cpu_percent)).filter(value=>Number.isFinite(value)&&value>=0);
        const memoryValues=currentSamples.filter(sample=>sample.memory_percent!==null&&sample.memory_percent!==undefined).map(sample=>Number(sample.memory_percent)).filter(value=>Number.isFinite(value)&&value>=0);
        const diskValues=currentSamples.filter(sample=>sample.disk_percent!==null&&sample.disk_percent!==undefined).map(sample=>Number(sample.disk_percent)).filter(value=>Number.isFinite(value)&&value>=0);
        const activeRoomsFromProviders=currentSamples.filter(sample=>sample.active_rooms!==null&&sample.active_rooms!==undefined).map(sample=>Number(sample.active_rooms)).filter(value=>Number.isFinite(value)&&value>=0);
        const providerRequestValues=currentSamples.filter(sample=>sample.metadata?.requestsReported!==false&&sample.requests!==null&&sample.requests!==undefined).map(sample=>Math.max(0,Number(sample.requests)||0));
        const providerErrorValues=currentSamples.filter(sample=>sample.metadata?.errorsReported!==false&&sample.errors!==null&&sample.errors!==undefined).map(sample=>Math.max(0,Number(sample.errors)||0));
        const providerRequests=providerRequestValues.reduce((a,b)=>a+b,0),providerErrors=providerErrorValues.reduce((a,b)=>a+b,0);
        const hasProviderRequests=providerRequestValues.length>0,hasProviderErrors=providerErrorValues.length>0;
        const p50All=[...p50,...currentSamples.map(sample=>Number(sample.latency_p50_ms)).filter(value=>Number.isFinite(value)&&value>=0)];
        const p95All=[...p95,...currentSamples.map(sample=>Number(sample.latency_p95_ms)).filter(value=>Number.isFinite(value)&&value>=0)];
        const telemetryBytes=rows?.length?sum("stream_bytes"):0;
        const providerNetworkBytes=currentSamples.reduce((total,sample)=>total+Math.max(0,Number(sample.network_in_bytes)||0)+Math.max(0,Number(sample.network_out_bytes)||0),0);
        const requestTotal=hasProviderRequests?providerRequests:(rows?.length?requests:null);
        const dailyLimitByAccount=new Map();
        for(const server of servers||[]){
          if(server.provider!=="cloudflare")continue;
          const slot=String(server.account_slot||server.id);
          const limit=Math.max(0,Number(server.metadata?.requestLimitPerDay)||0);
          if(limit)dailyLimitByAccount.set(slot,Math.max(dailyLimitByAccount.get(slot)||0,limit));
        }
        const dailyApiRequestLimit=[...dailyLimitByAccount.values()].reduce((total,value)=>total+value,0)||null;
        const errorTotal=hasProviderErrors?providerErrors:(rows?.length?errors:null);
        return send(res,200,{
          status:history?.length?"Provider telemetry received": "Waiting for provider metrics",
          generatedAt:Date.now(),sampleCount:rows?.length||0,historySampleCount:history?.length||0,
          collection,providerConnections:collection.status||{},
          historyRange:range,
          metrics:{
            activeRooms:activeRoomsFromProviders.length?activeRoomsFromProviders.reduce((a,b)=>a+b,0):(latestRooms.size?[...latestRooms.values()].reduce((a,b)=>a+b,0):null),
            pollsPerMinute:pollSeconds>0?Math.round(polls/(pollSeconds/60)):null,
            requests5m:requestTotal,errors5m:errorTotal,
            dailyApiRequests:(dailyByServer.size || dailyTelemetry.length)?dailyTotal.requests:null,
            dailyUnassignedRequests:unassignedRequests,
            dailyApiRequestLimit,
            dailyApiErrors:(dailyByServer.size || dailyTelemetry.length)?dailyTotal.errors:null,
            latencyP50Ms:p50All.length?Math.round(p50All.reduce((a,b)=>a+b,0)/p50All.length):-1,
            latencyP95Ms:p95All.length?Math.max(...p95All):-1,
            streamBytes5m:telemetryBytes>0?telemetryBytes:(providerNetworkBytes>0?providerNetworkBytes:null),
            errorRatePercent:requestTotal>0&&errorTotal!==null?Number((errorTotal/requestTotal*100).toFixed(2)):null,
            cpuPercent:cpuValues.length?Number((cpuValues.reduce((a,b)=>a+b,0)/cpuValues.length).toFixed(2)):null,
            ramPercent:memoryValues.length?Math.max(...memoryValues):null,
            storagePercent:diskValues.length?Math.max(...diskValues):null
          },
          providers:[...grouped.values()],
          serverMetrics
        });
      }
      if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/overview") {
        const [servers,configs]=await Promise.all([
          supabaseRest("castdoo_infra_servers?select=*&order=provider.asc,name.asc"),
          supabaseRest("castdoo_party_routing_config?select=*&id=eq.1")
        ]);
        // Never ping live Cloudflare/Render endpoints to render the admin overview.
        // Reachability is intentionally not probed here: a dashboard refresh must not
        // create billable Worker requests on otherwise-idle Party servers.
        const health=(servers||[]).map(server=>({...server,health:"not-probed",httpStatus:null,latencyMs:null,checkedAt:null}));
        return send(res,200,{servers:health,config:configs?.[0]||null,canManage:hasAdminPermission(req,"infra.manage"),metrics:{source:"provider APIs; no active server probes",persisted:false},limitations:["Server reachability is not actively probed to avoid generating Worker requests.","CPU/RAM/storage metrics require provider API credentials and are not yet connected.","Party traffic weights are stored centrally but are not yet applied to live Workers."]});
      }
      return send(res,404,{error:"Infrastructure endpoint not found."});
    } catch(error) {
      console.error("admin_infrastructure_request_failed");
      return send(res,Number(error.status)||500,{error:error.status?error.message:"Infrastructure service unavailable."});
    }
  }
  if (!URI) {
    const defaults={maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}};
    if (req.method==="GET" && url.pathname==="/api/overview") return send(res,200,{announcements:0,events24h:0,config:defaults,storageConfigured:false});
    if (req.method==="GET" && url.pathname==="/api/announcements") return send(res,200,[]);
    if (req.method==="GET" && url.pathname==="/api/config") return send(res,200,defaults);
    return send(res,503,{error:"MongoDB is not connected yet. Add MONGODB_URI in this Render service to enable saving."});
  }
  try {
    const d = await database();

    if (req.method === "GET" && url.pathname === "/api/admin/roles") {
      const [customRoles,assignments]=await Promise.all([
        d.collection("admin_roles").find({active:true}).sort({name:1}).toArray(),
        d.collection("admin_users").find({active:true}).sort({email:1}).toArray()
      ]);
      const builtIn=Object.entries(ROLE_DEFAULTS).map(([name,permissions])=>({name,permissions,builtIn:true}));
      const owner={email:OWNER_ADMIN_EMAIL,role:"owner",active:true,protected:true};
      const users=[owner,...assignments.filter(item=>String(item.email||"").toLowerCase()!==OWNER_ADMIN_EMAIL).map(({_id,email,role,active,createdAt,updatedAt})=>({id:String(_id),email,role,active,createdAt,updatedAt}))];
      return send(res,200,{roles:[...builtIn,...customRoles.map(({_id,...role})=>({...role,builtIn:false}))],
        assignments:users,permissions:ALL_ADMIN_PERMISSIONS,canManage:req.adminRole==="owner",currentEmail:req.adminEmail||OWNER_ADMIN_EMAIL});
    }
    if(req.method==="POST"&&url.pathname==="/api/admin/roles/assignments"){
      if(req.adminRole!=="owner")return send(res,403,{error:"Only the Owner can assign admin roles."});
      const input=await body(req);
      const email=String(input.email||"").trim().toLowerCase();
      const role=String(input.role||"").trim().toLowerCase();
      if(!/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(email))return send(res,400,{error:"Enter a valid email address."});
      const custom=ROLE_DEFAULTS[role]?null:await d.collection("admin_roles").findOne({name:role,active:true});
      if(!ROLE_DEFAULTS[role]&&!custom)return send(res,400,{error:"Choose an existing role."});
      if(email===OWNER_ADMIN_EMAIL&&role!=="owner")return send(res,409,{error:"The primary Owner account cannot be demoted."});
      await d.collection("admin_users").updateOne({email},{$set:{email,role,active:true,updatedAt:new Date(),updatedBy:req.adminEmail||OWNER_ADMIN_EMAIL},$setOnInsert:{createdAt:new Date()}},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"admin_user.role_assigned",email,role,actorEmail:req.adminEmail||OWNER_ADMIN_EMAIL,createdAt:new Date()});
      return send(res,200,{saved:true,email,role});
    }
    const adminAssignmentMatch=url.pathname.match(/^\/api\/admin\/roles\/assignments\/([^/]+)$/);
    if(req.method==="DELETE"&&adminAssignmentMatch){
      if(req.adminRole!=="owner")return send(res,403,{error:"Only the Owner can revoke admin access."});
      const email=decodeURIComponent(adminAssignmentMatch[1]).trim().toLowerCase();
      if(email===OWNER_ADMIN_EMAIL)return send(res,409,{error:"The primary Owner account cannot be revoked."});
      const result=await d.collection("admin_users").updateOne({email,active:true},{$set:{active:false,revokedAt:new Date(),revokedBy:req.adminEmail||OWNER_ADMIN_EMAIL}});
      if(!result.modifiedCount)return send(res,404,{error:"Admin email assignment not found."});
      await d.collection("admin_audit_logs").insertOne({action:"admin_user.access_revoked",email,actorEmail:req.adminEmail||OWNER_ADMIN_EMAIL,createdAt:new Date()});
      return send(res,200,{revoked:true,email});
    }
    if (req.method === "POST" && url.pathname === "/api/admin/roles") {
      if(req.adminRole!=="owner")return send(res,403,{error:"Only the Owner can create roles."});
      const input=await body(req);
      const name=String(input.name||"").trim().toLowerCase().replace(/[^a-z0-9_-]/g,"-").slice(0,32);
      const permissions=Array.isArray(input.permissions)?[...new Set(input.permissions.map(String).filter(value=>ALL_ADMIN_PERMISSIONS.includes(value)))]:[];
      if(!/^[a-z][a-z0-9_-]{1,31}$/.test(name)||ROLE_DEFAULTS[name])return send(res,400,{error:"Choose a unique custom role name"});
      if(!permissions.length)return send(res,400,{error:"Select at least one permission"});
      await d.collection("admin_roles").updateOne({name},{$set:{name,permissions,active:true,updatedAt:new Date()},$setOnInsert:{createdAt:new Date()}},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"admin_role.saved",role:name,permissions,actorEmail:req.adminEmail||OWNER_ADMIN_EMAIL,createdAt:new Date()});
      return send(res,200,{saved:true,name,permissions});
    }
    if(req.method==="GET"&&url.pathname==="/api/admin/actions/summary"){
      const since=istDayStart();
      const [eventRows,auditRows,telemetry,metricRows]=await Promise.all([
        d.collection("admin_events").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:"$type",count:{$sum:1}}},{$sort:{count:-1}}]).toArray(),
        d.collection("admin_audit_logs").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:"$action",count:{$sum:1}}},{$sort:{count:-1}}]).toArray(),
        supabaseRest("castdoo_infra_telemetry_batches?select=provider,server_id,request_count,error_count,latency_p95_ms,active_rooms,created_at&created_at=gte."+encodeURIComponent(since.toISOString())+"&order=created_at.desc&limit=5000"),
        supabaseRest("castdoo_infra_metric_samples?select=provider,server_id,requests,errors,latency_p95_ms,active_rooms,captured_at&captured_at=gte."+encodeURIComponent(since.toISOString())+"&order=captured_at.desc&limit=5000")
      ]);
      const counts=Object.fromEntries(eventRows.map(row=>[String(row._id||"unknown"),row.count]));
      const categoryCount=pattern=>Object.entries(counts).filter(([name])=>pattern.test(name)).reduce((sum,[,count])=>sum+count,0);
      const byServer=new Map();
      const ensure=(id,provider)=>byServer.get(id)||{serverId:id,provider:provider||"unknown",requests:0,errors:0,latencyP95Ms:-1,activeRooms:0,metricRequests:0,telemetryRequests:0,metricErrors:0,telemetryErrors:0,latestAt:0};
      for(const row of metricRows||[]){
        const id=String(row.server_id||("unassigned-"+(row.provider||"unknown")));
        const item=ensure(id,row.provider);
        item.metricRequests+=Math.max(0,Number(row.requests)||0);
        item.metricErrors+=Math.max(0,Number(row.errors)||0);
        item.latencyP95Ms=Math.max(item.latencyP95Ms,Number(row.latency_p95_ms)||-1);
        const at=new Date(row.captured_at||0).getTime();
        if(at>=item.latestAt){item.latestAt=at;item.activeRooms=Math.max(0,Number(row.active_rooms)||0);}
        byServer.set(id,item);
      }
      for(const row of telemetry||[]){
        const id=String(row.server_id||("unassigned-"+(row.provider||"unknown")));
        const item=ensure(id,row.provider);
        item.telemetryRequests+=Math.max(0,Number(row.request_count)||0);
        item.telemetryErrors+=Math.max(0,Number(row.error_count)||0);
        item.latencyP95Ms=Math.max(item.latencyP95Ms,Number(row.latency_p95_ms)||-1);
        const at=new Date(row.created_at||0).getTime();
        if(at>=item.latestAt){item.latestAt=at;item.activeRooms=Math.max(0,Number(row.active_rooms)||0);}
        byServer.set(id,item);
      }
      const serverStats=[...byServer.values()].map(item=>({
        serverId:item.serverId,provider:item.provider,
        requests:Math.max(item.metricRequests,item.telemetryRequests),
        errors:Math.max(item.metricErrors,item.telemetryErrors),
        latencyP95Ms:item.latencyP95Ms,activeRooms:item.activeRooms
      }));
      return send(res,200,{date:since.toISOString().slice(0,10),timezone:"Asia/Kolkata",
        totals:{calls:categoryCount(/call|voice|rtc/i),messages:categoryCount(/message|chat/i),parties:categoryCount(/party|room/i),tokenRequests:categoryCount(/token|auth/i),
          appEvents:eventRows.reduce((sum,row)=>sum+row.count,0),
          apiRequests:serverStats.reduce((sum,row)=>sum+row.requests,0),
          apiErrors:serverStats.reduce((sum,row)=>sum+row.errors,0)},
        eventTypes:eventRows,auditActions:auditRows,serverStats,
        coverage:{calls:eventRows.some(row=>/call|voice|rtc/i.test(String(row._id))),messages:eventRows.some(row=>/message|chat/i.test(String(row._id))),tokens:eventRows.some(row=>/token|auth/i.test(String(row._id))),
          parties:eventRows.some(row=>/party|room/i.test(String(row._id))),serverRequests:serverStats.length>0}});
    }
    if(req.method==="GET"&&url.pathname==="/api/admin/operations/rooms"){
      const servers=await supabaseRest("castdoo_infra_servers?select=id,name,provider,role,endpoint,enabled,paused,drain&order=provider.asc,name.asc");
      const ownerByEndpoint=new Map((servers||[]).map(server=>[String(server.endpoint||"").replace(/\/+$/,""),server]));
      const eligible=(servers||[]).filter(server=>["party-signaling","chat-api","party-rooms"].includes(String(server.role||"")));
      eligible.push({id:"cf-party-directory",name:"Cloudflare Render room directory",provider:"cloudflare",role:"directory",endpoint:"https://streamforge-cloudflare-voice.mranit66.workers.dev"});
      const results=await Promise.all(eligible.map(async server=>{
        try{
          const sourceEndpoint=String(server.endpoint||"").replace(/\/+$/,"");
          const response=await fetch(sourceEndpoint+"/api/voice/monitor/rooms",{
            headers:{accept:"application/json"},
            signal:AbortSignal.timeout(8000)
          });
          const data=await response.json().catch(()=>({}));
          if(!response.ok)return {serverId:server.id,serverName:server.name,provider:server.provider,available:false,status:response.status,error:response.status===404?"Party room monitor is not deployed on this server":"Server returned HTTP "+response.status,rooms:[]};
          const rooms=(Array.isArray(data.rooms)?data.rooms:[]).map(room=>{
            const ownerEndpoint=String(room.endpoint||sourceEndpoint).replace(/\/+$/,"");
            const owner=ownerByEndpoint.get(ownerEndpoint)||server;
            return {...room,endpoint:ownerEndpoint,serverId:owner.id,serverName:owner.name,provider:owner.provider};
          });
          return {serverId:server.id,serverName:server.name,provider:server.provider,available:true,status:200,rooms};
        }catch(error){return {serverId:server.id,serverName:server.name,provider:server.provider,available:false,error:String(error.message||"Server unavailable").slice(0,120),rooms:[]};}
      }));
      const rooms=[...new Map(results.flatMap(result=>result.rooms).map(room=>[String(room.roomId),room])).values()];
      return send(res,200,{rooms,servers:results,availableServers:results.filter(row=>row.available).length,unavailableServers:results.filter(row=>!row.available).length,canManage:hasAdminPermission(req,"operations.manage")});
    }
    const operationRoomMatch=url.pathname.match(/^\/api\/admin\/operations\/rooms\/([a-zA-Z0-9_-]+)\/([0-9]{5,6})\/(stop|delete)$/);
    if(req.method==="POST"&&operationRoomMatch){
      if(!ADMIN_CONTROL_TOKEN)return send(res,503,{error:"Server control token is not configured on the Admin API"});
      const [,serverId,roomId,action]=operationRoomMatch;
      const rows=await supabaseRest("castdoo_infra_servers?select=id,name,provider,endpoint&id=eq."+encodeURIComponent(serverId));
      const server=rows?.[0];
      if(!server)return send(res,404,{error:"Party server not found"});
      const response=await fetch(String(server.endpoint).replace(/\/+$/,"")+"/api/voice/admin/rooms/"+encodeURIComponent(roomId)+"/"+action,{
        method:"POST",headers:{authorization:"Bearer "+ADMIN_CONTROL_TOKEN,accept:"application/json"},
        signal:AbortSignal.timeout(10000)
      });
      const data=await response.json().catch(()=>({}));
      if(!response.ok)return send(res,response.status,{error:data.error||"Server control action failed"});
      await d.collection("admin_audit_logs").insertOne({action:"party_room."+action,serverId,roomId,provider:server.provider,actorRole:req.adminRole,createdAt:new Date()});
      await supabaseRest("castdoo_infra_audit_logs",{method:"POST",headers:{Prefer:"return=minimal"},body:JSON.stringify({action:"party_room."+action,target_id:roomId,details:{serverId,provider:server.provider,actorRole:req.adminRole}})}).catch(()=>{});
      return send(res,200,{ok:true,serverId,roomId,action,...data});
    }
    if (req.method === "GET" && url.pathname === "/api/push/status") {
      const canonicalDevices = await canonicalPushDevices(d);
      const registeredDevices = canonicalDevices.length;
      const fcmDevices = await d.collection("push_devices").countDocuments({enabled:true,fcmToken:{$type:"string"}});
      const registeredUsers = new Set(canonicalDevices.map(device=>device.uid)).size;
      let totalUsers = null;
      let totalUsersSource = "unavailable";
      if (SERVICE_ACCOUNT) {
        try { const count = await getFirestore().collection("users").count().get(); totalUsers = count.data().count; totalUsersSource = "firebase_firestore"; }
        catch (error) { console.error("firebase_user_count_failed"); }
      }
      if (totalUsers === null) {
        totalUsers = await d.collection("app_users").countDocuments();
        totalUsersSource = "observed_signed_in_sessions";
      }
      const unifiedPushDevices = await d.collection("push_devices").countDocuments({enabled:true,endpoint:{$type:"string"},fcmToken:{$exists:false}});
      return send(res,200,{configured:Boolean(SERVICE_ACCOUNT) || pushConfigured(),fcmConfigured:Boolean(SERVICE_ACCOUNT),firebaseAdminConfigured:Boolean(SERVICE_ACCOUNT),firebaseProject:SERVICE_ACCOUNT?.project_id || null,totalUsers,totalUsersSource,registeredUsers,registeredDevices,fcmDevices,unifiedPushDevices,transport:"Firebase Cloud Messaging + Web Push"});
    }
    if (req.method === "POST" && url.pathname === "/api/push/send") {
      const input = await body(req);
      const title = String(input.title || "").trim().slice(0,100);
      const message = String(input.message || input.body || "").trim().slice(0,2000);
      if (!title || !message) return send(res,400,{error:"Title and message are required"});
      if (!SERVICE_ACCOUNT && !pushConfigured()) return send(res,503,{error:"Push delivery is not configured. Connect Firebase Admin credentials or configure Web Push keys."});
      const targetUids = Array.isArray(input.targetUids) ? [...new Set(input.targetUids.map(x=>String(x).trim()).filter(Boolean))].slice(0,500) : [];
      if (input.audience === "selected" && !targetUids.length) return send(res,400,{error:"Select at least one valid user UID"});
      const filter = {enabled:true,$or:[{fcmToken:{$type:"string"}},{endpoint:{$type:"string"}}],... (input.audience === "selected" ? {uid:{$in:targetUids}} : {})};
      const rows = await d.collection("push_devices").find(filter).toArray();
      const campaignId = crypto.randomUUID();
      const campaign = {campaignId,title,message,audience:input.audience === "selected" ? "selected" : "all",targetUids,priority:input.priority === "important" ? "high" : "normal",actionUrl:String(input.actionUrl || "").startsWith("https://") ? String(input.actionUrl).slice(0,400) : "",createdAt:new Date(),deviceCount:rows.length,status:"sending"};
      await d.collection("notification_campaigns").insertOne(campaign);
      let sent = 0, failed = 0;
      for (const device of rows) {
        const notification = {title,body:message.slice(0,700),campaignId,actionUrl:campaign.actionUrl.slice(0,400),priority:campaign.priority};
        try {
          if (device.fcmToken) {
            if (!SERVICE_ACCOUNT) throw new Error("Firebase Cloud Messaging is not configured");
            await getMessaging().send({token:device.fcmToken,notification:{title,body:notification.body},data:{campaignId,actionUrl:notification.actionUrl,priority:notification.priority}});
          } else if (device.endpoint && device.keys && pushConfigured()) {
            await webpush.sendNotification({endpoint:device.endpoint,keys:device.keys},JSON.stringify(notification),{TTL:86400,urgency:campaign.priority === "high" ? "high" : "normal"});
          } else { throw new Error("Device has no supported push transport"); }
          sent++;
          await d.collection("notifications").insertOne({uid:device.uid,...notification,read:false,createdAt:new Date(),deliveryStatus:"sent"});
          if (SERVICE_ACCOUNT && device.uid) {
            try { await getFirestore().collection("users").doc(device.uid).collection("notifications").add({title:notification.title,body:notification.body,read:false,createdAt:new Date(),campaignId,actionUrl:notification.actionUrl}); }
            catch (firestoreError) { console.error("push_inbox_write_failed"); }
          }
        } catch (error) {
          failed++;
          const code = String(error.code || "");
          const status = Number(error.statusCode || 0);
          if (status === 404 || status === 410 || code.includes("registration-token-not-registered") || code.includes("invalid-registration-token")) await d.collection("push_devices").updateOne({_id:device._id},{$set:{enabled:false,disabledAt:new Date()}});
          await d.collection("notifications").insertOne({uid:device.uid,...notification,read:false,createdAt:new Date(),deliveryStatus:"failed",deliveryError:String(error.message || "Delivery failed").slice(0,300)});
        }
      }
      await d.collection("notification_campaigns").updateOne({campaignId},{$set:{status:"sent",sent,failed,completedAt:new Date()}});
      await d.collection("admin_audit_logs").insertOne({action:"push.sent",campaignId,sent,failed,createdAt:new Date()});
      return send(res,200,{configured:true,sent,failed,devices:rows.length,campaignId});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/devices") {
      const devices = await canonicalPushDevices(d);
      return send(res,200,{devices:devices.map(device=>({
        uid:device.uid || null, firebaseUid:device.firebaseUid || "", supabaseId:device.supabaseId || "",
        authProvider:device.authProvider || "firebase", displayName:device.displayName || "",
        username:device.username || "", linkedAccounts:device.linkedAccounts || 1,
        platform:device.platform || "Android", transport:device.transport || "—",
        enabled:device.enabled === true, createdAt:device.createdAt || null,
        updatedAt:device.updatedAt || null, lastSeenAt:device.lastSeenAt || null
      }))});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/users") {
      const query = String(url.searchParams.get("q") || "").trim().slice(0,80).toLowerCase();
      const provider = String(url.searchParams.get("provider") || "all").toLowerCase();
      const usersByIdentity = new Map();
      let firebaseError = null, supabaseError = null;

      // Firebase Auth is the canonical account identity for Google/Firebase users.
      // Supabase profiles are metadata/bridge records and must enrich that same row,
      // never appear as a second user card when firebase_uid matches.
      if (provider !== "supabase" && SERVICE_ACCOUNT) {
        try {
          const result = await getAuth().listUsers(1000);
          for (const user of result.users) {
            usersByIdentity.set("f:" + user.uid, {
              uid:user.uid,
              firebaseUid:user.uid,
              supabaseId:"",
              supabaseAuthUid:"",
              profileId:"",
              authProvider:"firebase",
              email:user.email || "",
              displayName:user.displayName || "",
              disabled:user.disabled === true,
              createdAt:user.metadata.creationTime || "",
              lastSignInAt:user.metadata.lastSignInTime || ""
            });
          }
        } catch (error) { firebaseError = error.message; }
      }

      if (provider !== "firebase") {
        try {
          // Fetch the profile directory as a whole so a Supabase-ID search can
          // still merge its row with the Firebase Auth record by firebase_uid.
          const profiles = await supabaseProfiles("");
          for (const profile of profiles) {
            const isFirebaseProfile = profile.auth_provider === "firebase" && Boolean(profile.firebase_uid);
            if (provider === "supabase" && profile.auth_provider !== "supabase") continue;
            const identityKey = isFirebaseProfile
              ? "f:" + profile.firebase_uid
              : "s:" + String(profile.auth_user_id || profile.id);
            const existing = usersByIdentity.get(identityKey);
            const enriched = {
              uid:profile.firebase_uid || profile.auth_user_id || profile.id,
              firebaseUid:profile.firebase_uid || existing?.firebaseUid || "",
              supabaseId:profile.public_id || existing?.supabaseId || "",
              supabaseAuthUid:profile.auth_user_id || existing?.supabaseAuthUid || "",
              profileId:profile.id || existing?.profileId || "",
              authProvider:profile.auth_provider || existing?.authProvider || "supabase",
              email:existing?.email || "",
              displayName:existing?.displayName || profile.display_name || profile.username || "CastDoo user",
              username:profile.username || "",
              avatarUrl:profile.avatar_url || "",
              online:profile.is_online === true,
              lastSeenAt:profile.last_seen_at || existing?.lastSeenAt || "",
              createdAt:existing?.createdAt || profile.created_at || "",
              lastSignInAt:existing?.lastSignInAt || "",
              disabled:existing?.disabled === true
            };
            usersByIdentity.set(identityKey, { ...existing, ...enriched });
          }
        } catch (error) { supabaseError = error.message; }
      }

      const users = [...usersByIdentity.values()].filter(user => {
        if (!query) return true;
        return [user.uid,user.firebaseUid,user.supabaseId,user.supabaseAuthUid,user.email,user.displayName,user.username]
          .some(value => String(value || "").toLowerCase().includes(query));
      }).slice(0,200);

      return send(res,200,{
        users,
        providers:{firebase:!firebaseError && Boolean(SERVICE_ACCOUNT),supabase:!supabaseError && Boolean(SUPABASE_SERVICE_KEY)},
        errors:{firebase:firebaseError,supabase:supabaseError},
        count:users.length
      });
    }
    const adminUserMatch = url.pathname.match(/^\/api\/admin\/users\/([^/]+)$/);
    if (req.method === "PATCH" && adminUserMatch) {
      if (!SERVICE_ACCOUNT) return send(res,503,{error:"Firebase Admin is not configured on the server"});
      const uid = decodeURIComponent(adminUserMatch[1]);
      const input = await body(req);
      if (typeof input.disabled !== "boolean") return send(res,400,{error:"A disabled true or false value is required"});
      const actor = await firebaseUser(req);
      if (actor?.uid === uid && input.disabled) return send(res,403,{error:"You cannot suspend the account used for this admin session"});
      const updated = await getAuth().updateUser(uid,{disabled:input.disabled});
      await d.collection("admin_audit_logs").insertOne({action:input.disabled?"user.suspended":"user.restored",targetUid:uid,createdAt:new Date()});
      return send(res,200,{uid:updated.uid,disabled:updated.disabled === true});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/reports") {
      const reports = await d.collection("support_reports").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,{reports:reports.map(({_id,...report})=>({...report,reportId:String(_id)}))});
    }
    const reportUpdateMatch = url.pathname.match(/^\/api\/admin\/reports\/([a-f0-9]{24})$/);
    if (req.method === "PATCH" && reportUpdateMatch) {
      const input = await body(req);
      const status = String(input.status || "").toLowerCase();
      if (!["open","in_review","resolved","rejected"].includes(status)) return send(res,400,{error:"Choose a valid report status"});
      const result = await d.collection("support_reports").updateOne(
        {_id:new ObjectId(reportUpdateMatch[1])},
        {$set:{status,moderatorNote:String(input.moderatorNote || "").slice(0,1000),reviewedAt:new Date()}}
      );
      if (!result.matchedCount) return send(res,404,{error:"Report not found"});
      await d.collection("admin_audit_logs").insertOne({action:"report.status_changed",targetId:reportUpdateMatch[1],status,createdAt:new Date()});
      return send(res,200,{updated:true,status});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/announcements") {
      const announcements = await d.collection("admin_announcements").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,{announcements:announcements.map(({_id,...row})=>({...row,id:String(_id)}))});
    }
    if (req.method === "POST" && url.pathname === "/api/admin/announcements") {
      const input = await body(req);
      const title = String(input.title || "").trim(), message = String(input.message || "").trim();
      if (!title || !message) return send(res,400,{error:"Title and message are required"});
      const doc = {title:title.slice(0,100),message:message.slice(0,2000),audience:["all","android"].includes(input.audience)?input.audience:"all",active:true,createdAt:new Date(),updatedAt:new Date()};
      const inserted = await d.collection("admin_announcements").insertOne(doc);
      await d.collection("admin_audit_logs").insertOne({action:"announcement.created",targetId:String(inserted.insertedId),createdAt:new Date()});
      return send(res,201,{...doc,id:String(inserted.insertedId)});
    }
    const adminAnnouncementMatch = url.pathname.match(/^\/api\/admin\/announcements\/([a-f0-9]{24})$/);
    if (req.method === "DELETE" && adminAnnouncementMatch) {
      const result = await d.collection("admin_announcements").deleteOne({_id:new ObjectId(adminAnnouncementMatch[1])});
      if (!result.deletedCount) return send(res,404,{error:"Announcement not found"});
      await d.collection("admin_audit_logs").insertOne({action:"announcement.deleted",targetId:adminAnnouncementMatch[1],createdAt:new Date()});
      return send(res,200,{deleted:true});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/campaigns") {
      const campaigns = await d.collection("notification_campaigns").find({}).sort({createdAt:-1}).limit(50).toArray();
      return send(res,200,{campaigns:campaigns.map(({_id,...campaign})=>campaign)});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/audit") {
      const entries = await d.collection("admin_audit_logs").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,{entries:entries.map(({_id,...entry})=>entry)});
    }
    // AI Operations provider vault and chat endpoints.
    const aiSecret = String(process.env.AI_KEY_ENCRYPTION_SECRET || "").trim();
    const aiKey = () => {
      if (aiSecret.length < 32) throw Object.assign(new Error("AI_KEY_ENCRYPTION_SECRET must be configured (32+ characters)."), {status:503});
      return crypto.createHash("sha256").update(aiSecret).digest();
    };
    const encryptAiKey = value => {
      const iv=crypto.randomBytes(12), cipher=crypto.createCipheriv("aes-256-gcm",aiKey(),iv);
      const data=Buffer.concat([cipher.update(value,"utf8"),cipher.final()]);
      return {iv:iv.toString("base64"),tag:cipher.getAuthTag().toString("base64"),data:data.toString("base64")};
    };
    const decryptAiKey = record => {
      const decipher=crypto.createDecipheriv("aes-256-gcm",aiKey(),Buffer.from(record.iv,"base64"));
      decipher.setAuthTag(Buffer.from(record.tag,"base64"));
      return Buffer.concat([decipher.update(Buffer.from(record.data,"base64")),decipher.final()]).toString("utf8");
    };
    if (req.method === "GET" && url.pathname === "/api/ai/providers") {
      const rows=await d.collection("ai_provider_configs").find({}).sort({updatedAt:-1}).toArray();
      return send(res,200,{providers:rows.map(({_id,provider,baseUrl,model,enabled,createdAt,updatedAt})=>({id:String(_id),provider,baseUrl,model,enabled,hasKey:Boolean(true),createdAt,updatedAt}))});
    }
    if (req.method === "POST" && url.pathname === "/api/ai/providers") {
      const input=await body(req), provider=String(input.provider||"custom").toLowerCase().slice(0,32);
      const baseUrl=String(input.baseUrl||"").trim().replace(/\/$/,""), model=String(input.model||"").trim().slice(0,160), apiKey=String(input.apiKey||"").trim();
      if (!/^https:\/\//i.test(baseUrl)||!model||(!apiKey&&!input.keepExistingKey)) return send(res,400,{error:"HTTPS base URL, model and API key are required."});
      if(baseUrl.length>500||apiKey.length>4096) return send(res,400,{error:"Provider settings exceed allowed limits."});
      const existing=await d.collection("ai_provider_configs").findOne({provider});
      const doc={provider,baseUrl,model,enabled:input.enabled!==false,updatedAt:new Date(),createdAt:existing?.createdAt||new Date()};
      if(apiKey) doc.encryptedKey=encryptAiKey(apiKey); else if(existing?.encryptedKey) doc.encryptedKey=existing.encryptedKey;
      await d.collection("ai_provider_configs").updateOne({provider},{$set:doc},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"ai.provider_saved",provider,model,createdAt:new Date()});
      return send(res,200,{saved:true,provider,model,enabled:doc.enabled,hasKey:Boolean(apiKey||existing?.encryptedKey)});
    }
    if (req.method === "POST" && url.pathname === "/api/ai/test") {
      const input=await body(req), provider=String(input.provider||"").toLowerCase();
      const row=await d.collection("ai_provider_configs").findOne({provider});
      if(!row?.encryptedKey) return send(res,404,{error:"Save a provider API key first."});
      const response=await fetch(row.baseUrl+"/models",{headers:{Authorization:"Bearer "+decryptAiKey(row.encryptedKey)},signal:AbortSignal.timeout(12000)});
      const payload=await response.json().catch(()=>({}));
      return send(res,response.ok?200:502,{ok:response.ok,provider,status:response.status,models:Array.isArray(payload.data)?payload.data.slice(0,60).map(x=>({id:x.id})):[],message:response.ok?"Provider connection successful.":"Provider rejected the connection."});
    }
    if (req.method === "POST" && url.pathname === "/api/ai/chat") {
      const input=await body(req), provider=String(input.provider||"").toLowerCase(), prompt=String(input.message||"").trim();
      if(!prompt||prompt.length>8000) return send(res,400,{error:"Enter a message (max 8,000 characters)."});
      const row=await d.collection("ai_provider_configs").findOne({provider,enabled:true});
      if(!row?.encryptedKey) return send(res,404,{error:"Select and configure an enabled AI provider first."});
      const history=Array.isArray(input.history)?input.history.slice(-12).map(m=>({role:m.role==="assistant"?"assistant":"user",content:String(m.content||"").slice(0,4000)})):[];
      const response=await fetch(row.baseUrl+"/chat/completions",{method:"POST",headers:{"Authorization":"Bearer "+decryptAiKey(row.encryptedKey),"Content-Type":"application/json"},body:JSON.stringify({model:row.model,messages:[{role:"system",content:"You are CastDoo AI Operations Assistant. You can explain operations and analyze diagnostic context supplied to you. You do not have direct infrastructure access unless a tool result is explicitly supplied. Never claim to execute actions. Destructive operations require explicit separate confirmation."},...history,{role:"user",content:prompt}],temperature:0.2}),signal:AbortSignal.timeout(45000)});
      const result=await response.json().catch(()=>({}));
      if(!response.ok) return send(res,502,{error:String(result.error?.message||"AI provider request failed").slice(0,400)});
      const answer=String(result.choices?.[0]?.message?.content||"").slice(0,12000);
      await d.collection("ai_ops_history").insertOne({provider,model:row.model,prompt,answer,usage:result.usage||null,createdAt:new Date()});
      await d.collection("admin_audit_logs").insertOne({action:"ai.chat",provider,model:row.model,createdAt:new Date()});
      return send(res,200,{answer,provider,model:row.model,usage:result.usage||null});
    }
    if (req.method === "GET" && url.pathname === "/api/analytics/summary") {
      const since = new Date(Date.now() - 24 * 60 * 60 * 1000);
      const [observedUsers,activeUsers24h,canonicalDevices,pushSent,pushFailed,reportsOpen,reports24h,hourlyRows] = await Promise.all([
        d.collection("app_users").countDocuments(),
        d.collection("app_users").countDocuments({lastSeenAt:{$gte:since}}),
        canonicalPushDevices(d),
        d.collection("notification_campaigns").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:null,total:{$sum:{$ifNull:["$sent",0]}}}}]).toArray(),
        d.collection("notification_campaigns").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:null,total:{$sum:{$ifNull:["$failed",0]}}}}]).toArray(),
        d.collection("support_reports").countDocuments({status:"open"}),
        d.collection("support_reports").countDocuments({createdAt:{$gte:since}}),
        d.collection("admin_events").aggregate([
          {$match:{createdAt:{$gte:since}}},
          {$group:{_id:{$dateToString:{format:"%Y-%m-%dT%H:00:00.000Z",date:"$createdAt"}},events:{$sum:1}}},
          {$sort:{_id:1}}
        ]).toArray()
      ]);
      let profileUsers = 0;
      let profileSource = SUPABASE_SERVICE_KEY ? "supabase_profiles" : "supabase_not_configured";
      if (SUPABASE_SERVICE_KEY) {
        try { profileUsers = (await supabaseProfiles("")).length; }
        catch (error) { profileSource = "supabase_unavailable"; console.error("analytics_supabase_profile_count_failed", String(error?.message || "query failed").slice(0,120)); }
      }
      let totalUsers = Math.max(observedUsers, profileUsers);
      let totalUsersSource = profileUsers > observedUsers ? "supabase_profiles" : "observed_signed_in_sessions";
      if (SERVICE_ACCOUNT) {
        try {
          const count = await getFirestore().collection("users").count().get();
          const firebaseUsers = Number(count.data().count || 0);
          if (firebaseUsers >= totalUsers) { totalUsers = firebaseUsers; totalUsersSource = "firebase_firestore_users"; }
        } catch (error) {
          console.error("analytics_firebase_user_count_failed", String(error?.message || "query failed").slice(0,120));
        }
      }
      const counts = new Map(hourlyRows.map(row=>[row._id,row.events]));
      const hourlyEvents = Array.from({length:24},(_,index)=>{
        const hour = new Date(Date.now() - (23-index)*60*60*1000);
        hour.setUTCMinutes(0,0,0);
        const key = hour.toISOString().slice(0,13)+":00:00.000Z";
        return {hour:key,events:counts.get(key)||0};
      });
      return send(res,200,{
        totalUsers,totalUsersSource,observedUsers,profileUsers,profileSource,activeUsers24h,
        registeredDevices:canonicalDevices.length,registeredUsers:canonicalDevices.length,
        pushSent24h:pushSent[0]?.total||0,pushFailed24h:pushFailed[0]?.total||0,
        reportsOpen,reports24h,hourlyEvents
      });
    }
    if (req.method === "GET" && url.pathname === "/api/analytics/trends") {
      const requested = String(url.searchParams.get("range") || "7d");
      const days = requested === "30d" ? 30 : requested === "90d" ? 90 : 7;
      const now = new Date();
      const todayStart = istDayStart(now);
      const start = new Date(todayStart.getTime() - (days - 1) * 86400000);
      const pick = (name, max = 64) => String(url.searchParams.get(name) || "").slice(0,max);
      const platform = pick("platform",24);
      const provider = pick("provider",24);
      const releaseTrack = pick("releaseTrack",24);
      const appVersion = pick("appVersion",40);
      const screen = pick("screen",48);
      const feature = pick("feature",64);
      const safeSlug = value => !value || /^[a-zA-Z0-9._-]+$/.test(value);
      if (![platform,provider,releaseTrack,appVersion,screen,feature].every(safeSlug)) {
        return send(res,400,{error:"Invalid analytics filter"});
      }
      const userFilter = { firstSeenAt: { $gte: start, $lt: now } };
      const sessionFilter = { type: "app.session", createdAt: { $gte: start, $lt: now }, uid: { $type: "string" } };
      const eventFilter = { occurredAt: { $gte: start, $lt: now } };
      if (platform && platform !== "all") { userFilter.platform=platform; sessionFilter.platform=platform; eventFilter.platform=platform; }
      if (provider && provider !== "all") { userFilter.authProvider=provider; sessionFilter.authProvider=provider; eventFilter.authProvider=provider; }
      if (releaseTrack && releaseTrack !== "all") { userFilter.releaseTrack=releaseTrack; sessionFilter.releaseTrack=releaseTrack; eventFilter.releaseTrack=releaseTrack; }
      if (appVersion && appVersion !== "all") { userFilter.appVersion=appVersion; sessionFilter.appVersion=appVersion; eventFilter.appVersion=appVersion; }
      if (screen && screen !== "all") eventFilter.screen=screen;
      if (feature && feature !== "all") eventFilter.feature=feature;
      const dayKey = field => ({ $dateToString: { format: "%Y-%m-%d", date: "$" + field, timezone: "Asia/Kolkata" } });
      const [
        newUserRows,activeRows,eventRows,eventTypes,topScreens,topFeatures,returningRows,
        platformOptions,providerOptions,releaseTrackOptions,appVersionOptions,screenOptions,featureOptions,supportReportRows,pushRows
      ] = await Promise.all([
        d.collection("app_users").aggregate([
          { $match: userFilter },
          { $group: { _id: dayKey("firstSeenAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: sessionFilter },
          { $group: { _id: dayKey("createdAt"), users: { $addToSet: "$uid" } } },
          { $project: { _id: 1, count: { $size: "$users" } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("app_telemetry_events").aggregate([
          { $match: eventFilter },
          { $group: { _id: { day: dayKey("occurredAt"), type: "$type" }, count: { $sum: 1 }, seconds: { $sum: { $ifNull: ["$durationSeconds", 0] } } } },
          { $sort: { "_id.day": 1 } }
        ]).toArray(),
        d.collection("app_telemetry_events").aggregate([
          { $match: eventFilter },
          { $group: { _id: "$type", count: { $sum: 1 } } },
          { $sort: { count: -1 } },
          { $limit: 20 }
        ]).toArray(),
        d.collection("app_telemetry_events").aggregate([
          { $match: { ...eventFilter, type: "screen_view", screen: { $type: "string" } } },
          { $group: { _id: "$screen", count: { $sum: 1 } } },
          { $sort: { count: -1 } },
          { $limit: 20 }
        ]).toArray(),
        d.collection("app_telemetry_events").aggregate([
          { $match: { ...eventFilter, type: "feature_used", feature: { $type: "string" } } },
          { $group: { _id: "$feature", count: { $sum: 1 } } },
          { $sort: { count: -1 } },
          { $limit: 20 }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: sessionFilter },
          { $group: { _id: "$uid", days: { $addToSet: dayKey("createdAt") } } },
          { $match: { $expr: { $gte: [{ $size: "$days" }, 2] } } },
          { $count: "count" }
        ]).toArray(),
        d.collection("app_users").distinct("platform",{firstSeenAt:{$gte:start,$lt:now}}),
        d.collection("app_users").distinct("authProvider",{firstSeenAt:{$gte:start,$lt:now}}),
        d.collection("app_telemetry_events").distinct("releaseTrack",{occurredAt:{$gte:start,$lt:now}}),
        d.collection("app_users").distinct("appVersion",{firstSeenAt:{$gte:start,$lt:now}}),
        d.collection("app_telemetry_events").distinct("screen",{occurredAt:{$gte:start,$lt:now},type:"screen_view"}),
        d.collection("app_telemetry_events").distinct("feature",{occurredAt:{$gte:start,$lt:now},type:"feature_used"}),
        d.collection("support_reports").aggregate([
          { $match: { createdAt: { $gte: start, $lt: now } } },
          { $group: { _id: dayKey("createdAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("notification_campaigns").aggregate([
          { $match: { createdAt: { $gte: start, $lt: now } } },
          { $group: { _id: dayKey("createdAt"), sent: { $sum: { $ifNull: ["$sent", 0] } }, failed: { $sum: { $ifNull: ["$failed", 0] } } } },
          { $sort: { _id: 1 } }
        ]).toArray()
      ]);
      const activeUids = await d.collection("admin_events").distinct("uid",sessionFilter);
      const byDay = rows => new Map(rows.map(row => [String(row._id),Number(row.count||0)]));
      const newUsers = byDay(newUserRows),activeUsers = byDay(activeRows),supportReports = byDay(supportReportRows);
      const pushByDay = new Map(pushRows.map(row => [String(row._id), { sent: Number(row.sent || 0), failed: Number(row.failed || 0) }]));
      const eventByDay = new Map();
      for (const row of eventRows) {
        const day=String(row._id.day),type=String(row._id.type);
        if(!eventByDay.has(day))eventByDay.set(day,{});
        eventByDay.get(day)[type]={count:Number(row.count||0),seconds:Number(row.seconds||0)};
      }
      const label = date => new Intl.DateTimeFormat("en-CA",{
        timeZone:"Asia/Kolkata",year:"numeric",month:"2-digit",day:"2-digit"
      }).format(date);
      const series = Array.from({length:days},(_,index)=>{
        const date=new Date(start.getTime()+index*86400000),key=label(date),dayEvents=eventByDay.get(key)||{};
        const count=type=>Number(dayEvents[type]?.count||0);
        const seconds=type=>Number(dayEvents[type]?.seconds||0);
        const push=pushByDay.get(key)||{sent:0,failed:0};
        return {
          date:key,newUsers:Number(newUsers.get(key)||0),activeUsers:Number(activeUsers.get(key)||0),
          sessions:count("app_session"),activeMinutes:Math.round(seconds("active_time")/60),
          screenViews:count("screen_view"),featureUses:count("feature_used"),
          streamStarts:count("stream_start"),streamMinutes:Math.round(seconds("stream_end")/60),
          recordingStarts:count("recording_start"),recordingMinutes:Math.round(seconds("recording_end")/60),
          partyJoins:count("party_join"),partyHosts:count("party_host"),chatMessages:count("chat_message"),supportReports:Number(supportReports.get(key)||0),pushSent:push.sent,pushFailed:push.failed,
          appErrors:count("app_error"),apiErrors:count("api_error")
        };
      });
      const total=key=>series.reduce((sum,row)=>sum+Number(row[key]||0),0);
      const activeCount=activeUids.length,returningUsers=Number(returningRows[0]?.count||0);
      const trackedSessions=total("sessions"),activeMinutes=total("activeMinutes");
      const distinct = values => [...new Set((values||[]).filter(value=>typeof value==="string"&&value.trim()).map(value=>value.trim()))].sort().slice(0,30);
      return send(res,200,{
        range:requested,days,timezone:"Asia/Kolkata",generatedAt:now.toISOString(),
        filters:{platform:platform||"all",provider:provider||"all",releaseTrack:releaseTrack||"all",appVersion:appVersion||"all",screen:screen||"all",feature:feature||"all"},
        totals:{
          firstSeenUsers:total("newUsers"),activeUsers:activeCount,returningUsers,
          retentionPercent:activeCount?Number((returningUsers/activeCount*100).toFixed(1)):null,
          optInSessions:trackedSessions,activeMinutes,
          averageSessionMinutes:trackedSessions?Number((activeMinutes/trackedSessions).toFixed(1)):null,
          screenViews:total("screenViews"),featureUses:total("featureUses"),
          streamStarts:total("streamStarts"),streamMinutes:total("streamMinutes"),
          recordingStarts:total("recordingStarts"),recordingMinutes:total("recordingMinutes"),
          partyJoins:total("partyJoins"),partyHosts:total("partyHosts"),
          chatMessages:total("chatMessages"),supportReports:total("supportReports"),pushSent:total("pushSent"),pushFailed:total("pushFailed"),appErrors:total("appErrors"),apiErrors:total("apiErrors")
        },
        series,
        eventTypes:eventTypes.map(row=>({type:String(row._id||"unknown"),count:Number(row.count||0)})),
        topScreens:topScreens.map(row=>({screen:String(row._id||"unknown"),count:Number(row.count||0)})),
        topFeatures:topFeatures.map(row=>({feature:String(row._id||"unknown"),count:Number(row.count||0)})),
        dimensions:{
          platforms:distinct(platformOptions),providers:distinct(providerOptions),
          releaseTracks:distinct(releaseTrackOptions),appVersions:distinct(appVersionOptions),
          screens:distinct(screenOptions),features:distinct(featureOptions)
        },
        definitions:{
          firstSeenUsers:"Accounts first observed by authenticated app telemetry, not necessarily their signup date.",
          activeUsers:"Distinct signed-in accounts with an app session ping during the selected period.",
          retentionPercent:"Share of active users with sessions on two or more distinct days in the selected range; this is a repeat-active ratio, not a cohort retention rate.",
          optInSessions:"Detailed sessions from users who enabled optional usage analytics.",
          activeMinutes:"Foreground minutes reported by users who enabled optional usage analytics.",
          streamMinutes:"Reported streaming duration from stream-end events; only available when the client reports both start and end.",
          apiErrors:"Failed app API calls reported by optional client diagnostics.",
          supportReports:"Support reports submitted during the selected period; this count is independent of optional feature analytics.",
          pushSent:"Notification deliveries recorded as sent during the selected period.",
          pushFailed:"Notification deliveries recorded as failed during the selected period.",
          filters:"Platform, auth provider, release track and app version filter account and event metrics; screen and feature filters apply to detailed usage events."
        }
      });
    }
    if (req.method === "GET" && url.pathname === "/api/overview") {
      const [announcements, events, config] = await Promise.all([
        d.collection("admin_announcements").countDocuments(),
        d.collection("admin_events").countDocuments({ createdAt: { $gte: new Date(Date.now()-86400000) } }),
        d.collection("app_config").findOne({ _id:"global" })
      ]);
      return send(res,200,{announcements,events24h:events,config:config || {maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}}});
    }
    if (req.method === "GET" && url.pathname === "/api/announcements") {
      const rows = await d.collection("admin_announcements").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,rows);
    }
    if (req.method === "POST" && url.pathname === "/api/announcements") {
      const input=await body(req);
      const title=String(input.title||"").trim(), message=String(input.message||"").trim();
      if (!title || !message) return send(res,400,{error:"Title and message are required"});
      const doc={title:title.slice(0,100),message:message.slice(0,2000),audience:["all","android"].includes(input.audience)?input.audience:"all",active:input.active!==false,createdAt:new Date(),updatedAt:new Date()};
      const result=await d.collection("admin_announcements").insertOne(doc);
      await d.collection("admin_audit_logs").insertOne({action:"announcement.created",targetId:result.insertedId,createdAt:new Date()});
      return send(res,201,{...doc,_id:result.insertedId});
    }
    const announcementMatch=url.pathname.match(/^\/api\/announcements\/([a-f0-9]{24})$/);
    if (announcementMatch && req.method==="DELETE") {
      const result=await d.collection("admin_announcements").deleteOne({_id:new (await import("mongodb")).ObjectId(announcementMatch[1])});
      return send(res,result.deletedCount?200:404,{deleted:Boolean(result.deletedCount)});
    }
    if (req.method==="GET" && url.pathname==="/api/config") {
      return send(res,200,await d.collection("app_config").findOne({_id:"global"}) || {maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}});
    }
    if (req.method==="PATCH" && url.pathname==="/api/config") {
      const input=await body(req);
      const allowed={maintenanceMode:Boolean(input.maintenanceMode),maintenanceMessage:String(input.maintenanceMessage||"").slice(0,300),features:{announcements:input.features?.announcements!==false}};
      await d.collection("app_config").updateOne({_id:"global"},{$set:{...allowed,updatedAt:new Date()}},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"config.updated",createdAt:new Date()});
      return send(res,200,{_id:"global",...allowed});
    }
    return send(res,404,{error:"Route not found"});
  } catch(error) {
    console.error("admin_api_error");
    return send(res,error.status||500,{error:error.status?error.message:"Admin API error. Check service logs."});
  }
}
async function syncPartyWorkerAdminSecrets() {
  if (!ADMIN_CONTROL_TOKEN) {
    console.error("party_worker_admin_secret_sync_skipped", "admin_control_token_missing");
    return;
  }
  const targets = [
    { worker: "castdoo-party-cf1", accountId: CLOUDFLARE_ACCOUNT_IDS["cloudflare-account-1"], token: CLOUDFLARE_API_TOKEN_1 },
    { worker: "castdoo-party-cf2", accountId: CLOUDFLARE_ACCOUNT_IDS["cloudflare-account-2"], token: CLOUDFLARE_API_TOKEN_2 }
  ];
  for (const target of targets) {
    if (!target.accountId || !target.token) {
      console.error("party_worker_admin_secret_sync_skipped", target.worker, "cloudflare_account_or_token_missing");
      continue;
    }
    try {
      const response = await fetch("https://api.cloudflare.com/client/v4/accounts/" + target.accountId + "/workers/scripts/" + target.worker + "/secrets", {
        method: "PUT",
        headers: { authorization: "Bearer " + target.token, "content-type": "application/json", accept: "application/json" },
        body: JSON.stringify({ name: "CASTDOO_ADMIN_CONTROL_TOKEN", type: "secret_text", text: ADMIN_CONTROL_TOKEN }),
        signal: AbortSignal.timeout(12000)
      });
      const result = await response.json().catch(() => ({}));
      if (!response.ok || result.success !== true) {
        console.error("party_worker_admin_secret_sync_failed", target.worker, "http_" + response.status);
        continue;
      }
      console.log("party_worker_admin_secret_sync_ok", target.worker);
    } catch (error) {
      console.error("party_worker_admin_secret_sync_failed", target.worker, String(error?.name || "request_error"));
    }
  }
}
const server = http.createServer((req,res)=>handler(req,res).catch(e=>send(res,500,{error:"Internal server error"})));
partyS4Transport?.attach(server);
server.listen(PORT,"0.0.0.0",()=>{ console.log("StreamForge Admin API listening on",PORT); syncPartyWorkerAdminSecrets().catch(()=>console.error("party_worker_admin_secret_sync_failed","startup")); });
process.on("SIGTERM",async()=>{if(client) await client.close();process.exit(0);});
