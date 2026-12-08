import http from "node:http";
import { MongoClient, ObjectId } from "mongodb";
import crypto from "node:crypto";
import webpush from "web-push";
import { initializeApp, cert, getApps } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";

const PORT = Number(process.env.PORT || 3000);
const URI = (process.env.MONGODB_URI || "").trim();
const DB_NAME = process.env.MONGODB_DATABASE || "streamforge";
function readServiceAccount() {
  const raw = (process.env.FIREBASE_SERVICE_ACCOUNT_CASTDOO || process.env.FIREBASE_SERVICE_ACCOUNT_CASTDOO_JSON || process.env.FIREBASE_SERVICE_ACCOUNT_JSON || "").trim();
  if (!raw) return null;
  try {
    const parsed = JSON.parse(raw);
    if (parsed.project_id && parsed.project_id !== "castdoo") {
      console.error("firebase_admin_project_mismatch", parsed.project_id);
      return null;
    }
    return parsed;
  } catch (error) {
    console.error("firebase_admin_credentials_invalid_json", error.message);
    return null;
  }
}
const SERVICE_ACCOUNT = readServiceAccount();
if (SERVICE_ACCOUNT && !getApps().length) initializeApp({ credential: cert(SERVICE_ACCOUNT), projectId: "castdoo" });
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
let client;
let db;
let connecting;
const pairingFailures = new Map();
const ROLE_DEFAULTS = {
  owner: ["*"],
  admin: ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","users.view","users.manage","reports.view","reports.manage","audit.view","roles.view"],
  operator: ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","audit.view"],
  analyst: ["dashboard.view","analytics.view","infra.view","actions.view","audit.view"],
  support: ["dashboard.view","users.view","users.manage","reports.view","reports.manage","audit.view"],
  viewer: ["dashboard.view","analytics.view","infra.view","actions.view","operations.view","users.view","reports.view","audit.view","roles.view"]
};
const ALL_ADMIN_PERMISSIONS = ["dashboard.view","analytics.view","infra.view","infra.manage","actions.view","operations.view","operations.manage","users.view","users.manage","reports.view","reports.manage","audit.view","roles.view","roles.manage"];
function requiredAdminPermission(req, pathname) {
  const method = req.method;
  if (pathname.startsWith("/api/admin/infrastructure")) return method === "GET" ? "infra.view" : "infra.manage";
  if (pathname.startsWith("/api/admin/actions")) return "actions.view";
  if (pathname.startsWith("/api/admin/operations")) return method === "GET" ? "operations.view" : "operations.manage";
  if (pathname.startsWith("/api/admin/roles") || pathname.startsWith("/api/admin/admin-devices")) return method === "GET" ? "roles.view" : "roles.manage";
  if (pathname.startsWith("/api/admin/users")) return method === "GET" ? "users.view" : "users.manage";
  if (pathname.startsWith("/api/admin/reports")) return method === "GET" ? "reports.view" : "reports.manage";
  if (pathname === "/api/analytics/summary" || pathname === "/api/analytics/trends") return "analytics.view";
  if (pathname === "/api/admin/audit") return "audit.view";
  return method === "GET" ? "dashboard.view" : "admin.manage";
}
function hasAdminPermission(req, permission) {
  const permissions = req.adminPermissions || [];
  return permissions.includes("*") || permissions.includes(permission);
}
async function supabaseRest(table, params = {}, method = "GET", payload = null) {
  const base = String(process.env.SUPABASE_URL || "").replace(/\/+$/, "");
  const key = String(process.env.SUPABASE_SERVICE_ROLE_KEY || process.env.SUPABASE_SERVICE_KEY || "").trim();
  if (!base || !key) throw Object.assign(new Error("Supabase service-role connection is not configured"), {status:503});
  const query = new URLSearchParams(params);
  const response = await fetch(base + "/rest/v1/" + table + (query.size ? "?" + query.toString() : ""), {
    method,
    headers: { apikey:key, Authorization:"Bearer " + key, Accept:"application/json", ...(payload ? {"Content-Type":"application/json",Prefer:"return=representation"} : {}), ...(method === "DELETE" ? {Prefer:"count=exact,return=minimal"} : {}) },
    ...(payload ? {body:JSON.stringify(payload)} : {})
  });
  if (!response.ok) throw Object.assign(new Error("Supabase " + table + " query failed (" + response.status + ")"), {status:502});
  const text = await response.text();
  const countHeader = response.headers.get("content-range") || "";
  const count = Number((countHeader.split("/")[1] || "").trim());
  return {rows:text ? JSON.parse(text) : [], count:Number.isFinite(count) ? count : null};
}
function istDayStart(date = new Date()) {
  const parts = new Intl.DateTimeFormat("en-CA", {timeZone:"Asia/Kolkata",year:"numeric",month:"2-digit",day:"2-digit"}).format(date);
  return new Date(parts + "T00:00:00+05:30");
}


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
      db.collection("push_devices").createIndex({ token: 1 }, { unique: true, partialFilterExpression: { token: { $type: "string" } } }),
      db.collection("push_devices").createIndex({ uid: 1, installationId: 1, transport: 1 }, { unique: true, partialFilterExpression: { installationId: { $type: "string" } } }),
      db.collection("admin_devices").createIndex({ tokenHash: 1 }, { unique: true }),
      db.collection("notifications").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("app_users").createIndex({ lastSeenAt: -1 }),
      db.collection("notification_campaigns").createIndex({ createdAt: -1 }),
      db.collection("support_reports").createIndex({ createdAt: -1 }),
      db.collection("support_reports").createIndex({ uid: 1, createdAt: -1 })
    ]);
    return db;
  })().catch(error => { connecting = null; throw error; });
  return connecting;
}
function send(res, status, data) {
  res.writeHead(status, { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "access-control-allow-origin": "*", "access-control-allow-headers": "content-type,authorization,x-admin-key", "access-control-allow-methods": "GET,POST,PATCH,DELETE,OPTIONS" });
  res.end(JSON.stringify(data));
}
async function body(req) {
  let raw = "";
  for await (const chunk of req) { raw += chunk; if (raw.length > 20000) throw Object.assign(new Error("Request too large"), { status: 413 }); }
  return raw ? JSON.parse(raw) : {};
}
async function firebaseUser(req) {
  if (!SERVICE_ACCOUNT || !getApps().length) throw Object.assign(new Error("CastDoo Firebase Admin service-account credentials are missing on the server."), {status:503});
  const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
  if (!match) return null;
  try { return await getAuth().verifyIdToken(match[1]); } catch { return null; }
}
async function authorized(req) {
  const apiKey = String(req.headers["x-admin-key"] || "");
  if (ADMIN_API_KEY && apiKey && apiKey.length === ADMIN_API_KEY.length &&
      crypto.timingSafeEqual(Buffer.from(apiKey), Buffer.from(ADMIN_API_KEY))) {
    req.adminRole = "owner"; req.adminPermissions = ["*"]; return true;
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
        const role = String(device.role || "owner");
        const custom = ROLE_DEFAULTS[role] ? null : await d.collection("admin_roles").findOne({name:role,active:true});
        req.adminDeviceId = String(device._id);
        req.adminRole = role;
        req.adminPermissions = custom?.permissions || ROLE_DEFAULTS[role] || ["dashboard.view"];
        return true;
      }
    } catch { return false; }
  }
  const decoded = await firebaseUser(req);
  if (decoded?.admin === true) { req.adminRole = "owner"; req.adminPermissions = ["*"]; return true; }
  return false;
}
async function handler(req,res) {
  if (req.method === "OPTIONS") return send(res,204,{});
  const url = new URL(req.url,"http://localhost");
  if (url.pathname === "/health") return send(res,200,{ok:true,service:"streamforge-admin-api",databaseConfigured:Boolean(URI),authConfigured:Boolean(SERVICE_ACCOUNT),firebaseProject:SERVICE_ACCOUNT?.project_id || null,pushConfigured:pushConfigured(),pushTransport:"Firebase Cloud Messaging + UnifiedPush"});
  const publicReleaseMatch = url.pathname.match(/^\/api\/releases\/(stable|beta|admin)$/);
  if (req.method === "GET" && publicReleaseMatch) {
    const track = publicReleaseMatch[1];
    try { const d = await database(); const release = await d.collection("app_releases").findOne({_id:track}); return send(res,200,release || {track,versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,updateUrl:"",releaseNotes:""}); }
    catch(error) { return send(res,error.status||503,{error:"Release information unavailable"}); }
  }

  const releaseBuildMatch = url.pathname.match(/^\/api\/releases\/builds\/(stable|beta)$/);
  if (req.method === "GET" && releaseBuildMatch) {
    const track = releaseBuildMatch[1];
    try {
      const response = await fetch("https://api.github.com/repos/Ranit-rex/StreamForge/releases?per_page=50", {
        headers: { "Accept": "application/vnd.github+json", "User-Agent": "CastDoo-Admin" }
      });
      if (!response.ok) return send(res, 502, { error: "Could not load APK builds from GitHub" });
      const releases = await response.json();
      const prefix = "CastDoo-" + track + "-build-";
      const candidates = releases.filter(item => String(item.tag_name || "").startsWith("castdoo-" + track + "-build-") && !item.draft)
        .map(item => {
          const asset = (item.assets || []).find(file => {
            const name = String(file.name || "");
            return name.startsWith(prefix) && name.toLowerCase().endsWith(".apk");
          });
          const match = asset ? String(asset.name).match(/build-(\d+)\.apk$/i) : null;
          if (!asset || !match) return null;
          return { track: track, versionName: String(item.name || ("CastDoo " + track + " build " + match[1])),
            versionCode: Number(match[1]), minimumVersionCode: 1, updateType: "mini", forceUpdate: false,
            updateUrl: asset.browser_download_url, releaseNotes: String(item.body || "").slice(0, 3000),
            publishedAt: item.published_at };
        }).filter(Boolean).sort((a, b) => b.versionCode - a.versionCode);
      if (!candidates.length) return send(res, 404, { error: "No published " + track + " APK build found" });
      return send(res, 200, candidates[0]);
    } catch { return send(res, 502, { error: "Could not load APK build information" }); }
  }
  if (req.method === "POST" && url.pathname === "/api/admin/pair") {
    try {
      if (!PAIRING_CODE) return send(res,503,{error:"Admin device pairing is not configured on the server"});
      const input = await body(req);
      const supplied = String(input.code || "").trim();
      const ip = String(req.socket.remoteAddress || "unknown");
      const attempt = pairingFailures.get(ip) || {count:0,startedAt:Date.now()};
      if (Date.now() - attempt.startedAt > 10 * 60 * 1000) { attempt.count = 0; attempt.startedAt = Date.now(); }
      if (attempt.count >= 8) return send(res,429,{error:"Too many pairing attempts. Try again in 10 minutes."});
      if (!supplied || supplied.length !== PAIRING_CODE.length ||
          !crypto.timingSafeEqual(Buffer.from(supplied), Buffer.from(PAIRING_CODE))) {
        attempt.count += 1;
        pairingFailures.set(ip, attempt);
        return send(res,401,{error:"Invalid pairing code"});
      }
      pairingFailures.delete(ip);
      const d = await database();
      const token = crypto.randomBytes(32).toString("base64url");
      const now = new Date();
      const activeAdminDevices = await d.collection("admin_devices").countDocuments({revokedAt:null});
      await d.collection("admin_devices").insertOne({
        role: activeAdminDevices === 0 ? "owner" : "viewer",
        tokenHash: crypto.createHash("sha256").update(token).digest("hex"),
        label: String(input.label || "CastDoo Admin Android").slice(0,80),
        createdAt: now, lastSeenAt: now, revokedAt: null
      });
      return send(res,200,{paired:true,token});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Device pairing failed"}); }
  }

  if (req.method === "POST" && url.pathname === "/api/devices/fcm/register") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are missing on the server."});
      const input = await body(req);
      const token = String(input.token || "").trim();
      const installationId = String(input.installationId || "").trim();
      if (token.length < 50 || token.length > 4096) return send(res,400,{error:"A valid Firebase Messaging token is required"});
      if (!/^[a-f0-9-]{16,100}$/i.test(installationId)) return send(res,400,{error:"A valid app installation ID is required"});
      const d = await database();
      const now = new Date();
      // An FCM token can rotate; the app installation ID is the stable device identity.
      await d.collection("push_devices").deleteMany({token, uid:{$ne:identity.uid}});
      await d.collection("push_devices").updateOne(
        {uid:identity.uid,installationId,transport:"fcm"},
        {$set:{uid:identity.uid,installationId,endpoint:`fcm:${token}`,fcmToken:token,token,platform:"android",transport:"fcm",enabled:true,updatedAt:now,lastSeenAt:now},$setOnInsert:{createdAt:now}},
        {upsert:true}
      );
      await d.collection("admin_events").insertOne({type:"push.fcm_device_registered",uid:identity.uid,platform:"android",createdAt:now});
      return send(res,200,{registered:true,transport:"FCM"});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"FCM device registration failed"}); }
  }

  if (req.method === "POST" && url.pathname === "/api/devices/register-fcm") {
    try {
      const input = await body(req);
      const token = String(input.token || "").trim();
      if (token.length < 50 || token.length > 4096) return send(res,400,{error:"A valid Firebase Messaging device token is required"});
      if (!SERVICE_ACCOUNT) return send(res,503,{error:"Firebase Admin service-account credentials are not configured"});
      const d = await database();
      const now = new Date();
      await d.collection("push_devices").updateOne(
        {token},
        {$set:{token,platform:String(input.platform || "android").slice(0,24),transport:"fcm",enabled:true,updatedAt:now,lastSeenAt:now},$setOnInsert:{createdAt:now}},
        {upsert:true}
      );
      await d.collection("admin_events").insertOne({type:"push.fcm_device_registered",platform:"android",createdAt:now});
      return send(res,200,{registered:true,transport:"FCM"});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"FCM device registration failed"}); }
  }

  if (req.method === "POST" && url.pathname === "/api/devices/register") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are missing on the server."});
      const input = await body(req);
      const endpoint = String(input.endpoint || "").trim();
      const p256dh = String(input.p256dh || "").trim();
      const auth = String(input.auth || "").trim();
      const installationId = String(input.installationId || "").trim();
      if (!endpoint.startsWith("https://") || endpoint.length > 4096 ||
          !p256dh || p256dh.length > 512 || !auth || auth.length > 256) {
        return send(res,400,{error:"A valid UnifiedPush endpoint and Web Push keys are required"});
      }
      if (!/^[a-f0-9-]{16,100}$/i.test(installationId)) return send(res,400,{error:"A valid app installation ID is required"});
      const d = await database();
      const now = new Date();
      await d.collection("push_devices").updateOne(
        {uid:identity.uid,installationId,transport:"unifiedpush"},
        {$set:{uid:identity.uid,installationId,endpoint,keys:{p256dh,auth},instance:String(input.instance || "default"),platform:"android",transport:"unifiedpush",enabled:true,updatedAt:now,lastSeenAt:now},$setOnInsert:{createdAt:now}},
        {upsert:true}
      );
      await d.collection("app_users").updateOne(
        {uid:identity.uid},
        {$set:{uid:identity.uid,platform:"android",lastSeenAt:now},$setOnInsert:{firstSeenAt:now}},
        {upsert:true}
      );
      await d.collection("admin_events").insertOne({type:"push.device_registered",uid:identity.uid,createdAt:now});
      return send(res,200,{registered:true,transport:"UnifiedPush"});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"UnifiedPush device registration failed"}); }
  }
  if (req.method === "POST" && url.pathname === "/api/usage/session") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are missing on the server."});
      const input = await body(req);
      const d = await database();
      const now = new Date();
      const previous = await d.collection("app_users").findOne({uid:identity.uid},{projection:{lastSeenAt:1}});
      await d.collection("app_users").updateOne(
        {uid:identity.uid},
        {$set:{uid:identity.uid,platform:String(input.platform || "android").slice(0,24),lastSeenAt:now},$setOnInsert:{firstSeenAt:now}},
        {upsert:true}
      );
      const lastSeen = previous?.lastSeenAt ? new Date(previous.lastSeenAt).getTime() : 0;
      if (!lastSeen || now.getTime() - lastSeen >= 10 * 60 * 1000) {
        await d.collection("admin_events").insertOne({type:"app.session",uid:identity.uid,platform:String(input.platform || "android").slice(0,24),createdAt:now});
      }
      return send(res,200,{tracked:true,source:"authenticated_app_session"});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"App session tracking failed"}); }
  }
  if (req.method === "POST" && url.pathname === "/api/reports") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are missing on the server."});
      const input = await body(req);
      const description = String(input.description || "").trim().slice(0,4000);
      const category = String(input.category || "general").trim().slice(0,40);
      if (description.length < 10) return send(res,400,{error:"Please describe the problem in at least 10 characters."});
      const d = await database();
      const report = {
        reportId:crypto.randomUUID(),uid:identity.uid,
        email:String(identity.email || "").slice(0,200),
        category,description,
        diagnostics:input.diagnostics && typeof input.diagnostics === "object" ? input.diagnostics : {},
        status:"open",createdAt:new Date()
      };
      await d.collection("support_reports").insertOne(report);
      await d.collection("admin_events").insertOne({type:"support.report_created",uid:identity.uid,createdAt:report.createdAt});
      return send(res,201,{submitted:true,reportId:report.reportId});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Could not submit the report"}); }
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
  if (!url.pathname.startsWith("/api/")) return send(res,404,{error:"Not found"});
  if (!(await authorized(req))) return send(res,401,{error:"Admin account not authorized"});
  const requiredPermission = requiredAdminPermission(req, url.pathname);
  if (!hasAdminPermission(req, requiredPermission)) return send(res,403,{error:"Permission denied",requiredPermission,role:req.adminRole || "viewer"});
  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/overview") {
    try {
      const [serverResult, configResult] = await Promise.all([
        supabaseRest("castdoo_infra_servers", {select:"id,name,provider,account_slot,role,endpoint,health_path,enabled,paused,drain,weight,metadata",order:"provider.asc,name.asc",limit:"200"}),
        supabaseRest("castdoo_party_routing_config", {select:"render_weight,cloudflare_1_weight,cloudflare_2_weight,auto_mode,creation_paused",limit:"1"})
      ]);
      const servers = await Promise.all(serverResult.rows.map(async server => {
        const started = Date.now();
        let health = "UNKNOWN", pingMs = null, healthStatus = null, healthDetail = "";
        try {
          const target = new URL(String(server.health_path || "/health"), server.endpoint).toString();
          const response = await fetch(target, {signal:AbortSignal.timeout(6500),headers:{Accept:"application/json"}});
          pingMs = Date.now() - started; healthStatus = response.status;
          health = response.ok ? "HEALTHY" : "DEGRADED";
          if (!response.ok) healthDetail = "Health endpoint returned HTTP " + response.status;
        } catch (error) {
          health = "UNREACHABLE";
          healthDetail = String(error.name === "TimeoutError" ? "Health probe timed out" : error.message || "Health probe failed").slice(0,180);
        }
        return {...server,health,pingMs,healthStatus,healthDetail,checkedAt:new Date().toISOString()};
      }));
      return send(res,200,{servers,config:configResult.rows[0] || {},generatedAt:new Date().toISOString(),timezone:"Asia/Kolkata"});
    } catch(error) { return send(res,error.status||503,{error:error.message || "Infrastructure inventory unavailable"}); }
  }
  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/metrics") {
    try {
      const range = String(url.searchParams.get("range") || "24h");
      const durations = {"1h":3600000,"24h":86400000,"7d":604800000,"30d":2592000000};
      const since = new Date(Date.now() - (durations[range] || durations["24h"]));
      const [metricResult, telemetryResult, serverResult] = await Promise.all([
        supabaseRest("castdoo_infra_metric_samples", {
          select:"server_id,provider,captured_at,cpu_percent,cpu_time_p50_us,cpu_time_p99_us,memory_used_bytes,memory_limit_bytes,memory_percent,disk_used_bytes,disk_capacity_bytes,disk_percent,requests,errors,latency_p50_ms,latency_p95_ms,network_in_bytes,network_out_bytes,active_rooms,connected_members,metadata",
          captured_at:"gte." + since.toISOString(),order:"captured_at.asc",limit:"5000"
        }),
        supabaseRest("castdoo_infra_telemetry_batches", {
          select:"provider,server_id,active_rooms,room_poll_count,poll_window_seconds,request_count,error_count,latency_p50_ms,latency_p95_ms,stream_bytes,created_at,metadata",
          created_at:"gte." + since.toISOString(),order:"created_at.asc",limit:"5000"
        }),
        supabaseRest("castdoo_infra_servers", {select:"id,provider,metadata",limit:"200"})
      ]);
      const rows = [...metricResult.rows.map(row=>({...row,captured_at:row.captured_at,source:"provider"})),
        ...telemetryResult.rows.filter(row=>row.server_id).map(row=>({
          ...row,captured_at:row.created_at,requests:row.request_count,errors:row.error_count,
          source:"app-telemetry",metadata:{...(row.metadata||{}),requestsReported:true,errorsReported:true}
        }))];
      const grouped = new Map();
      for (const row of rows) {
        const id = String(row.server_id || "");
        if (!id) continue;
        if (!grouped.has(id)) grouped.set(id,[]);
        grouped.get(id).push(row);
      }
      const serverMetrics = [...grouped.entries()].map(([id,series])=>{
        series.sort((a,b)=>new Date(a.captured_at)-new Date(b.captured_at));
        const latest = series[series.length-1] || {};
        const peak = key => Math.max(-1,...series.map(row=>Number(row[key])).filter(value=>Number.isFinite(value)&&value>=0));
        return {id,provider:latest.provider || "",latest,series,peaks:{
          cpuPercent:peak("cpu_percent"),memoryPercent:peak("memory_percent"),activeRooms:peak("active_rooms")
        }};
      });
      const todayStart = istDayStart();
      const todayRows = telemetryResult.rows.filter(row=>new Date(row.created_at)>=todayStart);
      const requestsToday = todayRows.reduce((sum,row)=>sum+Math.max(0,Number(row.request_count)||0),0);
      const errorsToday = todayRows.reduce((sum,row)=>sum+Math.max(0,Number(row.error_count)||0),0);
      const requests5mRows = telemetryResult.rows.filter(row=>Date.now()-new Date(row.created_at).getTime()<=300000);
      const requests5m = requests5mRows.reduce((sum,row)=>sum+Math.max(0,Number(row.request_count)||0),0);
      const errors5m = requests5mRows.reduce((sum,row)=>sum+Math.max(0,Number(row.error_count)||0),0);
      const byServer = {};
      for (const row of todayRows) {
        const id = String(row.server_id || ("unassigned-" + (row.provider || "unknown")));
        byServer[id] = (byServer[id] || 0) + Math.max(0,Number(row.request_count)||0);
      }
      const quotaByServer = {};
      let totalQuota = 0;
      for (const server of serverResult.rows) {
        const quota = Number(server.metadata?.requestLimitPerDay);
        if (Number.isFinite(quota) && quota > 0) { quotaByServer[server.id]=quota; totalQuota+=quota; }
      }
      const p50 = telemetryResult.rows.map(row=>Number(row.latency_p50_ms)).filter(value=>Number.isFinite(value)&&value>=0);
      const p95 = telemetryResult.rows.map(row=>Number(row.latency_p95_ms)).filter(value=>Number.isFinite(value)&&value>=0);
      const latestByServer = new Map();
      for (const row of telemetryResult.rows) {
        const id = row.server_id || ("unassigned-" + (row.provider || "unknown"));
        latestByServer.set(id,row);
      }
      const activeRooms = [...latestByServer.values()].reduce((sum,row)=>sum+Math.max(0,Number(row.active_rooms)||0),0);
      const pollCount = requests5mRows.reduce((sum,row)=>sum+Math.max(0,Number(row.room_poll_count)||0),0);
      const pollSeconds = requests5mRows.reduce((sum,row)=>sum+Math.max(0,Number(row.poll_window_seconds)||0),0);
      const providers = {};
      for (const row of todayRows) {
        const name=String(row.provider||"unknown");
        const entry=providers[name] || {provider:name,requests:0,errors:0,latencyP95Ms:-1};
        entry.requests+=Math.max(0,Number(row.request_count)||0);
        entry.errors+=Math.max(0,Number(row.error_count)||0);
        const latency=Number(row.latency_p95_ms);
        if(Number.isFinite(latency)&&latency>=0) entry.latencyP95Ms=Math.max(entry.latencyP95Ms,latency);
        providers[name]=entry;
      }
      return send(res,200,{
        status:rows.length || telemetryResult.rows.length ? "Telemetry available" : "No per-server telemetry samples received yet",
        generatedAt:new Date().toISOString(),timezone:"Asia/Kolkata",sampleCount:rows.length,
        metrics:{activeRooms, pollsPerMinute:pollSeconds>0?Math.round(pollCount/(pollSeconds/60)):0,
          requests5m,errors5m,requestsToday,errorsToday,requestQuotaToday:totalQuota,
          requestUsagePercent:totalQuota>0?Number((requestsToday/totalQuota*100).toFixed(2)):null,
          latencyP50Ms:p50.length?Math.round(p50.reduce((a,b)=>a+b,0)/p50.length):-1,
          latencyP95Ms:p95.length?Math.max(...p95):-1,
          errorRatePercent:requestsToday>0?Number((errorsToday/requestsToday*100).toFixed(2)):0},
        providers:Object.values(providers),serverMetrics,
        requestsTodayByServer:byServer,requestQuotaByServer:quotaByServer
      });
    } catch(error) { return send(res,error.status||503,{error:error.message || "Live infrastructure metrics unavailable"}); }
  }
  const infraServerPatchMatch=url.pathname.match(/^\/api\/admin\/infrastructure\/servers\/([a-zA-Z0-9_-]+)$/);
  if (req.method === "PATCH" && infraServerPatchMatch) {
    try {
      const serverId=infraServerPatchMatch[1], input=await body(req), patch={};
      for (const key of ["enabled","paused","drain"]) if (typeof input[key]==="boolean") patch[key]=input[key];
      if (input.weight!==undefined) {
        const weight=Number(input.weight);
        if (!Number.isFinite(weight)||weight<0||weight>100) return send(res,400,{error:"Weight must be between 0 and 100"});
        patch.weight=weight;
      }
      if (!Object.keys(patch).length) return send(res,400,{error:"No supported server policy fields supplied"});
      patch.updated_at=new Date().toISOString();
      const result=await supabaseRest("castdoo_infra_servers",{id:"eq."+serverId,select:"id,name,provider,enabled,paused,drain,weight"},"PATCH",patch);
      if (!result.rows.length) return send(res,404,{error:"Infrastructure server not found"});
      const d=await database();
      await d.collection("admin_audit_logs").insertOne({action:"infrastructure.server_policy_updated",serverId,patch,actorRole:req.adminRole,createdAt:new Date()});
      return send(res,200,{updated:true,server:result.rows[0]});
    } catch(error) { return send(res,error.status||500,{error:error.message||"Server policy update failed"}); }
  }
  if (req.method === "PUT" && url.pathname === "/api/admin/infrastructure/config") {
    try {
      const input=await body(req);
      const render=Number(input.render_weight),cf1=Number(input.cloudflare_1_weight),cf2=Number(input.cloudflare_2_weight);
      if (![render,cf1,cf2].every(value=>Number.isFinite(value)&&value>=0&&value<=100)||Math.abs(render+cf1+cf2-100)>0.001) return send(res,400,{error:"Provider weights must total exactly 100"});
      const patch={render_weight:render,cloudflare_1_weight:cf1,cloudflare_2_weight:cf2,creation_paused:Boolean(input.creation_paused),auto_mode:Boolean(input.auto_mode),updated_at:new Date().toISOString()};
      const result=await supabaseRest("castdoo_party_routing_config",{id:"eq.1",select:"*"},"PATCH",patch);
      if (!result.rows.length) return send(res,404,{error:"Party routing config row is missing"});
      const d=await database();
      await d.collection("admin_audit_logs").insertOne({action:"infrastructure.routing_updated",patch,actorRole:req.adminRole,createdAt:new Date()});
      return send(res,200,{saved:true,note:"Routing policy saved",config:result.rows[0]});
    } catch(error) { return send(res,error.status||500,{error:error.message||"Routing config update failed"}); }
  }
  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/archives") {
    try {
      const result=await supabaseRest("castdoo_infra_daily_archives",{select:"archive_date,generated_at,metric_rows,telemetry_rows,metric_count,telemetry_count,checksum_md5",order:"archive_date.desc",limit:"90"});
      return send(res,200,{archives:result.rows});
    } catch(error) { return send(res,error.status||503,{error:error.message || "Infrastructure archives unavailable"}); }
  }
  const infraDataDeleteMatch=url.pathname.match(/^\/api\/admin\/infrastructure\/servers\/([a-zA-Z0-9_-]+)\/data$/);
  if (req.method === "DELETE" && infraDataDeleteMatch) {
    try {
      const serverId=infraDataDeleteMatch[1];
      const [metricDelete,telemetryDelete]=await Promise.all([
        supabaseRest("castdoo_infra_metric_samples",{server_id:"eq."+serverId},"DELETE"),
        supabaseRest("castdoo_infra_telemetry_batches",{server_id:"eq."+serverId},"DELETE")
      ]);
      const d=await database();
      await d.collection("admin_audit_logs").insertOne({action:"infrastructure.server_data_deleted",serverId,metricRows:metricDelete.count,telemetryRows:telemetryDelete.count,actorRole:req.adminRole||"unknown",createdAt:new Date()});
      return send(res,200,{deleted:true,serverId,metricRows:metricDelete.count,telemetryRows:telemetryDelete.count});
    } catch(error) { return send(res,error.status||500,{error:error.message || "Could not delete server telemetry"}); }
  }

  if (!URI) {
    const defaults={versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}};
    if (req.method==="GET" && url.pathname==="/api/overview") return send(res,200,{announcements:0,events24h:0,config:defaults,storageConfigured:false});
    if (req.method==="GET" && url.pathname==="/api/announcements") return send(res,200,[]);
    if (req.method==="GET" && url.pathname==="/api/config") return send(res,200,defaults);
    return send(res,503,{error:"MongoDB is not connected yet. Add MONGODB_URI in this Render service to enable saving."});
  }
  try {
    const d = await database();

    const releaseMatch = url.pathname.match(/^\/api\/releases\/(stable|beta|admin)$/);
    if (releaseMatch && req.method === "POST") {
      const input = await body(req), track = releaseMatch[1];
      const versionCode = Math.max(1, Number(input.versionCode) || 1);
      const minimumVersionCode = Math.max(1, Number(input.minimumVersionCode) || 1);
      const updateUrl = String(input.updateUrl || "").trim();
      if (!/^https:\/\//i.test(updateUrl)) return send(res,400,{error:"A secure HTTPS update URL is required"});
      const updateType = String(input.updateType || (input.forceUpdate ? "major" : "mini")).toLowerCase() === "major" ? "major" : "mini";
      const release = {track,versionName:String(input.versionName || "1.0.0").slice(0,40),versionCode,minimumVersionCode,updateType,forceUpdate:updateType === "major",updateUrl,releaseNotes:String(input.releaseNotes || "").slice(0,3000),updatedAt:new Date()};
      await d.collection("app_releases").updateOne({_id:track},{$set:release},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"release.published",track,versionCode,createdAt:new Date()});
      return send(res,200,release);
    }
    if (req.method === "GET" && url.pathname === "/api/push/status") {
      const filter = {enabled:true,$or:[
        {transport:"fcm",token:{$type:"string"}},
        {transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"},"keys.auth":{$type:"string"}}
      ]};
      const registeredDevices = await d.collection("push_devices").countDocuments(filter);
      const registeredUsers = await d.collection("push_devices").distinct("uid",{...filter,uid:{$type:"string"}});
      let totalUsers = null;
      let totalUsersSource = "unavailable";
      if (SERVICE_ACCOUNT) {
        try {
          const count = await getFirestore().collection("users").count().get();
          totalUsers = count.data().count;
          totalUsersSource = "firebase_firestore";
        } catch (error) {
          console.error("firebase_user_count_failed",error.message);
        }
      }
      if (totalUsers === null) {
        totalUsers = await d.collection("app_users").countDocuments();
        totalUsersSource = "observed_signed_in_sessions";
      }
      return send(res,200,{
        configured:pushConfigured(),
        fcmConfigured:fcmConfigured(),
        fcmDevices:await d.collection("push_devices").countDocuments({enabled:true,transport:"fcm",token:{$type:"string"}}),
        firebaseAdminConfigured:Boolean(SERVICE_ACCOUNT),
        firebaseProject:SERVICE_ACCOUNT?.project_id || null,
        totalUsers,totalUsersSource,
        registeredUsers:registeredUsers.length,
        registeredDevices,
        unifiedPushDevices:await d.collection("push_devices").countDocuments({enabled:true,transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"},"keys.auth":{$type:"string"}}),
        transport:"FCM + UnifiedPush"
      });
    }
    if (req.method === "POST" && url.pathname === "/api/push/send") {
      const input = await body(req);
      const title = String(input.title || "").trim().slice(0,100);
      const message = String(input.message || input.body || "").trim().slice(0,2000);
      if (!title || !message) return send(res,400,{error:"Title and message are required"});
      if (!pushConfigured()) return send(res,503,{error:"Push delivery is not configured. Configure the CastDoo Firebase Admin service account for FCM."});
      const targetUids = Array.isArray(input.targetUids) ? [...new Set(input.targetUids.map(x=>String(x).trim()).filter(Boolean))].slice(0,500) : [];
      if (input.audience === "selected" && !targetUids.length) return send(res,400,{error:"Select at least one valid user UID"});
      const filter = {
        enabled:true,
        $or:[
          {transport:"fcm",token:{$type:"string"}},
          {transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"},"keys.auth":{$type:"string"}}
        ],
        ...(input.audience === "selected" ? {uid:{$in:targetUids}} : {})
      };
      const rows = await d.collection("push_devices").find(filter).toArray();
      const campaignId = crypto.randomUUID();
      const campaign = {
        campaignId,title,message,
        audience:input.audience === "selected" ? "selected" : "all",
        targetUids,
        priority:input.priority === "important" ? "high" : "normal",
        actionUrl:String(input.actionUrl || "").startsWith("https://") ? String(input.actionUrl).slice(0,400) : "",
        createdAt:new Date(),deviceCount:rows.length,status:"sending",sent:0,failed:0
      };
      await d.collection("notification_campaigns").insertOne(campaign);
      let sent = 0, failed = 0;
      for (const device of rows) {
        const notification = {title,body:message.slice(0,700),campaignId,actionUrl:campaign.actionUrl,priority:campaign.priority};
        try {
          if (device.transport === "fcm" && device.token) {
            await getMessaging().send({
              token:device.token,
              notification:{title,body:message.slice(0,700)},
              data:{title,body:message.slice(0,700),campaignId,actionUrl:campaign.actionUrl,priority:campaign.priority},
              android:{priority:campaign.priority === "high" ? "high" : "normal",notification:{channelId:"castdoo_updates"}}
            });
          } else {
            await webpush.sendNotification(
              {endpoint:device.endpoint,keys:device.keys},
              JSON.stringify(notification),
              {TTL:86400,urgency:campaign.priority === "high" ? "high" : "normal"}
            );
          }
          sent++;
          if (device.uid) await d.collection("notifications").insertOne({uid:device.uid,...notification,read:false,createdAt:new Date(),deliveryStatus:"sent"});
        } catch (error) {
          failed++;
          const status = Number(error.statusCode || 0);
          const invalidFcm = ["messaging/registration-token-not-registered","messaging/invalid-registration-token"].includes(error.code);
          if (status === 404 || status === 410 || invalidFcm) {
            await d.collection("push_devices").updateOne({_id:device._id},{$set:{enabled:false,disabledAt:new Date()}});
          }
          if (device.uid) await d.collection("notifications").insertOne({uid:device.uid,...notification,read:false,createdAt:new Date(),deliveryStatus:"failed",deliveryError:String(error.message || "Delivery failed").slice(0,300)});
        }
      }
      await d.collection("notification_campaigns").updateOne({campaignId},{$set:{status:"completed",sent,failed,completedAt:new Date()}});
      await d.collection("admin_audit_logs").insertOne({action:"push.sent",campaignId,sent,failed,createdAt:new Date()});
      return send(res,200,{configured:true,transport:"FCM + UnifiedPush",sent,failed,devices:rows.length,campaignId});
    }
    if (req.method === "GET" && url.pathname === "/api/analytics/summary") {
      const since = new Date(Date.now() - 24 * 60 * 60 * 1000);
      const [observedUsers,activeUsers24h,registeredDevices,registeredUsers,pushSent24h,pushFailed24h,reportsOpen,reports24h,hourlyRows] = await Promise.all([
        d.collection("app_users").countDocuments(),
        d.collection("app_users").countDocuments({lastSeenAt:{$gte:since}}),
        d.collection("push_devices").countDocuments({enabled:true,$or:[{transport:"fcm",token:{$type:"string"}},{transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"}}]}),
        d.collection("push_devices").distinct("uid",{enabled:true,uid:{$type:"string"},$or:[{transport:"fcm",token:{$type:"string"}},{transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"}}]}),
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
      let totalUsers = observedUsers;
      let totalUsersSource = "observed_app_sessions";
      if (SERVICE_ACCOUNT) {
        try {
          const count = await getFirestore().collection("users").count().get();
          totalUsers = count.data().count;
          totalUsersSource = "firebase_registered_accounts";
        } catch (error) {
          console.error("analytics_firebase_user_count_failed",error.message);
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
        totalUsers,totalUsersSource,observedUsers,activeUsers24h,registeredDevices,registeredUsers:registeredUsers.length,
        pushSent24h:pushSent24h[0]?.total||0,pushFailed24h:pushFailed24h[0]?.total||0,
        reportsOpen,reports24h,hourlyEvents
      });
    }
    if (req.method === "GET" && url.pathname === "/api/analytics/trends") {
      const requestedRaw = String(url.searchParams.get("range") || "7d");
      const requested = ["24h", "7d", "30d"].includes(requestedRaw) ? requestedRaw : "7d";
      const hourly = requested === "24h";
      const days = requested === "30d" ? 30 : 7;
      const now = new Date();
      const istNow = new Date(now.getTime() + 330 * 60 * 1000);
      const todayStart = new Date(Date.UTC(istNow.getUTCFullYear(), istNow.getUTCMonth(), istNow.getUTCDate()) - 330 * 60 * 1000);
      const start = hourly
        ? new Date(now.getTime() - 24 * 60 * 60 * 1000)
        : new Date(todayStart.getTime() - (days - 1) * 86400000);
      const bucketFormat = hourly ? "%Y-%m-%dT%H:00:00" : "%Y-%m-%d";
      const bucketKey = field => ({ $dateToString: { format: bucketFormat, date: "$" + field, timezone: "Asia/Kolkata" } });
      const [newUserRows, eventRows, activeRows, eventTypeRows, reportRows, pushRows] = await Promise.all([
        d.collection("app_users").aggregate([
          { $match: { firstSeenAt: { $gte: start, $lte: now } } },
          { $group: { _id: bucketKey("firstSeenAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: bucketKey("createdAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now }, uid: { $type: "string" } } },
          { $group: { _id: { bucket: bucketKey("createdAt"), uid: "$uid" } } },
          { $group: { _id: "$_id.bucket", count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: { $ifNull: ["$type", "unknown"] }, count: { $sum: 1 } } },
          { $sort: { count: -1 } },
          { $limit: 20 }
        ]).toArray(),
        d.collection("support_reports").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: bucketKey("createdAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("notification_campaigns").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: bucketKey("createdAt"), sent: { $sum: { $ifNull: ["$sent", 0] } }, failed: { $sum: { $ifNull: ["$failed", 0] } } } },
          { $sort: { _id: 1 } }
        ]).toArray()
      ]);
      const byBucket = rows => new Map(rows.map(row => [String(row._id), row]));
      const newUsers = byBucket(newUserRows), events = byBucket(eventRows), active = byBucket(activeRows);
      const reports = byBucket(reportRows), pushes = byBucket(pushRows);
      const parts = (date, options) => Object.fromEntries(new Intl.DateTimeFormat("en-CA", {
        timeZone: "Asia/Kolkata", ...options
      }).formatToParts(date).filter(part => part.type !== "literal").map(part => [part.type, part.value]));
      const dateKey = date => {
        const p = parts(date, { year: "numeric", month: "2-digit", day: "2-digit" });
        return p.year + "-" + p.month + "-" + p.day;
      };
      const hourKey = date => {
        const p = parts(date, { year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", hourCycle: "h23" });
        return p.year + "-" + p.month + "-" + p.day + "T" + p.hour + ":00:00";
      };
      const labelFor = date => hourly
        ? new Intl.DateTimeFormat("en-IN", { timeZone: "Asia/Kolkata", hour: "2-digit", minute: "2-digit", hour12: true }).format(date)
        : new Intl.DateTimeFormat("en-IN", { timeZone: "Asia/Kolkata", day: "2-digit", month: "short" }).format(date);
      let buckets;
      if (hourly) {
        const currentHour = new Date(Math.floor((now.getTime() + 330 * 60000) / 3600000) * 3600000 - 330 * 60000);
        buckets = Array.from({ length: 24 }, (_, index) => new Date(currentHour.getTime() - (23 - index) * 3600000));
      } else {
        buckets = Array.from({ length: days }, (_, index) => new Date(start.getTime() + index * 86400000));
      }
      const series = buckets.map(date => {
        const key = hourly ? hourKey(date) : dateKey(date);
        return {
          ...(hourly ? { hour: key } : { date: key }),
          label: labelFor(date),
          newUsers: Number(newUsers.get(key)?.count || 0),
          activeUsers: Number(active.get(key)?.count || 0),
          appEvents: Number(events.get(key)?.count || 0),
          supportReports: Number(reports.get(key)?.count || 0),
          pushSent: Number(pushes.get(key)?.sent || 0),
          pushFailed: Number(pushes.get(key)?.failed || 0)
        };
      });
      const total = key => series.reduce((sum, row) => sum + Number(row[key] || 0), 0);
      const uniqueActiveUsers = await d.collection("admin_events").distinct("uid", {
        createdAt: { $gte: start, $lte: now }, uid: { $type: "string" }
      });
      return send(res, 200, {
        range: requested, days: hourly ? 1 : days, timezone: "Asia/Kolkata", generatedAt: now.toISOString(),
        totals: {
          firstSeenUsers: total("newUsers"),
          activeUsers: uniqueActiveUsers.length,
          appEvents: total("appEvents"),
          supportReports: total("supportReports"),
          pushSent: total("pushSent"),
          pushFailed: total("pushFailed")
        },
        series,
        eventTypes: eventTypeRows.map(row => ({ type: String(row._id || "unknown"), count: Number(row.count || 0) })),
        definitions: {
          firstSeenUsers: "Accounts first observed by CastDoo app telemetry during the selected period.",
          activeUsers: "Distinct user IDs with at least one recorded app event during the selected period.",
          appEvents: "Recorded admin_events rows, not measured session duration.",
          supportReports: "Support reports created during the selected period.",
          pushSent: "Notification campaign deliveries recorded as sent during the selected period.",
          timezone: "All buckets and chart labels use Asia/Kolkata (IST)."
        }
      });
    }
    if (req.method === "GET" && url.pathname === "/api/admin/operations/rooms") {
      try {
        const inventory = await supabaseRest("castdoo_infra_servers", {
          select: "id,name,provider,role,endpoint,enabled,paused,drain",
          order: "provider.asc,name.asc", limit: "100"
        });
        const servers = inventory.rows || [];
        const eligible = (servers || []).filter(server =>
          ["party-signaling", "chat-api", "party-rooms"].includes(String(server.role || ""))
        );
        if (!ADMIN_CONTROL_TOKEN) {
          const unavailable = eligible.map(server => ({
            serverId: server.id, serverName: server.name, provider: server.provider,
            available: false, error: "Admin API control token is not configured.", rooms: []
          }));
          return send(res, 200, {
            rooms: [], servers: unavailable, availableServers: 0,
            unavailableServers: unavailable.length, canManage: false
          });
        }
        const results = await Promise.all(eligible.map(async server => {
          try {
            const response = await fetch(String(server.endpoint || "").replace(/\/+$/, "") + "/api/voice/admin/rooms", {
              headers: { authorization: "Bearer " + ADMIN_CONTROL_TOKEN, accept: "application/json" },
              signal: AbortSignal.timeout(8000)
            });
            const result = await response.json().catch(() => ({}));
            if (!response.ok) {
              return {
                serverId: server.id, serverName: server.name, provider: server.provider,
                available: false, status: response.status,
                error: response.status === 404
                  ? "Room control endpoint is not deployed on this server."
                  : response.status === 401
                    ? "HTTP 401: CASTDOO_ADMIN_CONTROL_TOKEN is missing or mismatched on this server."
                    : "Server returned HTTP " + response.status,
                rooms: []
              };
            }
            return {
              serverId: server.id, serverName: server.name, provider: server.provider,
              available: true, rooms: Array.isArray(result.rooms) ? result.rooms : []
            };
          } catch (error) {
            return {
              serverId: server.id, serverName: server.name, provider: server.provider,
              available: false, error: String(error.message || "Server unavailable").slice(0, 120), rooms: []
            };
          }
        }));
        const rooms = results.flatMap(server => server.rooms.map(room => ({
          ...room, serverId: server.serverId, serverName: server.serverName, provider: server.provider
        })));
        return send(res, 200, {
          rooms, servers: results,
          availableServers: results.filter(server => server.available).length,
          unavailableServers: results.filter(server => !server.available).length,
          canManage: true
        });
      } catch (error) {
        return send(res, error.status || 500, { error: error.status ? error.message : "Could not load Party room directories." });
      }
    }
    const operationRoomMatch = url.pathname.match(/^\/api\/admin\/operations\/rooms\/([a-zA-Z0-9_-]+)\/([0-9]{5,6})\/(stop|delete)$/);
    if (req.method === "POST" && operationRoomMatch) {
      try {
        if (!ADMIN_CONTROL_TOKEN) return send(res, 503, { error: "Admin API control token is not configured." });
        const [, serverId, roomId, action] = operationRoomMatch;
        const inventory = await supabaseRest("castdoo_infra_servers", {
          id: "eq." + serverId, select: "id,name,provider,endpoint", limit: "1"
        });
        const server = inventory.rows?.[0];
        if (!server) return send(res, 404, { error: "Party server not found." });
        const response = await fetch(String(server.endpoint || "").replace(/\/+$/, "") +
          "/api/voice/admin/rooms/" + encodeURIComponent(roomId) + "/" + action, {
            method: "POST",
            headers: { authorization: "Bearer " + ADMIN_CONTROL_TOKEN, accept: "application/json" },
            signal: AbortSignal.timeout(10000)
          });
        const result = await response.json().catch(() => ({}));
        if (!response.ok) return send(res, response.status, {
          error: result.error || (response.status === 401
            ? "HTTP 401: CASTDOO_ADMIN_CONTROL_TOKEN is missing or mismatched on this server."
            : "Room control action failed.")
        });
        const d = await database();
        await d.collection("admin_audit_logs").insertOne({
          action: "party_room." + action, serverId, roomId,
          provider: server.provider, actor: "admin_device", createdAt: new Date()
        });
        await supabaseRest("castdoo_infra_audit_logs", {}, "POST", {
          actor: "admin_device", action: "party_room." + action,
          target_id: roomId, details: { serverId, provider: server.provider }
        }).catch(() => {});
        return send(res, 200, { ok: true, serverId, roomId, action, ...result });
      } catch (error) {
        return send(res, error.status || 500, { error: error.status ? error.message : "Room control action failed." });
      }
    }
    if (req.method === "GET" && url.pathname === "/api/admin/devices") {
      const devices = await d.collection("push_devices").find({}).sort({updatedAt:-1}).limit(100).toArray();
      return send(res,200,{devices:devices.map(device=>({
        uid:device.uid,platform:device.platform||"android",transport:device.transport==="fcm"?"FCM":"UnifiedPush",
        enabled:device.enabled===true,createdAt:device.createdAt||null,
        updatedAt:device.updatedAt||null,lastSeenAt:device.lastSeenAt||null
      }))});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/users") {
      if (!SERVICE_ACCOUNT) return send(res,503,{error:"Firebase Admin is not configured on the server"});
      const pageToken = String(url.searchParams.get("pageToken") || "");
      const query = String(url.searchParams.get("q") || "").trim().toLowerCase();
      const result = await getAuth().listUsers(1000, pageToken || undefined);
      const users = result.users
        .filter(user => !query || [
          user.uid, user.email || "", user.displayName || "", user.phoneNumber || ""
        ].some(value => value.toLowerCase().includes(query)))
        .slice(0,100)
        .map(user => ({
          uid:user.uid,email:user.email || "",displayName:user.displayName || "",
          disabled:user.disabled === true,createdAt:user.metadata.creationTime || "",
          lastSignInAt:user.metadata.lastSignInTime || ""
        }));
      return send(res,200,{users,nextPageToken:result.pageToken || null});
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
    if (req.method === "GET" && url.pathname === "/api/admin/campaigns") {
      const campaigns = await d.collection("notification_campaigns").find({}).sort({createdAt:-1}).limit(50).toArray();
      return send(res,200,{campaigns:campaigns.map(({_id,...campaign})=>campaign)});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/roles") {
      const [customRoles, devices] = await Promise.all([
        d.collection("admin_roles").find({active:true}).sort({name:1}).toArray(),
        d.collection("admin_devices").find({revokedAt:null}).sort({createdAt:1}).toArray()
      ]);
      const builtIn = Object.entries(ROLE_DEFAULTS).map(([name,permissions])=>({name,permissions,builtIn:true}));
      return send(res,200,{roles:[...builtIn,...customRoles.map(({_id,...role})=>({...role,builtIn:false}))],
        devices:devices.map(({_id,tokenHash,...device})=>({id:String(_id),...device,role:device.role||"owner"})),
        permissions:ALL_ADMIN_PERMISSIONS});
    }
    if (req.method === "POST" && url.pathname === "/api/admin/roles") {
      const input=await body(req);
      const name=String(input.name||"").trim().toLowerCase().replace(/[^a-z0-9_-]/g,"-").slice(0,32);
      const permissions=Array.isArray(input.permissions)?[...new Set(input.permissions.map(String).filter(value=>ALL_ADMIN_PERMISSIONS.includes(value)))]:[];
      if (!/^[a-z][a-z0-9_-]{1,31}$/.test(name) || ROLE_DEFAULTS[name]) return send(res,400,{error:"Choose a unique custom role name"});
      if (!permissions.length) return send(res,400,{error:"Select at least one permission"});
      const result=await d.collection("admin_roles").updateOne({name},{$set:{name,permissions,active:true,updatedAt:new Date()},$setOnInsert:{createdAt:new Date()}},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"admin_role.saved",role:name,permissions,actorRole:req.adminRole,createdAt:new Date()});
      return send(res,200,{saved:true,name,permissions});
    }
    const adminDeviceRoleMatch=url.pathname.match(/^\/api\/admin\/admin-devices\/([a-f0-9]{24})\/role$/);
    if (req.method === "PATCH" && adminDeviceRoleMatch) {
      const input=await body(req), role=String(input.role||"").trim().toLowerCase();
      const custom=ROLE_DEFAULTS[role]?null:await d.collection("admin_roles").findOne({name:role,active:true});
      if (!ROLE_DEFAULTS[role] && !custom) return send(res,400,{error:"Unknown role"});
      if (role==="owner" && req.adminRole!=="owner") return send(res,403,{error:"Only an owner can grant owner access"});
      const targetId=new ObjectId(adminDeviceRoleMatch[1]);
      const target=await d.collection("admin_devices").findOne({_id:targetId,revokedAt:null});
      if (!target) return send(res,404,{error:"Admin device not found"});
      if (target.role==="owner" && role!=="owner") {
        const owners=await d.collection("admin_devices").countDocuments({revokedAt:null,role:"owner"});
        if (owners<=1) return send(res,409,{error:"At least one active owner must remain"});
      }
      await d.collection("admin_devices").updateOne({_id:targetId},{$set:{role,roleUpdatedAt:new Date()}});
      await d.collection("admin_audit_logs").insertOne({action:"admin_device.role_changed",deviceId:String(targetId),role,actorRole:req.adminRole,createdAt:new Date()});
      return send(res,200,{updated:true,role});
    }
    const adminDeviceRevokeMatch=url.pathname.match(/^\/api\/admin\/admin-devices\/([a-f0-9]{24})$/);
    if (req.method === "DELETE" && adminDeviceRevokeMatch) {
      const targetId=new ObjectId(adminDeviceRevokeMatch[1]);
      if (req.adminDeviceId===String(targetId)) return send(res,409,{error:"You cannot revoke the device currently in use"});
      const target=await d.collection("admin_devices").findOne({_id:targetId,revokedAt:null});
      if (!target) return send(res,404,{error:"Admin device not found"});
      if (target.role==="owner") {
        const owners=await d.collection("admin_devices").countDocuments({revokedAt:null,role:"owner"});
        if (owners<=1) return send(res,409,{error:"At least one active owner must remain"});
      }
      await d.collection("admin_devices").updateOne({_id:targetId},{$set:{revokedAt:new Date()}});
      await d.collection("admin_audit_logs").insertOne({action:"admin_device.revoked",deviceId:String(targetId),actorRole:req.adminRole,createdAt:new Date()});
      return send(res,200,{revoked:true});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/actions/summary") {
      const since=istDayStart();
      const [eventRows,auditRows,telemetryResult]=await Promise.all([
        d.collection("admin_events").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:"$type",count:{$sum:1}}},{$sort:{count:-1}}]).toArray(),
        d.collection("admin_audit_logs").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:"$action",count:{$sum:1}}},{$sort:{count:-1}}]).toArray(),
        supabaseRest("castdoo_infra_telemetry_batches",{select:"provider,server_id,request_count,error_count,latency_p50_ms,latency_p95_ms,active_rooms,created_at",created_at:"gte."+since.toISOString(),order:"created_at.desc",limit:"5000"})
      ]);
      const counts=Object.fromEntries(eventRows.map(row=>[String(row._id||"unknown"),row.count]));
      const categoryCount=(pattern)=>Object.entries(counts).filter(([name])=>pattern.test(name)).reduce((sum,[,count])=>sum+count,0);
      const byServer={};
      for(const row of telemetryResult.rows){
        const id=String(row.server_id||("unassigned-"+(row.provider||"unknown")));
        const item=byServer[id]||{serverId:id,provider:row.provider||"unknown",requests:0,errors:0,latencyP95Ms:-1,activeRooms:0};
        item.requests+=Math.max(0,Number(row.request_count)||0);
        item.errors+=Math.max(0,Number(row.error_count)||0);
        item.latencyP95Ms=Math.max(item.latencyP95Ms,Number(row.latency_p95_ms)||-1);
        if(item.activeRooms===0)item.activeRooms=Math.max(0,Number(row.active_rooms)||0);
        byServer[id]=item;
      }
      return send(res,200,{date:since.toISOString().slice(0,10),timezone:"Asia/Kolkata",
        totals:{calls:categoryCount(/call|voice|rtc/i),messages:categoryCount(/message|chat/i),parties:categoryCount(/party|room/i),
          appEvents:eventRows.reduce((sum,row)=>sum+row.count,0),apiRequests:telemetryResult.rows.reduce((sum,row)=>sum+Math.max(0,Number(row.request_count)||0),0),
          apiErrors:telemetryResult.rows.reduce((sum,row)=>sum+Math.max(0,Number(row.error_count)||0),0)},
        eventTypes:eventRows,auditActions:auditRows,serverStats:Object.values(byServer),
        coverage:{calls:eventRows.some(row=>/call|voice|rtc/i.test(String(row._id))),messages:eventRows.some(row=>/message|chat/i.test(String(row._id))),
          parties:eventRows.some(row=>/party|room/i.test(String(row._id))),serverRequests:telemetryResult.rows.length>0}});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/audit") {
      const entries = await d.collection("admin_audit_logs").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,{entries:entries.map(({_id,...entry})=>entry)});
    }
    if (req.method === "GET" && url.pathname === "/api/overview") {
      const [announcements, events, config] = await Promise.all([
        d.collection("admin_announcements").countDocuments(),
        d.collection("admin_events").countDocuments({ createdAt: { $gte: new Date(Date.now()-86400000) } }),
        d.collection("app_config").findOne({ _id:"global" })
      ]);
      return send(res,200,{announcements,events24h:events,config:config || {versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}}});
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
      return send(res,200,await d.collection("app_config").findOne({_id:"global"}) || {versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}});
    }
    if (req.method==="PATCH" && url.pathname==="/api/config") {
      const input=await body(req);
      const allowed={versionName:String(input.versionName||"1.0.0").slice(0,30),versionCode:Math.max(1,Number(input.versionCode)||1),minimumVersionCode:Math.max(1,Number(input.minimumVersionCode)||1),forceUpdate:Boolean(input.forceUpdate),maintenanceMode:Boolean(input.maintenanceMode),maintenanceMessage:String(input.maintenanceMessage||"").slice(0,300),features:{announcements:input.features?.announcements!==false}};
      await d.collection("app_config").updateOne({_id:"global"},{$set:{...allowed,updatedAt:new Date()}},{upsert:true});
      await d.collection("admin_audit_logs").insertOne({action:"config.updated",createdAt:new Date()});
      return send(res,200,{_id:"global",...allowed});
    }
    return send(res,404,{error:"Route not found"});
  } catch(error) {
    console.error("admin_api_error",error.message);
    return send(res,error.status||500,{error:error.status?error.message:"Admin API error. Check service logs."});
  }
}
http.createServer((req,res)=>handler(req,res).catch(e=>send(res,500,{error:"Internal server error"}))).listen(PORT,"0.0.0.0",()=>console.log("StreamForge Admin API listening on",PORT));
process.on("SIGTERM",async()=>{if(client) await client.close();process.exit(0);});
