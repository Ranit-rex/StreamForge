import http from "node:http";
import { MongoClient, ObjectId } from "mongodb";
import crypto from "node:crypto";
import webpush from "web-push";
import postgres from "postgres";
import { initializeApp, cert, getApps } from "firebase-admin/app";
import { getAuth } from "firebase-admin/auth";
import { getFirestore } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import { createPartyS4Transport } from "./party-s4.js";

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
let client;
let db;
let connecting;
const pairingFailures = new Map();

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
      db.collection("push_devices").createIndex({ uid: 1, installationId: 1 }, { unique: true, partialFilterExpression: { installationId: { $type: "string" } } }),
      db.collection("admin_devices").createIndex({ tokenHash: 1 }, { unique: true }),
      db.collection("notifications").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("app_users").createIndex({ lastSeenAt: -1 }),
      db.collection("notification_campaigns").createIndex({ createdAt: -1 }),
      db.collection("support_reports").createIndex({ createdAt: -1 }),
      db.collection("support_reports").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("subscriptions").createIndex({ uid: 1 }, { unique: true }),
      db.collection("home_posters").createIndex({ active: 1, priority: 1, updatedAt: -1 }),
      db.collection("support_call_requests").createIndex({ status: 1, createdAt: 1 }),
      db.collection("support_call_requests").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("support_conversations").createIndex({ uid: 1, status: 1, updatedAt: -1 }),
      db.collection("support_messages").createIndex({ conversationId: 1, createdAt: 1 })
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
      crypto.timingSafeEqual(Buffer.from(apiKey), Buffer.from(ADMIN_API_KEY))) return true;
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
        return true;
      }
    } catch { return false; }
  }
  const decoded = await firebaseUser(req);
  return decoded?.admin === true;
}
const SUPABASE_URL = (process.env.SUPABASE_URL || "").trim().replace(/\/$/, "");
const SUPABASE_SERVICE_KEY = (process.env.SUPABASE_SECRET_KEY || process.env.SUPABASE_SERVICE_ROLE_KEY || process.env.SUPABASE_SERVICE_KEY || "").trim();
const NEON_DATABASE_URL = (process.env.NEON_DATABASE_URL || "").trim();
let communityNeonSql;
function communityDatabase() {
  if (!NEON_DATABASE_URL) throw Object.assign(new Error("Community server database is not configured on the Admin API."), { status: 503 });
  return communityNeonSql ??= postgres(NEON_DATABASE_URL, { max: 5, idle_timeout: 30, connect_timeout: 10, prepare: false });
}
async function verifiedAppIdentity(req) {
  const firebase = await firebaseUser(req).catch(() => null);
  if (firebase?.uid) return { id: firebase.uid, provider: "firebase", email: String(firebase.email || "").trim().toLowerCase() };
  const bearer = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i)?.[1];
  if (!bearer || !SUPABASE_URL || !SUPABASE_SERVICE_KEY) return null;
  try {
    const response = await fetch(SUPABASE_URL + "/auth/v1/user", {
      headers: { apikey: SUPABASE_SERVICE_KEY, authorization: "Bearer " + bearer },
      signal: AbortSignal.timeout(7000)
    });
    if (!response.ok) return null;
    const user = await response.json();
    return user?.id ? { id: user.id, provider: "supabase", email: String(user.email || "").trim().toLowerCase() } : null;
  } catch { return null; }
}
async function insertInfraTelemetry(row) {
  if (!SUPABASE_URL || !SUPABASE_SERVICE_KEY) throw Object.assign(new Error("Infrastructure telemetry storage is not configured."), { status: 503 });
  const response = await fetch(SUPABASE_URL + "/rest/v1/castdoo_infra_telemetry_batches", {
    method: "POST",
    headers: {
      apikey: SUPABASE_SERVICE_KEY,
      authorization: "Bearer " + SUPABASE_SERVICE_KEY,
      "content-type": "application/json",
      prefer: "return=minimal"
    },
    body: JSON.stringify(row),
    signal: AbortSignal.timeout(10000)
  });
  if (!response.ok) throw Object.assign(new Error("Infrastructure telemetry could not be stored."), { status: 502 });
}
let profileEmailCache = { expiresAt: 0, byProfileId: new Map() };
async function resolveProfileEmails(profiles) {
  if (Date.now() < profileEmailCache.expiresAt) return profileEmailCache.byProfileId;
  const byProfileId = new Map();
  if (SUPABASE_URL && SUPABASE_SERVICE_KEY) {
    try {
      const response = await fetch(SUPABASE_URL + "/auth/v1/admin/users?page=1&per_page=1000", {
        headers: { apikey: SUPABASE_SERVICE_KEY, authorization: "Bearer " + SUPABASE_SERVICE_KEY, accept: "application/json" },
        signal: AbortSignal.timeout(8000)
      });
      if (response.ok) {
        const payload = await response.json();
        const emails = new Map((Array.isArray(payload.users) ? payload.users : []).map(user => [String(user.id), String(user.email || "").trim()]));
        for (const profile of profiles) {
          if (String(profile.auth_provider || "").toLowerCase() === "supabase" && profile.auth_user_id) {
            byProfileId.set(String(profile.id), emails.get(String(profile.auth_user_id)) || "");
          }
        }
      }
    } catch (error) { console.error("admin_users_supabase_email_lookup_failed", error.message); }
  }
  if (SERVICE_ACCOUNT) {
    const firebaseProfiles = profiles.filter(profile => String(profile.auth_provider || "").toLowerCase() === "firebase" && profile.firebase_uid);
    const resolved = await Promise.all(firebaseProfiles.map(async profile => {
      try {
        const user = await getAuth().getUser(String(profile.firebase_uid));
        return [String(profile.id), String(user.email || "").trim()];
      } catch { return [String(profile.id), ""]; }
    }));
    for (const [profileId, email] of resolved) byProfileId.set(profileId, email);
  }
  profileEmailCache = { expiresAt: Date.now() + 5 * 60 * 1000, byProfileId };
  return byProfileId;
}

async function getPushDeviceStats(d) {
  const filter = {
    enabled: true,
    $or: [
      { transport: "fcm", token: { $type: "string" } },
      { transport: "unifiedpush", endpoint: { $type: "string" }, "keys.p256dh": { $type: "string" }, "keys.auth": { $type: "string" } }
    ]
  };
  const [tokens, users, installationIds, legacyTokens, disabledTokens] = await Promise.all([
    d.collection("push_devices").countDocuments(filter),
    d.collection("push_devices").distinct("uid", { $and: [filter, { uid: { $type: "string" } }] }),
    d.collection("push_devices").distinct("installationId", { $and: [filter, { installationId: { $type: "string", $ne: "" } }] }),
    d.collection("push_devices").countDocuments({ $and: [filter, { $or: [{ installationId: { $exists: false } }, { installationId: null }, { installationId: "" }] }] }),
    d.collection("push_devices").countDocuments({ enabled: false })
  ]);
  return { registeredDevices: installationIds.length, registeredPushTokens: tokens, legacyPushTokens: legacyTokens, disabledPushTokens: disabledTokens, registeredUsers: users.length };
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
  if (url.pathname === "/health") return send(res,200,{ok:true,service:"streamforge-admin-api",databaseConfigured:Boolean(URI),authConfigured:Boolean(SERVICE_ACCOUNT),firebaseProject:SERVICE_ACCOUNT?.project_id || null,partyS4Configured:Boolean(PARTY_S4_SERVICE_ACCOUNT),partyS4Project:PARTY_S4_PROJECT_ID,pushConfigured:pushConfigured(),pushTransport:"Firebase Cloud Messaging + UnifiedPush"});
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
      await d.collection("admin_devices").insertOne({
        tokenHash: crypto.createHash("sha256").update(token).digest("hex"),
        label: String(input.label || "CastDoo Admin Android").slice(0,80),
        supportCallsEnabled: false,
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
      if (!/^[a-zA-Z0-9_-]{16,128}$/.test(installationId)) return send(res,400,{error:"A valid CastDoo installation ID is required"});
      const d = await database();
      const now = new Date();
      const deviceUpdate = {uid:identity.uid,installationId,endpoint:`fcm:${token}`,fcmToken:token,token,platform:"android",transport:"fcm",enabled:true,updatedAt:now,lastSeenAt:now};
      const existingToken = await d.collection("push_devices").findOne({token});
      if (existingToken) {
        await d.collection("push_devices").updateOne({_id:existingToken._id},{$set:deviceUpdate});
      } else {
        await d.collection("push_devices").updateOne(
          {uid:identity.uid,installationId},
          {$set:deviceUpdate,$setOnInsert:{createdAt:now}},
          {upsert:true}
        );
      }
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
      if (!endpoint.startsWith("https://") || endpoint.length > 4096 ||
          !p256dh || p256dh.length > 512 || !auth || auth.length > 256) {
        return send(res,400,{error:"A valid UnifiedPush endpoint and Web Push keys are required"});
      }
      const d = await database();
      const now = new Date();
      await d.collection("push_devices").updateOne(
        {uid: identity.uid, endpoint},
        {$set:{uid:identity.uid,endpoint,keys:{p256dh,auth},instance:String(input.instance || "default"),platform:"android",transport:"unifiedpush",enabled:true,updatedAt:now,lastSeenAt:now},$setOnInsert:{createdAt:now}},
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
  if (url.pathname === "/api/subscriptions/me" && req.method === "GET") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "A valid signed in CastDoo session is required." });
      const d = await database();
      const subscription = await d.collection("subscriptions").findOne({ uid: identity.id }, { projection: { _id: 0, uid: 0 } });
      return send(res, 200, {
        plans: [
          { id: "free", name: "Free", price: null, currency: null, billingPeriod: null, productId: null },
          { id: "plus", name: "Plus", price: null, currency: null, billingPeriod: "month", productId: null },
          { id: "studio", name: "Studio", price: null, currency: null, billingPeriod: "month", productId: null }
        ],
        subscription: subscription || { planId: "free", status: "active", mode: "free", expiresAt: null }
      });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not load subscription status." }); }
  }

  if (req.method === "POST" && ["/api/subscriptions/demo/activate", "/api/subscriptions/demo/cancel"].includes(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "A valid signed in CastDoo session is required." });
      const d = await database();
      const now = new Date();
      if (url.pathname.endsWith("/cancel")) {
        await d.collection("subscriptions").updateOne(
          { uid: identity.id },
          { $set: { uid: identity.id, planId: "free", status: "active", mode: "free", expiresAt: null, updatedAt: now } },
          { upsert: true }
        );
        return send(res, 200, { updated: true, subscription: { planId: "free", status: "active", mode: "free", expiresAt: null } });
      }
      const input = await body(req);
      const planId = String(input.planId || "").trim().toLowerCase();
      if (!["plus", "studio"].includes(planId)) return send(res, 400, { error: "Choose a valid demo plan." });
      const expiresAt = new Date(now.getTime() + 30 * 24 * 60 * 60 * 1000);
      const subscription = {
        uid: identity.id, planId, status: "active", mode: "demo",
        startsAt: now, expiresAt, updatedAt: now,
        paymentProvider: null, purchaseToken: null, autoRenewing: false
      };
      await d.collection("subscriptions").updateOne({ uid: identity.id }, { $set: subscription }, { upsert: true });
      await d.collection("admin_events").insertOne({ type: "subscription.demo_activated", uid: identity.id, planId, createdAt: now });
      return send(res, 200, { updated: true, subscription: { planId, status: "active", mode: "demo", expiresAt } });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not update demo subscription." }); }
  }

  if (req.method === "POST" && url.pathname === "/api/usage/session") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "A valid signed in CastDoo session is required." });
      const input = await body(req);
      const d = await database();
      const now = new Date();
      const previous = await d.collection("app_users").findOne({ uid: identity.id }, { projection: { lastSeenAt: 1 } });
      await d.collection("app_users").updateOne(
        { uid: identity.id },
        {
          $set: {
            uid: identity.id,
            identityProvider: identity.provider,
            platform: String(input.platform || "android").slice(0, 24),
            device: String(input.device || "").slice(0, 100),
            lastSeenAt: now
          },
          $setOnInsert: { firstSeenAt: now }
        },
        { upsert: true }
      );
      const lastSeen = previous?.lastSeenAt ? new Date(previous.lastSeenAt).getTime() : 0;
      if (!lastSeen || now.getTime() - lastSeen >= 10 * 60 * 1000) {
        await d.collection("admin_events").insertOne({
          type: "app.session",
          uid: identity.id,
          identityProvider: identity.provider,
          platform: String(input.platform || "android").slice(0, 24),
          createdAt: now
        });
      }
      return send(res, 200, { tracked: true, source: "authenticated_app_session", identityProvider: identity.provider });
    } catch (error) {
      return send(res, error.status || 500, { error: error.status ? error.message : "App session tracking failed" });
    }
  }
  if (req.method === "POST" && url.pathname === "/api/infra/telemetry") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity) return send(res, 401, { error: "Sign in required" });
      const input = await body(req);
      const integer = (value, max = 1000000000) => Number.isSafeInteger(Number(value)) && Number(value) >= 0 && Number(value) <= max ? Number(value) : null;
      const activeRooms = integer(input.activeRooms, 1000000);
      const roomPollCount = integer(input.roomPollCount, 100000000);
      const pollWindowSeconds = integer(input.pollWindowSeconds, 3600);
      const requestCount = integer(input.requestCount, 100000000);
      const errorCount = integer(input.errorCount, 100000000);
      const streamBytes = integer(input.streamBytes, Number.MAX_SAFE_INTEGER);
      if ([activeRooms, roomPollCount, pollWindowSeconds, requestCount, errorCount, streamBytes].some(value => value === null) || pollWindowSeconds < 1 || errorCount > requestCount) {
        return send(res, 400, { error: "Invalid telemetry batch" });
      }
      const latencyP50 = input.latencyP50Ms == null ? null : integer(input.latencyP50Ms, 600000);
      const latencyP95 = input.latencyP95Ms == null ? null : integer(input.latencyP95Ms, 600000);
      if ((input.latencyP50Ms != null && latencyP50 === null) || (input.latencyP95Ms != null && latencyP95 === null)) {
        return send(res, 400, { error: "Invalid latency values" });
      }
      await insertInfraTelemetry({
        source: "android",
        actor_id: identity.id,
        identity_provider: identity.provider,
        app_version: String(input.appVersion || "").slice(0, 40) || null,
        provider: String(input.provider || "").slice(0, 40) || null,
        server_id: String(input.serverId || "").slice(0, 120) || null,
        active_rooms: activeRooms,
        room_poll_count: roomPollCount,
        poll_window_seconds: pollWindowSeconds,
        request_count: requestCount,
        error_count: errorCount,
        latency_p50_ms: latencyP50,
        latency_p95_ms: latencyP95,
        stream_bytes: streamBytes,
        metadata: input.metadata && typeof input.metadata === "object" && !Array.isArray(input.metadata) ? input.metadata : {}
      });
      return send(res, 202, { accepted: true });
    } catch (error) {
      return send(res, error.status || 500, { error: error.status ? error.message : "Telemetry ingestion failed" });
    }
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

  // Exchange an already-authenticated CastDoo session for a short-lived
  // Firebase custom token scoped to the Party-only S4 project.
  if (req.method === "POST" && url.pathname === "/api/party/s4/token") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "A valid signed-in CastDoo session is required." });
      const app = getPartyS4AdminApp();
      if (!app) return send(res, 503, { error: "Party S4 credentials are not configured on the server." });
      const uid = String(identity.id).trim();
      if (!uid || uid.length > 128) return send(res, 400, { error: "The authenticated CastDoo identity is invalid." });
      const token = await getAuth(app).createCustomToken(uid, {
        castdooPartyAccess: true,
        castdooIdentityProvider: identity.provider
      });
      return send(res, 200, {
        token,
        projectId: PARTY_S4_PROJECT_ID,
        databaseUrl: PARTY_S4_DATABASE_URL,
        expiresInSeconds: 3600
      });
    } catch (error) {
      console.error("party_s4_token_exchange_failed", error.message);
      return send(res, error.status || 500, { error: error.status ? error.message : "Could not authorize Party S4 access." });
    }
  }

  // Public Party control plane: one client request returns the routing policy or
  // a merged lobby snapshot. Media itself remains WebRTC peer-to-peer.
  if (req.method === "GET" && ["/api/public/party/control", "/api/public/party/rooms"].includes(url.pathname)) {
    try {
      if (!SUPABASE_URL || !SUPABASE_SERVICE_KEY) {
        return send(res, 503, { ok: false, error: "Party control storage is not configured." });
      }
      const readPublicTable = async (table, query) => {
        const response = await fetch(SUPABASE_URL + "/rest/v1/" + table + "?" + query, {
          headers: {
            apikey: SUPABASE_SERVICE_KEY,
            ...(SUPABASE_SERVICE_KEY.startsWith("sb_secret_") ? {} : { authorization: "Bearer " + SUPABASE_SERVICE_KEY }),
            accept: "application/json"
          },
          signal: AbortSignal.timeout(8000)
        });
        if (!response.ok) throw new Error("Party control storage returned HTTP " + response.status);
        return response.json();
      };
      const [servers, configs] = await Promise.all([
        readPublicTable("castdoo_infra_servers", "select=id,name,provider,role,endpoint,enabled,paused,drain,weight&order=provider.asc,id.asc&limit=100"),
        readPublicTable("castdoo_party_routing_config", "select=render_weight,cloudflare_1_weight,cloudflare_2_weight,creation_paused,auto_mode&id=eq.1&limit=1")
      ]);
      const partyServers = (servers || []).filter(server =>
        ["party-signaling", "chat-api", "party-rooms"].includes(String(server.role || ""))
      ).map(server => ({
        id: String(server.id), name: String(server.name || server.id),
        provider: String(server.provider || ""), role: String(server.role || ""),
        endpoint: String(server.endpoint || "").replace(/\/+$/, ""),
        enabled: server.enabled !== false, paused: Boolean(server.paused),
        drain: Boolean(server.drain), weight: Number(server.weight || 0)
      }));
      const stored = configs?.[0] || {};
      const config = {
        render_weight: Number(stored.render_weight ?? 20),
        cloudflare_1_weight: Number(stored.cloudflare_1_weight ?? 30),
        cloudflare_2_weight: Number(stored.cloudflare_2_weight ?? 50),
        creation_paused: Boolean(stored.creation_paused),
        auto_mode: Boolean(stored.auto_mode)
      };
      if (url.pathname === "/api/public/party/control") {
        return send(res, 200, { ok: true, config, servers: partyServers });
      }
      const endpoints = [...new Map(partyServers
        .filter(server => server.endpoint.startsWith("https://"))
        .map(server => [server.endpoint, server])).values()];
      const snapshots = await Promise.all(endpoints.map(async server => {
        try {
          const response = await fetch(server.endpoint + "/api/voice/monitor/rooms", {
            headers: { accept: "application/json" },
            signal: AbortSignal.timeout(7000)
          });
          if (!response.ok) throw new Error("HTTP " + response.status);
          const payload = await response.json();
          return {
            serverId: server.id, available: true,
            rooms: (Array.isArray(payload.rooms) ? payload.rooms : []).map(room => ({
              ...room, endpoint: server.endpoint, serverId: server.id,
              provider: server.provider, serverName: server.name
            }))
          };
        } catch (error) {
          return { serverId: server.id, available: false, error: String(error.message || "Unavailable").slice(0, 100), rooms: [] };
        }
      }));
      const rooms = snapshots.flatMap(snapshot => snapshot.rooms);
      const availableServers = snapshots.filter(snapshot => snapshot.available).length;
      return send(res, 200, {
        ok: true, rooms, availableServers,
        unavailableServers: snapshots.length - availableServers,
        generatedAt: new Date().toISOString()
      });
    } catch (error) {
      return send(res, 503, { ok: false, error: String(error.message || "Party control request failed").slice(0, 180) });
    }
  }

  if (req.method === "GET" && /^\/api\/support\/calls\/[a-f0-9-]+$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to check your support call." });
      const callId = url.pathname.split("/")[4];
      const d = await database();
      const call = await d.collection("support_call_requests").findOne({ callId, uid: identity.id });
      if (!call) return send(res, 404, { error: "Support call not found." });
      return send(res, 200, { callId, status: call.status, answerSdp: call.answerSdp || "", adminCandidates: call.adminCandidates || [], endedAt: call.endedAt || null, expiresAt: call.expiresAt });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not check support call." }); }
  }
  if (req.method === "POST" && /^\/api\/support\/calls\/[a-f0-9-]+\/offer$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to start a support call." });
      const callId = url.pathname.split("/")[4];
      const input = await body(req);
      const offerSdp = String(input.sdp || "").slice(0, 30000);
      if (!offerSdp) return send(res, 400, { error: "WebRTC offer is missing." });
      const d = await database();
      const result = await d.collection("support_call_requests").updateOne(
        { callId, uid: identity.id, status: "pending", expiresAt: { $gt: new Date() } },
        { $set: { offerSdp, offerCreatedAt: new Date() } }
      );
      return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount) });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not publish call offer." }); }
  }
  if (req.method === "POST" && /^\/api\/support\/calls\/[a-f0-9-]+\/candidates$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to send call media data." });
      const callId = url.pathname.split("/")[4];
      const input = await body(req);
      const candidate = String(input.candidate || "").slice(0, 2048);
      if (!candidate) return send(res, 400, { error: "ICE candidate is missing." });
      const d = await database();
      const result = await d.collection("support_call_requests").updateOne(
        { callId, uid: identity.id, status: { $in: ["pending", "accepted"] }, expiresAt: { $gt: new Date() } },
        { $push: { userCandidates: { candidate, sdpMid: String(input.sdpMid || "").slice(0, 128), sdpMLineIndex: Number(input.sdpMLineIndex) || 0, createdAt: new Date() } } }
      );
      return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount) });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not send call candidate." }); }
  }
  if (req.method === "POST" && /^\/api\/support\/calls\/[a-f0-9-]+\/end$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to end your support call." });
      const callId = url.pathname.split("/")[4];
      const d = await database();
      const result = await d.collection("support_call_requests").updateOne(
        { callId, uid: identity.id, status: { $in: ["pending", "accepted"] } },
        { $set: { status: "ended", endedAt: new Date() } }
      );
      return send(res, result.matchedCount ? 200 : 404, { ended: Boolean(result.matchedCount) });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not end support call." }); }
  }

  if (req.method === "POST" && url.pathname === "/api/support/calls") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to request a support call." });
      const d = await database();
      const now = new Date();
      const recent = await d.collection("support_call_requests").findOne({
        uid: identity.id, status: { $in: ["pending", "accepted"] },
        createdAt: { $gte: new Date(now.getTime() - 10 * 60 * 1000) }
      });
      if (recent) return send(res, 200, { requested: true, callId: recent.callId, status: recent.status, duplicate: true });
      const input = await body(req);
      const request = {
        callId: crypto.randomUUID(), uid: identity.id, identityProvider: identity.provider,
        displayName: String(input.displayName || "").trim().slice(0, 60),
        email: String(identity.email || "").trim().slice(0, 160),
        device: String(input.device || req.headers["user-agent"] || "Unknown device").slice(0, 240),
        topic: String(input.topic || "General support").trim().slice(0, 100),
        status: "pending", createdAt: now, expiresAt: new Date(now.getTime() + 3 * 60 * 1000)
      };
      await d.collection("support_call_requests").insertOne(request);
      await d.collection("admin_events").insertOne({ type: "support.call_requested", uid: identity.id, createdAt: now });
      return send(res, 202, { requested: true, callId: request.callId, status: request.status, expiresAt: request.expiresAt });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not request a support call." }); }
  }


  if (req.method === "POST" && /^\/api\/support\/calls\/[a-f0-9-]+\/ice-servers$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to configure support audio." });
      const callId = url.pathname.split("/")[4];
      const input = await body(req);
      const rows = Array.isArray(input.iceServers) ? input.iceServers.slice(0, 8) : [];
      const iceServers = rows.map(item => {
        const raw = item?.urls;
        const urls = Array.isArray(raw) ? raw : typeof raw === "string" ? [raw] : [];
        return {
          urls: urls.map(value => String(value || "").trim().slice(0, 240)).filter(Boolean).slice(0, 6),
          username: String(item?.username || "").slice(0, 256),
          credential: String(item?.credential || "").slice(0, 512)
        };
      }).filter(item => item.urls.length > 0);
      if (!iceServers.length) return send(res, 400, { error: "No usable ICE servers were provided." });
      const d = await database();
      const result = await d.collection("support_call_requests").updateOne(
        { callId, uid: identity.id, status: "pending", expiresAt: { $gt: new Date() } },
        { $set: { iceServers, iceServersUpdatedAt: new Date() } }
      );
      return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount) });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not configure support audio." }); }
  }

  // Authenticated in-app support chat. A user can only read/write their own conversation.
  if (req.method === "POST" && url.pathname === "/api/support/conversations") {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to contact CastDoo support." });
      const d = await database();
      const now = new Date();
      let conversation = await d.collection("support_conversations").findOne(
        { uid: identity.id, status: { $in: ["open", "waiting"] } },
        { sort: { updatedAt: -1 } }
      );
      if (!conversation) {
        const input = await body(req);
        conversation = {
          conversationId: crypto.randomUUID(), uid: identity.id,
          identityProvider: identity.provider, email: identity.email || "",
          device: String(input.device || req.headers["user-agent"] || "Unknown device").slice(0, 240),
          platform: String(input.platform || "android").slice(0, 24),
          displayName: String(input.displayName || "").trim().slice(0, 60),
          status: "open", createdAt: now, updatedAt: now, lastMessageAt: now
        };
        await d.collection("support_conversations").insertOne(conversation);
        await d.collection("admin_events").insertOne({ type: "support.chat_opened", uid: identity.id, createdAt: now });
      }
      return send(res, 200, { conversation: {
        id: conversation.conversationId, status: conversation.status,
        displayName: conversation.displayName || "", createdAt: conversation.createdAt
      }});
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not open support chat." }); }
  }
  if (req.method === "GET" && /^\/api\/support\/conversations\/[a-f0-9-]+\/messages$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to view support messages." });
      const conversationId = url.pathname.split("/")[4];
      const d = await database();
      const conversation = await d.collection("support_conversations").findOne({ conversationId, uid: identity.id });
      if (!conversation) return send(res, 404, { error: "Support conversation not found." });
      const messages = await d.collection("support_messages").find({ conversationId }).sort({ createdAt: 1 }).limit(200).toArray();
      return send(res, 200, { status: conversation.status, messages: messages.map(({ _id, conversationId: _cid, ...m }) => ({ ...m, id: String(_id) })) });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not load support messages." }); }
  }
  if (req.method === "POST" && /^\/api\/support\/conversations\/[a-f0-9-]+\/messages$/i.test(url.pathname)) {
    try {
      const identity = await verifiedAppIdentity(req);
      if (!identity?.id) return send(res, 401, { error: "Sign in to send support messages." });
      const conversationId = url.pathname.split("/")[4];
      const input = await body(req);
      const message = String(input.message || "").trim().slice(0, 4000);
      if (!message) return send(res, 400, { error: "Write a message first." });
      const d = await database();
      const conversation = await d.collection("support_conversations").findOne({ conversationId, uid: identity.id, status: { $in: ["open", "waiting"] } });
      if (!conversation) return send(res, 404, { error: "This support conversation is closed or unavailable." });
      const now = new Date();
      const doc = { conversationId, uid: identity.id, sender: "user", senderId: identity.id, message, createdAt: now };
      const result = await d.collection("support_messages").insertOne(doc);
      await d.collection("support_conversations").updateOne({ _id: conversation._id }, { $set: { updatedAt: now, lastMessageAt: now, lastMessagePreview: message.slice(0, 140), lastSender: "user" } });
      return send(res, 201, { message: { id: String(result.insertedId), sender: "user", message, createdAt: now } });
    } catch (error) { return send(res, error.status || 500, { error: error.status ? error.message : "Could not send support message." }); }
  }

  if (req.method === "GET" && url.pathname === "/api/home-posters") {
    try {
      const d = await database();
      const posters = await d.collection("home_posters").find({ active: true }).sort({ priority: 1, updatedAt: -1 }).limit(8).toArray();
      return send(res, 200, { posters: posters.map(({ _id, title, subtitle, targetTab, artKey, priority }) => ({ id: String(_id), title, subtitle, targetTab, artKey, priority })) });
    } catch (error) { return send(res, 200, { posters: [], source: "fallback" }); }
  }

  if (!url.pathname.startsWith("/api/")) return send(res,404,{error:"Not found"});
  if (!(await authorized(req))) return send(res,401,{error:"Admin account not authorized"});


  if (req.method === "GET" && url.pathname === "/api/admin/support/conversations") {
    const d = await database();
    const conversations = await d.collection("support_conversations").find({})
      .sort({ updatedAt: -1 }).limit(60).toArray();
    return send(res, 200, { conversations: conversations.map(({ _id, ...c }) => ({
      id: c.conversationId, uid: c.uid, email: c.email || "",
      displayName: c.displayName || "", identityProvider: c.identityProvider || "",
      status: c.status, createdAt: c.createdAt, updatedAt: c.updatedAt,
      lastMessageAt: c.lastMessageAt, lastMessagePreview: c.lastMessagePreview || "",
      lastSender: c.lastSender || ""
    })) });
  }
  if (req.method === "GET" && /^\/api\/admin\/support\/conversations\/[a-f0-9-]+\/messages$/i.test(url.pathname)) {
    const conversationId = url.pathname.split("/")[5];
    const d = await database();
    const conversation = await d.collection("support_conversations").findOne({ conversationId });
    if (!conversation) return send(res, 404, { error: "Support conversation not found." });
    const messages = await d.collection("support_messages").find({ conversationId }).sort({ createdAt: 1 }).limit(300).toArray();
    return send(res, 200, { conversation: {
      id: conversationId, uid: conversation.uid, email: conversation.email || "",
      displayName: conversation.displayName || "", identityProvider: conversation.identityProvider || "",
      status: conversation.status, createdAt: conversation.createdAt, updatedAt: conversation.updatedAt
    }, messages: messages.map(({ _id, conversationId: _cid, ...m }) => ({ ...m, id: String(_id) })) });
  }
  if (req.method === "POST" && /^\/api\/admin\/support\/conversations\/[a-f0-9-]+\/messages$/i.test(url.pathname)) {
    const conversationId = url.pathname.split("/")[5];
    const input = await body(req);
    const message = String(input.message || "").trim().slice(0, 4000);
    if (!message) return send(res, 400, { error: "Write a reply first." });
    const d = await database();
    const conversation = await d.collection("support_conversations").findOne({ conversationId, status: { $in: ["open", "waiting"] } });
    if (!conversation) return send(res, 404, { error: "This support conversation is closed or unavailable." });
    const now = new Date();
    const doc = { conversationId, uid: conversation.uid, sender: "admin", senderId: "admin", message, createdAt: now };
    const result = await d.collection("support_messages").insertOne(doc);
    await d.collection("support_conversations").updateOne({ _id: conversation._id }, { $set: { updatedAt: now, lastMessageAt: now, lastMessagePreview: message.slice(0, 140), lastSender: "admin" } });
    await d.collection("admin_audit_logs").insertOne({ action: "support.chat_replied", targetId: conversationId, createdAt: now });
    return send(res, 201, { message: { id: String(result.insertedId), sender: "admin", message, createdAt: now } });
  }

  if (url.pathname === "/api/admin/support/calling" && ["GET", "POST"].includes(req.method)) {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null });
    if (!device) return send(res, 401, { error: "Admin device session is invalid." });
    if (req.method === "GET") return send(res, 200, { enabled: device.supportCallsEnabled === true, label: device.label || "Admin device" });
    const input = await body(req);
    if (typeof input.enabled !== "boolean") return send(res, 400, { error: "enabled must be true or false." });
    await d.collection("admin_devices").updateOne({ _id: device._id }, { $set: { supportCallsEnabled: input.enabled, lastSeenAt: new Date() } });
    await d.collection("admin_audit_logs").insertOne({ action: input.enabled ? "support.calls_enabled" : "support.calls_disabled", actor: device.label || "admin_device", createdAt: new Date() });
    return send(res, 200, { updated: true, enabled: input.enabled });
  }

  if (req.method === "GET" && /^\/api\/admin\/support\/calls\/[a-f0-9-]+$/i.test(url.pathname)) {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null, supportCallsEnabled: true });
    if (!device) return send(res, 403, { error: "Turn on support calling on this admin device first." });
    const callId = url.pathname.split("/")[5];
    const call = await d.collection("support_call_requests").findOne({ callId, status: { $in: ["pending", "accepted", "ended", "declined"] } });
    if (!call) return send(res, 404, { error: "Support call is no longer available." });
    return send(res, 200, { id: callId, uid: call.uid, displayName: call.displayName, offerSdp: call.offerSdp || "", status: call.status, iceServers: call.iceServers || [], userCandidates: call.userCandidates || [], adminCandidates: call.adminCandidates || [] });
  }
  if (req.method === "POST" && /^\/api\/admin\/support\/calls\/[a-f0-9-]+\/candidates$/i.test(url.pathname)) {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null, supportCallsEnabled: true });
    if (!device) return send(res, 403, { error: "Turn on support calling on this admin device first." });
    const callId = url.pathname.split("/")[5];
    const input = await body(req);
    const candidate = String(input.candidate || "").slice(0, 2048);
    if (!candidate) return send(res, 400, { error: "ICE candidate is missing." });
    const result = await d.collection("support_call_requests").updateOne(
      { callId, status: { $in: ["pending", "accepted"] }, expiresAt: { $gt: new Date() } },
      { $push: { adminCandidates: { candidate, sdpMid: String(input.sdpMid || "").slice(0, 128), sdpMLineIndex: Number(input.sdpMLineIndex) || 0, createdAt: new Date() } } }
    );
    return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount) });
  }
  if (req.method === "POST" && /^\/api\/admin\/support\/calls\/[a-f0-9-]+\/end$/i.test(url.pathname)) {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null, supportCallsEnabled: true });
    if (!device) return send(res, 403, { error: "Turn on support calling on this admin device first." });
    const callId = url.pathname.split("/")[5];
    const result = await d.collection("support_call_requests").updateOne(
      { callId, status: "accepted" }, { $set: { status: "ended", endedAt: new Date() } }
    );
    return send(res, result.matchedCount ? 200 : 404, { ended: Boolean(result.matchedCount) });
  }

  if (req.method === "GET" && url.pathname === "/api/admin/support/calls") {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null, supportCallsEnabled: true });
    if (!device) return send(res, 200, { calls: [], callingEnabled: false });
    await d.collection("admin_devices").updateOne({ _id: device._id }, { $set: { lastSeenAt: new Date() } });
    const now = new Date();
    const calls = await d.collection("support_call_requests").find({
      status: { $in: ["pending", "accepted"] }, expiresAt: { $gt: now }
    }).sort({ createdAt: 1 }).limit(10).toArray();
    return send(res, 200, { callingEnabled: true, calls: calls.map(({ _id, callId, uid, identityProvider, email, device, displayName, topic, createdAt, expiresAt, status, offerSdp }) => ({ id: callId, uid, identityProvider, email, device, displayName, topic, createdAt, expiresAt, status, hasOffer: Boolean(offerSdp) })) });
  }
  if (req.method === "POST" && url.pathname.startsWith("/api/admin/support/calls/") && url.pathname.endsWith("/answer")) {
    const match = String(req.headers.authorization || "").match(/^Bearer\s+(.+)$/i);
    if (!match) return send(res, 401, { error: "Admin device session required." });
    const tokenHash = crypto.createHash("sha256").update(match[1]).digest("hex");
    const d = await database();
    const device = await d.collection("admin_devices").findOne({ tokenHash, revokedAt: null, supportCallsEnabled: true });
    if (!device) return send(res, 403, { error: "Turn on support calling on this admin device first." });
    const callId = url.pathname.split("/").slice(-2)[0];
    const input = await body(req);
    const status = input.accept === true ? "accepted" : "declined";
    const answerSdp = String(input.answerSdp || "").slice(0, 30000);
    if (status === "accepted" && !answerSdp) return send(res, 400, { error: "A WebRTC answer is required to accept a live call." });
    const matchCall = { callId, status: "pending", expiresAt: { $gt: new Date() } };
    if (status === "accepted") matchCall.offerSdp = { $type: "string" };
    const result = await d.collection("support_call_requests").updateOne(
      matchCall,
      { $set: { status, answerSdp: status === "accepted" ? answerSdp : "", answeredBy: device.label || "Admin device", answeredAt: new Date(), ...(status === "accepted" ? { expiresAt: new Date(Date.now() + 3 * 60 * 60 * 1000) } : {}) } }
    );
    return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount), status });
  }

  if (req.method === "GET" && url.pathname === "/api/admin/home-posters") {
    const d = await database();
    const posters = await d.collection("home_posters").find({}).sort({ priority: 1, updatedAt: -1 }).limit(30).toArray();
    return send(res, 200, { posters: posters.map(({ _id, ...item }) => ({ id: String(_id), ...item })) });
  }
  if (req.method === "POST" && url.pathname === "/api/admin/home-posters") {
    const input = await body(req);
    const title = String(input.title || "").trim().slice(0, 90);
    const subtitle = String(input.subtitle || "").trim().slice(0, 160);
    const targetTab = Number(input.targetTab);
    if (!title || !subtitle || ![0, 2, 3, 9, 17, 18, 19].includes(targetTab)) return send(res, 400, { error: "Title, subtitle and a valid destination are required." });
    const doc = { title, subtitle, targetTab, artKey: String(input.artKey || "live").slice(0, 24), active: input.active !== false, priority: Math.max(0, Math.min(1000, Number(input.priority) || 100)), createdAt: new Date(), updatedAt: new Date() };
    const result = await (await database()).collection("home_posters").insertOne(doc);
    await (await database()).collection("admin_audit_logs").insertOne({ action: "home_poster.created", targetId: String(result.insertedId), createdAt: new Date() });
    return send(res, 201, { poster: { id: String(result.insertedId), ...doc } });
  }
  if (req.method === "PATCH" && url.pathname.startsWith("/api/admin/home-posters/")) {
    const id = url.pathname.split("/").pop();
    if (!/^[a-f0-9]{24}$/i.test(id)) return send(res, 400, { error: "Invalid poster ID." });
    const input = await body(req);
    const update = { updatedAt: new Date() };
    if (typeof input.active === "boolean") update.active = input.active;
    if (input.priority != null) update.priority = Math.max(0, Math.min(1000, Number(input.priority) || 0));
    const d = await database();
    const result = await d.collection("home_posters").updateOne({ _id: new ObjectId(id) }, { $set: update });
    return send(res, result.matchedCount ? 200 : 404, { updated: Boolean(result.matchedCount) });
  }

  const infraSupabase = async (table, params = {}, method = "GET", payload = null) => {
    const base = String(process.env.SUPABASE_URL || "").replace(/\/+$/, "");
    const key = String(process.env.SUPABASE_SECRET_KEY || process.env.SUPABASE_SERVICE_ROLE_KEY || process.env.SUPABASE_SERVICE_KEY || "").trim();
    if (!base || !key) throw Object.assign(new Error("Supabase infrastructure storage is not configured"), { status: 503 });
    const query = new URLSearchParams(params);
    const response = await fetch(base + "/rest/v1/" + table + (query.size ? "?" + query.toString() : ""), {
      method,
      headers: {
        apikey: key,
        ...(key.startsWith("sb_secret_") ? {} : { Authorization: "Bearer " + key }),
        Accept: "application/json",
        ...(payload ? { "Content-Type": "application/json", Prefer: "return=representation" } : {})
      },
      ...(payload ? { body: JSON.stringify(payload) } : {})
    });
    const raw = await response.text();
    if (!response.ok) throw Object.assign(new Error("Supabase " + table + " request failed (" + response.status + "): " + raw.slice(0, 240)), { status: 502 });
    return raw ? JSON.parse(raw) : [];
  };
  const infraError = (res, error, fallback) => send(res, error.status || 500, { error: error.status ? error.message : fallback });

  if (req.method === "GET" && url.pathname === "/api/admin/discovery") {
    try {
      const [settings, emails] = await Promise.all([
        infraSupabase("discovery_settings", { select: "access_mode,updated_at", id: "eq.true", limit: "1" }),
        infraSupabase("discovery_allowed_emails", { select: "email,added_at,added_by", order: "added_at.desc", limit: "500" })
      ]);
      return send(res, 200, { access_mode: settings[0]?.access_mode || "private", emails });
    } catch (error) { return infraError(res, error, "Could not load Discovery access settings"); }
  }
  if (req.method === "PUT" && url.pathname === "/api/admin/discovery/settings") {
    try {
      const input = await body(req);
      const mode = String(input.access_mode || "");
      if (!["private", "public"].includes(mode)) return send(res, 400, { error: "Access mode must be private or public." });
      const rows = await infraSupabase("discovery_settings", { id: "eq.true", select: "access_mode,updated_at" }, "PATCH", { access_mode: mode, updated_at: new Date().toISOString() });
      await infraSupabase("castdoo_infra_audit_logs", {}, "POST", { actor: "admin", action: "discovery.access_mode.updated", target_id: "discovery", details: { access_mode: mode } });
      return send(res, 200, { access_mode: rows[0]?.access_mode || mode });
    } catch (error) { return infraError(res, error, "Could not update Discovery access mode"); }
  }
  if (req.method === "POST" && url.pathname === "/api/admin/discovery/allowlist") {
    try {
      const input = await body(req);
      const email = String(input.email || "").trim().toLowerCase();
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) return send(res, 400, { error: "Enter a valid email address." });
      const existing = await infraSupabase("discovery_allowed_emails", { email: "eq." + email, select: "email", limit: "1" });
      const rows = existing.length ? existing : await infraSupabase("discovery_allowed_emails", { select: "email,added_at,added_by" }, "POST", { email, added_by: "admin" });
      await infraSupabase("castdoo_infra_audit_logs", {}, "POST", { actor: "admin", action: "discovery.email.added", target_id: email, details: {} });
      return send(res, 200, { email: rows[0]?.email || email });
    } catch (error) { return infraError(res, error, "Could not add Discovery email"); }
  }
  if (req.method === "DELETE" && url.pathname.startsWith("/api/admin/discovery/allowlist/")) {
    try {
      const email = decodeURIComponent(url.pathname.slice("/api/admin/discovery/allowlist/".length)).trim().toLowerCase();
      if (!email || email.length > 254) return send(res, 400, { error: "Invalid email address." });
      await infraSupabase("discovery_allowed_emails", { email: "eq." + email }, "DELETE");
      await infraSupabase("castdoo_infra_audit_logs", {}, "POST", { actor: "admin", action: "discovery.email.removed", target_id: email, details: {} });
      return send(res, 200, { removed: true, email });
    } catch (error) { return infraError(res, error, "Could not remove Discovery email"); }
  }

  const infraRange = value => ({ "1h": 60, "24h": 1440, "7d": 10080, "30d": 43200 }[value] || 1440);
  const adminCursorEncode = value => Buffer.from(JSON.stringify(value)).toString("base64url");
  const adminCursorDecode = value => {
    if (!value) return null;
    try { const parsed = JSON.parse(Buffer.from(String(value), "base64url").toString("utf8")); return parsed && typeof parsed === "object" ? parsed : null; }
    catch { return null; }
  };
  const communityProfiles = async ids => {
    const unique = [...new Set(ids.map(value => String(value || "")).filter(value => /^[0-9a-f-]{36}$/i.test(value)))];
    if (!unique.length) return new Map();
    try {
      const rows = await infraSupabase("profiles", {
        select: "id,public_id,username,display_name,avatar_url",
        id: "in.(" + unique.join(",") + ")",
        limit: String(unique.length)
      });
      return new Map((rows || []).map(row => [String(row.id), {
        publicId: String(row.public_id || ""),
        username: String(row.username || ""),
        displayName: String(row.display_name || row.username || "CastDoo member"),
        avatarUrl: String(row.avatar_url || "")
      }]));
    } catch (error) {
      console.error("admin_community_profile_lookup_failed", error.message);
      return new Map();
    }
  };

  if (req.method === "GET" && url.pathname === "/api/admin/community/servers") {
    try {
      const sql = communityDatabase();
      const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit")) || 50));
      const cursor = adminCursorDecode(url.searchParams.get("cursor"));
      const cursorDate = cursor?.createdAt && !Number.isNaN(Date.parse(cursor.createdAt)) ? new Date(cursor.createdAt).toISOString() : null;
      const cursorId = cursorDate && /^[0-9a-f-]{36}$/i.test(String(cursor.id || "")) ? String(cursor.id) : null;
      const rows = await sql.unsafe(
        `SELECT s.id::text AS id,s.slug,s.name,s.description,s.owner_profile_id::text AS owner_profile_id,
          s.visibility,s.discoverable,s.default_channel_id::text AS default_channel_id,
          s.member_count,s.created_at,s.updated_at,
          (SELECT count(*)::int FROM public.castdoo_registry_members m WHERE m.server_id=s.id) AS actual_member_count,
          (SELECT count(*)::int FROM public.castdoo_registry_categories c WHERE c.server_id=s.id) AS category_count,
          (SELECT count(*)::int FROM public.castdoo_registry_channels c WHERE c.server_id=s.id) AS channel_count,
          (SELECT count(*)::int FROM public.castdoo_registry_roles r WHERE r.server_id=s.id) AS role_count
         FROM public.castdoo_registry_servers s
         WHERE s.deleted_at IS NULL AND ($1::timestamptz IS NULL OR (s.created_at,s.id)<($1::timestamptz,$2::uuid))
         ORDER BY s.created_at DESC,s.id DESC LIMIT $3`,
        [cursorDate, cursorId, limit + 1]
      );
      const hasMore = rows.length > limit;
      const page = rows.slice(0, limit);
      const owners = await communityProfiles(page.map(row => row.owner_profile_id));
      const servers = page.map(row => ({
        ...row,
        member_count: Number(row.actual_member_count ?? row.member_count ?? 0),
        owner: owners.get(String(row.owner_profile_id)) || null
      }));
      const last = page[page.length - 1];
      return send(res, 200, {
        servers,
        nextCursor: hasMore && last ? adminCursorEncode({ createdAt: last.created_at, id: last.id }) : null,
        pageSize: limit
      });
    } catch (error) { return infraError(res, error, "Could not load CastDoo community servers"); }
  }

  const communityServerMatch = url.pathname.match(/^\/api\/admin\/community\/servers\/([0-9a-f-]{36})(?:\/(members))?$/i);
  if (req.method === "GET" && communityServerMatch) {
    const serverId = communityServerMatch[1];
    try {
      const sql = communityDatabase();
      if (communityServerMatch[2] === "members") {
        const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit")) || 50));
        const cursor = adminCursorDecode(url.searchParams.get("cursor"));
        const cursorDate = cursor?.joinedAt && !Number.isNaN(Date.parse(cursor.joinedAt)) ? new Date(cursor.joinedAt).toISOString() : null;
        const cursorId = cursorDate && /^[0-9a-f-]{36}$/i.test(String(cursor.profileId || "")) ? String(cursor.profileId) : null;
        const rows = await sql.unsafe(
          `SELECT m.profile_id::text AS profile_id,m.nickname,m.joined_at,
            NULL::timestamptz AS last_seen_at,NULL::timestamptz AS timed_out_until,
            m.role_id::text AS role_id,COALESCE(r.name,'Member') AS role_name,COALESCE(r.color,'#A7B0C0') AS role_color,
            COALESCE(r.permissions,'[]'::jsonb) AS permissions
           FROM public.castdoo_registry_members m
           LEFT JOIN public.castdoo_registry_roles r ON r.server_id=m.server_id AND r.id=m.role_id
           WHERE m.server_id=$1::uuid AND ($2::timestamptz IS NULL OR (m.joined_at,m.profile_id)<($2::timestamptz,$3::text))
           ORDER BY m.joined_at DESC,m.profile_id DESC LIMIT $4`,
          [serverId, cursorDate, cursorId, limit + 1]
        );
        const hasMore = rows.length > limit;
        const page = rows.slice(0, limit);
        const profiles = await communityProfiles(page.map(row => row.profile_id));
        const members = page.map(row => ({
          ...row,
          profile: profiles.get(String(row.profile_id)) || null
        }));
        const last = page[page.length - 1];
        const countRows = await sql.unsafe("SELECT count(*)::int AS total FROM public.castdoo_registry_members WHERE server_id=$1::uuid", [serverId]);
        return send(res, 200, {
          serverId, total: Number(countRows[0]?.total || 0), members,
          nextCursor: hasMore && last ? adminCursorEncode({ joinedAt: last.joined_at, profileId: last.profile_id }) : null,
          pageSize: limit
        });
      }
      const rows = await sql.unsafe(
        `SELECT s.id::text AS id,s.slug,s.name,s.description,s.owner_profile_id::text AS owner_profile_id,
          s.visibility,s.discoverable,s.default_channel_id::text AS default_channel_id,
          s.member_count,s.settings,s.created_at,s.updated_at,
          (SELECT count(*)::int FROM public.castdoo_registry_members m WHERE m.server_id=s.id) AS actual_member_count
         FROM public.castdoo_registry_servers s WHERE s.id=$1::uuid AND s.deleted_at IS NULL LIMIT 1`,
        [serverId]
      );
      if (!rows.length) return send(res, 404, { error: "Community server not found" });
      const [categories, channels, roles, owners] = await Promise.all([
        sql.unsafe("SELECT id::text AS id,name,position,created_at FROM public.castdoo_registry_categories WHERE server_id=$1::uuid ORDER BY position,name", [serverId]),
        sql.unsafe("SELECT id::text AS id,category_id::text AS category_id,name,topic,channel_type,position,read_only,slow_mode_seconds,created_at FROM public.castdoo_registry_channels WHERE server_id=$1::uuid ORDER BY position,name", [serverId]),
        sql.unsafe("SELECT id::text AS id,name,color,position,permissions,is_system,created_at FROM public.castdoo_registry_roles WHERE server_id=$1::uuid ORDER BY position DESC,name", [serverId]),
        communityProfiles([rows[0].owner_profile_id])
      ]);
      const server = {
        ...rows[0],
        member_count: Number(rows[0].actual_member_count ?? rows[0].member_count ?? 0),
        owner: owners.get(String(rows[0].owner_profile_id)) || null,
        categories, channels, roles
      };
      return send(res, 200, { server });
    } catch (error) { return infraError(res, error, "Could not load community server details"); }
  }


  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/overview") {
    try {
      const [servers, configs, samples] = await Promise.all([
        infraSupabase("castdoo_infra_servers", { select: "*", order: "provider.asc,id.asc", limit: "100" }),
        infraSupabase("castdoo_party_routing_config", { select: "*", id: "eq.1", limit: "1" }),
        infraSupabase("castdoo_infra_metric_samples", { select: "server_id,captured_at,active_rooms,metadata", order: "captured_at.desc", limit: "200" })
      ]);
      const latest = new Map();
      for (const sample of samples) if (!latest.has(sample.server_id)) latest.set(sample.server_id, sample);
      const now = Date.now();
      // Stored metrics alone made every server appear UNKNOWN when no collector
      // had written a sample yet. Probe each configured Party endpoint so the
      // dashboard reflects current reachability independently of metric history.
      const liveChecks = await Promise.all(servers.map(async server => {
        const endpoint = String(server.endpoint || "").replace(/\/+$/, "");
        if (!endpoint.startsWith("https://")) return [server.id, { health: "unknown", error: "No HTTPS endpoint configured" }];
        const healthPath = server.id === "firebase-party-s4" ? "/health" : "/api/voice/health";
        try {
          const response = await fetch(endpoint + healthPath, {
            headers: { accept: "application/json" },
            signal: AbortSignal.timeout(5000)
          });
          if (!response.ok) return [server.id, { health: "unhealthy", error: "Health endpoint HTTP " + response.status }];
          const payload = await response.json().catch(() => ({}));
          if (server.id === "firebase-party-s4" && payload.partyS4Configured === false) {
            return [server.id, { health: "unhealthy", error: "Party S4 credentials are not configured" }];
          }
          return [server.id, { health: payload.ok === false ? "unhealthy" : "healthy", error: null }];
        } catch (error) {
          return [server.id, { health: "unknown", error: String(error.message || "Health probe timed out").slice(0, 120) }];
        }
      }));
      const healthByServer = new Map(liveChecks);
      const hydrated = servers.map(server => {
        const sample = latest.get(server.id);
        const stamp = sample ? Date.parse(sample.captured_at) : 0;
        const fresh = stamp > 0 && now - stamp < 180000;
        const live = healthByServer.get(server.id);
        return {
          ...server,
          health: live?.health || (fresh ? "healthy" : "unknown"),
          healthSource: live ? "live_probe" : (fresh ? "stored_metric" : "unknown"),
          healthError: live?.error || null,
          healthCheckedAt: new Date(now).toISOString(),
          roomCount: sample && sample.active_rooms != null ? Number(sample.active_rooms) : -1,
          lastMetricAt: sample?.captured_at || null
        };
      });
      const c = configs[0] || {};
      return send(res, 200, {
        servers: hydrated,
        config: {
          render_weight: Number(c.render_weight ?? 20),
          cloudflare_1_weight: Number(c.cloudflare_1_weight ?? 30),
          cloudflare_2_weight: Number(c.cloudflare_2_weight ?? 50),
          creation_paused: Boolean(c.creation_paused),
          auto_mode: Boolean(c.auto_mode)
        }
      });
    } catch (error) { return infraError(res, error, "Could not load infrastructure overview"); }
  }

  if (req.method === "PATCH" && url.pathname.startsWith("/api/admin/infrastructure/servers/")) {
    try {
      const id = decodeURIComponent(url.pathname.slice("/api/admin/infrastructure/servers/".length));
      if (!id || id.length > 120) return send(res, 400, { error: "Invalid server ID" });
      const input = await body(req);
      const patch = {};
      for (const key of ["enabled", "paused", "drain"]) if (typeof input[key] === "boolean") patch[key] = input[key];
      if (input.weight !== undefined) {
        const weight = Number(input.weight);
        if (!Number.isFinite(weight) || weight < 0 || weight > 100) return send(res, 400, { error: "Server weight must be between 0 and 100" });
        patch.weight = weight;
      }
      if (!Object.keys(patch).length) return send(res, 400, { error: "No supported server settings supplied" });
      patch.updated_at = new Date().toISOString();
      const rows = await infraSupabase("castdoo_infra_servers", { id: "eq." + id, select: "id,name,enabled,paused,drain,weight", limit: "1" }, "PATCH", patch);
      if (!rows.length) return send(res, 404, { error: "Server not found" });
      await infraSupabase("castdoo_infra_audit_logs", {}, "POST", {
        actor: "admin", action: "server.policy.updated", target_id: id, details: patch
      });
      return send(res, 200, { server: rows[0], note: "Server policy saved. New rooms follow it from now on." });
    } catch (error) { return infraError(res, error, "Could not update server policy"); }
  }

  if (req.method === "PUT" && url.pathname === "/api/admin/infrastructure/config") {
    try {
      const input = await body(req);
      const render = Number(input.render_weight), cf1 = Number(input.cloudflare_1_weight), cf2 = Number(input.cloudflare_2_weight);
      if (![render, cf1, cf2].every(Number.isFinite) || [render, cf1, cf2].some(v => v < 0 || v > 100) || Math.abs(render + cf1 + cf2 - 100) > 0.001) {
        return send(res, 400, { error: "Provider weights must be between 0 and 100 and total exactly 100." });
      }
      const patch = {
        render_weight: render, cloudflare_1_weight: cf1, cloudflare_2_weight: cf2,
        creation_paused: Boolean(input.creation_paused), auto_mode: Boolean(input.auto_mode),
        updated_by: "admin", updated_at: new Date().toISOString()
      };
      const rows = await infraSupabase("castdoo_party_routing_config", { id: "eq.1", select: "*", limit: "1" }, "PATCH", patch);
      if (!rows.length) return send(res, 409, { error: "Routing config row is missing; initialize castdoo_party_routing_config first." });
      await infraSupabase("castdoo_infra_audit_logs", {}, "POST", {
        actor: "admin", action: "routing.config.updated", target_id: "party", details: patch
      });
      return send(res, 200, { config: rows[0], note: "Routing policy saved." });
    } catch (error) { return infraError(res, error, "Could not save routing policy"); }
  }

  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/archives") {
    try {
      const archives = await infraSupabase("castdoo_infra_daily_archives", {
        select: "archive_date,generated_at,metric_count,telemetry_count,checksum_md5",
        order: "archive_date.desc", limit: "60"
      });
      return send(res, 200, { archives });
    } catch (error) { return infraError(res, error, "Could not load infrastructure archives"); }
  }

  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/export") {
    try {
      const day = String(url.searchParams.get("date") || new Date().toISOString().slice(0, 10));
      if (!/^\d{4}-\d{2}-\d{2}$/.test(day) || Number.isNaN(Date.parse(day + "T00:00:00Z"))) return send(res, 400, { error: "A valid YYYY-MM-DD date is required" });
      const serverId = String(url.searchParams.get("serverId") || "").slice(0, 120);
      const archiveRows = await infraSupabase("castdoo_infra_daily_archives", {
        select: "metric_rows,telemetry_rows", archive_date: "eq." + day, limit: "1"
      });
      let metricRows = [], telemetryRows = [];
      if (archiveRows.length) {
        metricRows = Array.isArray(archiveRows[0].metric_rows) ? archiveRows[0].metric_rows : [];
        telemetryRows = Array.isArray(archiveRows[0].telemetry_rows) ? archiveRows[0].telemetry_rows : [];
      } else {
        const start = new Date(day + "T00:00:00+05:30").toISOString();
        const end = new Date(new Date(day + "T00:00:00+05:30").getTime() + 86400000).toISOString();
        const metricParams = { select: "*", captured_at: "gte." + start, order: "captured_at.asc", limit: "10000" };
        const telemetryParams = { select: "*", created_at: "gte." + start, order: "created_at.asc", limit: "10000" };
        // PostgREST supports one range condition per column; apply the exclusive upper bound in memory.
        metricRows = await infraSupabase("castdoo_infra_metric_samples", metricParams);
        telemetryRows = await infraSupabase("castdoo_infra_telemetry_batches", telemetryParams);
        metricRows = metricRows.filter(row => row.captured_at < end);
        telemetryRows = telemetryRows.filter(row => row.created_at < end);
      }
      if (serverId) {
        metricRows = metricRows.filter(row => row.server_id === serverId);
        telemetryRows = telemetryRows.filter(row => row.server_id === serverId);
      }
      const columns = [
        "record_type","server_id","provider","account_slot","timestamp","cpu_percent","cpu_time_p50_us","cpu_time_p99_us",
        "memory_used_bytes","memory_limit_bytes","memory_percent","disk_used_bytes","disk_capacity_bytes","disk_percent",
        "requests","errors","latency_p50_ms","latency_p95_ms","network_in_bytes","network_out_bytes",
        "active_rooms","connected_members","room_poll_count","poll_window_seconds","stream_bytes","source","app_version","metadata"
      ];
      const csvCell = value => {
        const text = value == null ? "" : typeof value === "object" ? JSON.stringify(value) : String(value);
        return '"' + text.replace(/"/g, '""') + '"';
      };
      const records = [
        ...metricRows.map(row => ({
          record_type: "provider_metric", ...row, timestamp: row.captured_at
        })),
        ...telemetryRows.map(row => ({
          record_type: "app_telemetry", ...row, timestamp: row.created_at
        }))
      ].sort((a, b) => String(a.timestamp || "").localeCompare(String(b.timestamp || "")));
      const lines = [columns.join(",")];
      if (!records.length) {
        lines.push(csvCell("NO_DATA") + "," + columns.slice(1).map(() => '""').join(","));
      } else {
        for (const row of records) lines.push(columns.map(key => csvCell(row[key])).join(","));
      }
      const csv = "\uFEFF" + lines.join("\r\n") + "\r\n";
      const filename = "castdoo-infra-" + day + "-" + (serverId || "all-servers") + ".csv";
      res.writeHead(200, {
        "content-type": "text/csv; charset=utf-8",
        "content-disposition": 'attachment; filename="' + filename + '"',
        "content-length": Buffer.byteLength(csv, "utf8"),
        "cache-control": "no-store",
        "access-control-allow-origin": "*",
        "access-control-allow-headers": "content-type,authorization,x-admin-key",
        "access-control-allow-methods": "GET,POST,PATCH,PUT,DELETE,OPTIONS"
      });
      return res.end(csv);
    } catch (error) { return infraError(res, error, "Could not export infrastructure report"); }
  }

  if (req.method === "GET" && url.pathname === "/api/admin/infrastructure/metrics") {
    try {
      const minutes = infraRange(url.searchParams.get("range"));
      const since = new Date(Date.now() - minutes * 60000).toISOString();
      const fiveMinutesAgo = new Date(Date.now() - 5 * 60000).toISOString();
      const [servers, samples, telemetry] = await Promise.all([
        infraSupabase("castdoo_infra_servers", { select: "id,name,provider,account_slot,role,weight,enabled,paused,drain,metadata", order: "provider.asc,id.asc", limit: "100" }),
        infraSupabase("castdoo_infra_metric_samples", { select: "*", captured_at: "gte." + since, order: "captured_at.asc", limit: "10000" }),
        infraSupabase("castdoo_infra_telemetry_batches", { select: "*", created_at: "gte." + since, order: "created_at.asc", limit: "10000" })
      ]);
      const byServer = new Map();
      const getGroup = (id, provider, accountSlot) => {
        const key = id || provider || "unknown";
        if (!byServer.has(key)) byServer.set(key, { id: key, provider: provider || "unknown", account_slot: accountSlot || "", series: [], latest: {}, peaks: {} });
        return byServer.get(key);
      };
      for (const row of samples) {
        const group = getGroup(row.server_id, row.provider, row.account_slot);
        const metadata = row.metadata || {};
        group.series.push({ ...row, requests: metadata.requestsReported === false ? -1 : Number(row.requests || 0), errors: metadata.errorsReported === false ? -1 : Number(row.errors || 0) });
      }
      for (const row of telemetry) {
        const group = getGroup(row.server_id, row.provider, "");
        group.series.push({
          captured_at: row.created_at, requests: Number(row.request_count || 0), errors: Number(row.error_count || 0),
          latency_p50_ms: row.latency_p50_ms, latency_p95_ms: row.latency_p95_ms,
          active_rooms: row.active_rooms, room_poll_count: row.room_poll_count, stream_bytes: row.stream_bytes,
          metadata: { source: row.source || "app-telemetry", requestsReported: true, errorsReported: true }
        });
      }
      const serverMetrics = servers.map(server => {
        const group = byServer.get(server.id) || { series: [] };
        const series = group.series.sort((a, b) => String(a.captured_at || "").localeCompare(String(b.captured_at || "")));
        const latest = series[series.length - 1] || {};
        const valid = key => series.map(s => Number(s[key])).filter(v => Number.isFinite(v) && v >= 0);
        const peak = key => valid(key).length ? Math.max(...valid(key)) : -1;
        return {
          id: server.id, provider: server.provider, account_slot: server.account_slot,
          latest, series,
          peaks: {
            cpuPercent: peak("cpu_percent"), memoryPercent: peak("memory_percent"),
            activeRooms: peak("active_rooms")
          }
        };
      });
      const recentTelemetry = telemetry.filter(row => row.created_at >= fiveMinutesAgo);
      const recentSamples = samples.filter(row => row.captured_at >= fiveMinutesAgo);
      const sum = (rows, key) => rows.reduce((total, row) => total + Math.max(0, Number(row[key]) || 0), 0);
      const latestRooms = new Map();
      for (const row of [...samples].sort((a,b)=>String(b.captured_at).localeCompare(String(a.captured_at)))) {
        if (!latestRooms.has(row.server_id) && row.active_rooms != null) latestRooms.set(row.server_id, Number(row.active_rooms) || 0);
      }
      for (const row of [...telemetry].sort((a,b)=>String(b.created_at).localeCompare(String(a.created_at)))) {
        if (!latestRooms.has(row.server_id)) latestRooms.set(row.server_id, Number(row.active_rooms) || 0);
      }
      const mergedPerServer = (telemetryKey, sampleKey, reportedKey) => {
        const totals = new Map();
        for (const row of recentTelemetry) {
          const id = row.server_id || row.provider || "unknown";
          const item = totals.get(id) || { telemetry: 0, provider: 0 };
          item.telemetry += Math.max(0, Number(row[telemetryKey]) || 0);
          totals.set(id, item);
        }
        for (const row of recentSamples) {
          if (row.metadata?.[reportedKey] === false) continue;
          const id = row.server_id || row.provider || "unknown";
          const item = totals.get(id) || { telemetry: 0, provider: 0 };
          item.provider += Math.max(0, Number(row[sampleKey]) || 0);
          totals.set(id, item);
        }
        return [...totals.values()].reduce((total, item) => total + Math.max(item.telemetry, item.provider), 0);
      };
      const requests = mergedPerServer("request_count", "requests", "requestsReported");
      const errors = mergedPerServer("error_count", "errors", "errorsReported");
      const unattributedTelemetry = recentTelemetry.filter(row => !row.server_id);
      const unattributedRequests = sum(unattributedTelemetry, "request_count");
      const unattributedErrors = sum(unattributedTelemetry, "error_count");
      const lat50 = [...recentTelemetry, ...recentSamples].map(row => Number(row.latency_p50_ms)).filter(v => Number.isFinite(v) && v >= 0);
      const lat95 = [...recentTelemetry, ...recentSamples].map(row => Number(row.latency_p95_ms)).filter(v => Number.isFinite(v) && v >= 0);
      const pollCount = sum(recentTelemetry, "room_poll_count");
      const pollSeconds = recentTelemetry.reduce((total, row) => total + Math.max(1, Number(row.poll_window_seconds) || 60), 0);
      const providerConnections = {
        render: process.env.RENDER_API_KEY ? "API key configured · usage collector is not active" : "Add RENDER_API_KEY to enable Render metrics collection",
        cloudflare1: process.env.CLOUDFLARE_API_TOKEN_ACCOUNT_1 ? "API token configured · usage collector is not active" : "Add CLOUDFLARE_API_TOKEN_ACCOUNT_1",
        cloudflare2: process.env.CLOUDFLARE_API_TOKEN_ACCOUNT_2 ? "API token configured · usage collector is not active" : "Add CLOUDFLARE_API_TOKEN_ACCOUNT_2"
      };
      return send(res, 200, {
        status: samples.length || telemetry.length ? "Stored provider samples and app telemetry loaded" : "Waiting for provider samples and CastDoo app telemetry",
        generatedAt: Date.now(), sampleCount: samples.length + telemetry.length,
        metrics: {
          activeRooms: [...latestRooms.values()].reduce((a,b)=>a+b,0),
          requests5m: requests, errors5m: errors,
          pollsPerMinute: pollSeconds > 0 ? Math.round(pollCount / (pollSeconds / 60)) : 0,
          latencyP50Ms: lat50.length ? Math.round(lat50.reduce((a,b)=>a+b,0)/lat50.length) : -1,
          latencyP95Ms: lat95.length ? Math.max(...lat95) : -1,
          streamBytes5m: sum(recentTelemetry, "stream_bytes"),
          errorRatePercent: requests > 0 ? Number((errors / requests * 100).toFixed(2)) : 0,
          cpuPercent: -1, ramPercent: -1, storagePercent: -1
        },
        serverMetrics,
        telemetryCoverage: {
          unattributedBatches: unattributedTelemetry.length,
          unattributedRequests,
          unattributedErrors,
          note: "Android currently reports lobby-poll totals without a backend server ID. These are global app totals and are not assigned to individual servers."
        },
        providerConnections
      });
    } catch (error) { return infraError(res, error, "Could not load live infrastructure metrics"); }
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
      const deviceStats = await getPushDeviceStats(d);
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
        registeredUsers:deviceStats.registeredUsers,
        registeredDevices:deviceStats.registeredDevices,
        registeredPushTokens:deviceStats.registeredPushTokens,
        legacyPushTokens:deviceStats.legacyPushTokens,
        disabledPushTokens:deviceStats.disabledPushTokens,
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
      const [observedUsers,activeUsers24h,pushSent24h,pushFailed24h,reportsOpen,reports24h,hourlyRows] = await Promise.all([
        d.collection("app_users").countDocuments(),
        d.collection("app_users").countDocuments({lastSeenAt:{$gte:since}}),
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
      const pushDeviceStats = await getPushDeviceStats(d);
      let totalUsers = observedUsers;
      let totalUsersSource = "observed_app_sessions";
      try {
        const profiles = await infraSupabase("profiles", { select: "id", limit: "1000" });
        totalUsers = profiles.length;
        totalUsersSource = "supabase_profiles_firebase_plus_supabase";
      } catch (error) {
        console.error("analytics_unified_user_count_failed",error.message);
        if (SERVICE_ACCOUNT) {
          try {
            const count = await getFirestore().collection("users").count().get();
            totalUsers = count.data().count;
            totalUsersSource = "firebase_firestore_fallback";
          } catch (firebaseError) {
            console.error("analytics_firebase_user_count_failed",firebaseError.message);
          }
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
        totalUsers,totalUsersSource,observedUsers,activeUsers24h,
        registeredDevices:pushDeviceStats.registeredDevices,
        registeredPushTokens:pushDeviceStats.registeredPushTokens,
        legacyPushTokens:pushDeviceStats.legacyPushTokens,
        disabledPushTokens:pushDeviceStats.disabledPushTokens,
        registeredUsers:pushDeviceStats.registeredUsers,
        pushSent24h:pushSent24h[0]?.total||0,pushFailed24h:pushFailed24h[0]?.total||0,
        reportsOpen,reports24h,hourlyEvents
      });
    }
    if (req.method === "GET" && url.pathname === "/api/analytics/trends") {
      const requested = String(url.searchParams.get("range") || "7d");
      const days = requested === "30d" ? 30 : requested === "90d" ? 90 : 7;
      const now = new Date();
      const istNow = new Date(now.getTime() + 330 * 60 * 1000);
      const todayStart = new Date(Date.UTC(istNow.getUTCFullYear(), istNow.getUTCMonth(), istNow.getUTCDate()) - 330 * 60 * 1000);
      const start = new Date(todayStart.getTime() - (days - 1) * 86400000);
      const dayKey = field => ({ $dateToString: { format: "%Y-%m-%d", date: "$" + field, timezone: "Asia/Kolkata" } });
      const [newUserRows, eventRows, activeRows, eventTypeRows, reportRows, pushRows] = await Promise.all([
        d.collection("app_users").aggregate([
          { $match: { firstSeenAt: { $gte: start, $lte: now } } },
          { $group: { _id: dayKey("firstSeenAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: dayKey("createdAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("admin_events").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now }, uid: { $type: "string" } } },
          { $group: { _id: { day: dayKey("createdAt"), uid: "$uid" } } },
          { $group: { _id: "$_id.day", count: { $sum: 1 } } },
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
          { $group: { _id: dayKey("createdAt"), count: { $sum: 1 } } },
          { $sort: { _id: 1 } }
        ]).toArray(),
        d.collection("notification_campaigns").aggregate([
          { $match: { createdAt: { $gte: start, $lte: now } } },
          { $group: { _id: dayKey("createdAt"), sent: { $sum: { $ifNull: ["$sent", 0] } }, failed: { $sum: { $ifNull: ["$failed", 0] } } } },
          { $sort: { _id: 1 } }
        ]).toArray()
      ]);
      const byDay = rows => new Map(rows.map(row => [String(row._id), row]));
      const newUsers = byDay(newUserRows), events = byDay(eventRows), active = byDay(activeRows);
      const reports = byDay(reportRows), pushes = byDay(pushRows);
      const dayLabel = date => new Intl.DateTimeFormat("en-CA", {
        timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit"
      }).format(date);
      const series = Array.from({ length: days }, (_, index) => {
        const date = new Date(start.getTime() + index * 86400000);
        const key = dayLabel(date);
        return {
          date: key,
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
        range: requested, days, timezone: "Asia/Kolkata", generatedAt: now.toISOString(),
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
          pushSent: "Notification campaign deliveries recorded as sent during the selected period."
        }
      });
    }
    if (req.method === "GET" && url.pathname === "/api/admin/operations/rooms") {
      try {
        const servers = await infraSupabase("castdoo_infra_servers", {
          select: "id,name,provider,role,endpoint,enabled,paused,drain",
          order: "provider.asc,name.asc", limit: "100"
        });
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
        const rows = await infraSupabase("castdoo_infra_servers", {
          id: "eq." + serverId, select: "id,name,provider,endpoint", limit: "1"
        });
        const server = rows?.[0];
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
        await infraSupabase("castdoo_infra_audit_logs", {}, "POST", {
          actor: "admin_device", action: "party_room." + action,
          target_id: roomId, details: { serverId, provider: server.provider }
        }).catch(() => {});
        return send(res, 200, { ok: true, serverId, roomId, action, ...result });
      } catch (error) {
        return send(res, error.status || 500, { error: error.status ? error.message : "Room control action failed." });
      }
    }
    if (req.method === "GET" && url.pathname === "/api/admin/users") {
      try {
        const [profiles, firebaseRows, supabaseAuthRows] = await Promise.all([
          infraSupabase("profiles", {
            select: "id,auth_provider,auth_user_id,firebase_uid,public_id,username,display_name,avatar_url,is_online,last_seen_at,created_at",
            order: "created_at.desc", limit: "1000"
          }),
          (async () => {
            if (!SERVICE_ACCOUNT) return [];
            const all = [];
            let pageToken;
            do {
              const page = await getAuth().listUsers(1000, pageToken);
              all.push(...page.users);
              pageToken = page.pageToken;
            } while (pageToken && all.length < 10000);
            return all;
          })(),
          (async () => {
            if (!SUPABASE_URL || !SUPABASE_SERVICE_KEY) return [];
            const response = await fetch(SUPABASE_URL + "/auth/v1/admin/users?page=1&per_page=1000", {
              headers: {
                apikey: SUPABASE_SERVICE_KEY,
                authorization: "Bearer " + SUPABASE_SERVICE_KEY,
                accept: "application/json"
              },
              signal: AbortSignal.timeout(8000)
            });
            if (!response.ok) throw new Error("Supabase Auth directory returned HTTP " + response.status);
            const payload = await response.json();
            return Array.isArray(payload.users) ? payload.users : [];
          })()
        ]);

        const firebaseByUid = new Map(firebaseRows.map(user => [String(user.uid), user]));
        const supabaseByUid = new Map(supabaseAuthRows.map(user => [String(user.id), user]));
        const usersByIdentity = new Map();

        for (const user of firebaseRows) {
          usersByIdentity.set("f:" + user.uid, {
            uid: String(user.uid), firebaseUid: String(user.uid),
            supabaseId: "", supabaseAuthUid: "", profileId: "",
            authProvider: "firebase", email: String(user.email || ""),
            displayName: String(user.displayName || "CastDoo user"),
            username: "", avatarUrl: "", online: false,
            disabled: user.disabled === true,
            createdAt: user.metadata?.creationTime || "",
            lastSignInAt: user.metadata?.lastSignInTime || "",
            lastSeenAt: ""
          });
        }

        for (const profile of profiles || []) {
          const firebaseUid = String(profile.firebase_uid || "");
          const supabaseUid = String(profile.auth_user_id || "");
          const isFirebaseIdentity = Boolean(firebaseUid);
          const identityKey = isFirebaseIdentity ? "f:" + firebaseUid : "s:" + (supabaseUid || String(profile.id));
          const existing = usersByIdentity.get(identityKey) || {};
          const firebaseUser = firebaseUid ? firebaseByUid.get(firebaseUid) : null;
          const supabaseUser = supabaseUid ? supabaseByUid.get(supabaseUid) : null;
          const provider = String(profile.auth_provider || (firebaseUid ? "firebase" : "supabase")).toLowerCase();
          const email = String(firebaseUser?.email || supabaseUser?.email || existing.email || "").trim();
          const bannedUntil = supabaseUser?.banned_until ? Date.parse(supabaseUser.banned_until) : 0;
          usersByIdentity.set(identityKey, {
            ...existing,
            uid: firebaseUid || supabaseUid || String(profile.id || ""),
            firebaseUid: firebaseUid || existing.firebaseUid || "",
            supabaseId: String(profile.public_id || existing.supabaseId || ""),
            supabaseAuthUid: supabaseUid || existing.supabaseAuthUid || "",
            profileId: String(profile.id || existing.profileId || ""),
            authProvider: provider,
            email,
            displayName: String(firebaseUser?.displayName || profile.display_name || profile.username || existing.displayName || "CastDoo user"),
            username: String(profile.username || ""),
            avatarUrl: String(profile.avatar_url || ""),
            online: profile.is_online === true,
            disabled: firebaseUser ? firebaseUser.disabled === true : (bannedUntil > Date.now()),
            createdAt: existing.createdAt || profile.created_at || "",
            lastSignInAt: firebaseUser?.metadata?.lastSignInTime || existing.lastSignInAt || "",
            lastSeenAt: profile.last_seen_at || existing.lastSeenAt || ""
          });
        }

        const users = [...usersByIdentity.values()].slice(0, 1000).map(user => ({
          ...user,
          // Backward-compatible field names consumed by existing Admin APK builds.
          id: user.profileId || user.uid,
          publicId: user.supabaseId || "",
          authUserId: user.supabaseAuthUid || "",
          isOnline: user.online === true
        }));
        return send(res, 200, {
          users, count: users.length,
          providers: {
            firebase: Boolean(SERVICE_ACCOUNT),
            supabase: Boolean(SUPABASE_URL && SUPABASE_SERVICE_KEY)
          },
          source: "firebase_auth_plus_supabase_auth_deduplicated_by_firebase_uid"
        });
      } catch (error) {
        console.error("admin_users_list_failed", error.message);
        return send(res, error.status || 502, {
          error: error.status ? error.message : "Could not load the unified CastDoo account directory."
        });
      }
    }

    const adminUserPrefix = "/api/admin/users/";
    const adminUserMatch = url.pathname.startsWith(adminUserPrefix) ? [null, url.pathname.slice(adminUserPrefix.length)] : null;
    if (req.method === "PATCH" && adminUserMatch) {
      try {
        const targetId = decodeURIComponent(adminUserMatch[1]);
        const input = await body(req);
        if (typeof input.disabled !== "boolean") {
          return send(res, 400, { error: "A disabled true or false value is required." });
        }

        let firebaseTarget = null;
        if (SERVICE_ACCOUNT) {
          try { firebaseTarget = await getAuth().getUser(targetId); } catch {}
        }

        let profile = null;
        if (!firebaseTarget) {
          const byFirebase = await infraSupabase("profiles", {
            select: "id,auth_provider,auth_user_id,firebase_uid,public_id",
            firebase_uid: "eq." + targetId, limit: "1"
          });
          const bySupabase = byFirebase?.length ? byFirebase : await infraSupabase("profiles", {
            select: "id,auth_provider,auth_user_id,firebase_uid,public_id",
            auth_user_id: "eq." + targetId, limit: "1"
          });
          profile = bySupabase?.[0] || null;
        }

        const targetEmail = String(firebaseTarget?.email || "").trim().toLowerCase();
        const ownerEmails = new Set(["mranit66@gmail.com", "firegamingugw@gmail.com"]);
        if (input.disabled && targetEmail && ownerEmails.has(targetEmail)) {
          return send(res, 403, { error: "Owner/admin accounts cannot be suspended from this panel." });
        }

        let result;
        if (firebaseTarget) {
          const updated = await getAuth().updateUser(targetId, { disabled: input.disabled });
          result = { uid: updated.uid, disabled: updated.disabled === true, provider: "firebase" };
        } else if (profile?.auth_user_id && SUPABASE_URL && SUPABASE_SERVICE_KEY) {
          const response = await fetch(SUPABASE_URL + "/auth/v1/admin/users/" + encodeURIComponent(String(profile.auth_user_id)), {
            method: "PUT",
            headers: {
              apikey: SUPABASE_SERVICE_KEY,
              authorization: "Bearer " + SUPABASE_SERVICE_KEY,
              "content-type": "application/json",
              accept: "application/json"
            },
            body: JSON.stringify({ ban_duration: input.disabled ? "876000h" : "none" }),
            signal: AbortSignal.timeout(8000)
          });
          const payload = await response.json().catch(() => ({}));
          if (!response.ok) throw Object.assign(new Error(payload.msg || payload.message || "Supabase account status update failed (" + response.status + ")."), { status: response.status });
          result = { uid: String(profile.auth_user_id), disabled: input.disabled, provider: "supabase" };
        } else {
          return send(res, 404, { error: "Account identity was not found in Firebase Auth or Supabase Auth." });
        }

        const d = await database();
        await d.collection("admin_audit_logs").insertOne({
          action: input.disabled ? "user.suspended" : "user.restored",
          targetUid: result.uid, provider: result.provider, createdAt: new Date()
        });
        return send(res, 200, result);
      } catch (error) {
        console.error("admin_user_status_update_failed", error.message);
        return send(res, error.status || 500, {
          error: error.status ? error.message : "Could not update the account status."
        });
      }
    }

    if (req.method === "GET" && url.pathname === "/api/admin/devices") {
      const activeFilter = {
        enabled: true,
        $or: [
          { transport: "fcm", token: { $type: "string" } },
          { transport: "unifiedpush", endpoint: { $type: "string" }, "keys.p256dh": { $type: "string" }, "keys.auth": { $type: "string" } }
        ]
      };
      const [rows, deviceStats] = await Promise.all([
        d.collection("push_devices").find(activeFilter).sort({updatedAt:-1}).limit(200).toArray(),
        getPushDeviceStats(d)
      ]);
      const seen = new Set();
      const devices = rows.filter(device => {
        const key = device.installationId
          ? "install:" + String(device.installationId)
          : "legacy-token:" + String(device.token || device.endpoint || device._id);
        if (seen.has(key)) return false;
        seen.add(key);
        return true;
      }).map(device => ({
        uid:device.uid,installationId:device.installationId || null,
        platform:device.platform||"android",transport:device.transport==="fcm"?"FCM":"UnifiedPush",
        enabled:true,createdAt:device.createdAt||null,
        updatedAt:device.updatedAt||null,lastSeenAt:device.lastSeenAt||null
      }));
      return send(res,200,{
        devices,
        total:devices.length,
        knownInstallations:deviceStats.registeredDevices,
        registeredAccounts:deviceStats.registeredUsers,
        activePushTokens:deviceStats.registeredPushTokens,
        legacyActiveTokens:deviceStats.legacyPushTokens,
        disabledTokens:deviceStats.disabledPushTokens
      });
    }
    if (req.method === "GET" && url.pathname === "/api/admin/reports") {
      const reports = await d.collection("support_reports").find({}).sort({createdAt:-1}).limit(100).toArray();
      return send(res,200,{reports:reports.map(({_id,...report})=>report)});
    }
    if (req.method === "GET" && url.pathname === "/api/admin/campaigns") {
      const campaigns = await d.collection("notification_campaigns").find({}).sort({createdAt:-1}).limit(50).toArray();
      return send(res,200,{campaigns:campaigns.map(({_id,...campaign})=>campaign)});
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
const server = http.createServer((req,res)=>handler(req,res).catch(error=>{
  console.error("request_handler_error", error);
  if (!res.headersSent) send(res,500,{error:"Internal server error"});
  else if (!res.writableEnded) res.end();
}));
partyS4Transport?.attach(server);
server.listen(PORT,"0.0.0.0",()=>console.log("StreamForge Admin API listening on",PORT));
process.on("SIGTERM",async()=>{if(client) await client.close();process.exit(0);});
