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
      db.collection("beta_testers").createIndex({ uid: 1 }, { unique: true }),
      db.collection("beta_testers").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("beta_test_sessions").createIndex({ sessionId: 1, uid: 1 }, { unique: true }),
      db.collection("beta_test_sessions").createIndex({ uid: 1, startedAt: -1 }),
      db.collection("beta_test_sessions").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("beta_test_daily").createIndex({ uid: 1, day: 1 }, { unique: true }),
      db.collection("beta_test_daily").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("beta_test_events").createIndex({ uid: 1, createdAt: -1 }),
      db.collection("beta_test_events").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
      db.collection("admin_events").createIndex({ expiresAt: 1 }, { expireAfterSeconds: 0 }),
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
      await d.collection("admin_devices").insertOne({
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
      const uid = identity.uid;
      const action = ["start","heartbeat","end"].includes(String(input.action || "start")) ? String(input.action || "start") : "start";
      const sessionId = String(input.sessionId || crypto.randomUUID()).slice(0,100);
      const platform = String(input.platform || "android").slice(0,24);
      const device = String(input.device || "").slice(0,120);
      const appVersion = String(input.appVersion || "").slice(0,40);
      const versionCode = Math.max(0, Math.min(2147483647, Number(input.versionCode) || 0));
      const delta = Math.max(0, Math.min(90, Math.floor(Number(input.activeSecondsDelta) || 0)));
      const day = now.toISOString().slice(0,10);
      const previous = await d.collection("app_users").findOne({uid},{projection:{lastSeenAt:1}});
      await d.collection("app_users").updateOne(
        {uid},
        {$set:{uid,platform,lastSeenAt:now},$setOnInsert:{firstSeenAt:now}},
        {upsert:true}
      );
      if (versionCode <= 0) return send(res,200,{tracked:true,betaEligible:false,source:"legacy_app_session"});
      let expiresAt;
      if (action === "start") {
        const activeWindow = await d.collection("beta_testers").find({expiresAt:{$gt:now}}).sort({firstBetaLoginAt:1}).limit(1).next();
        if (activeWindow?.expiresAt) {
          expiresAt = activeWindow.expiresAt;
        } else {
          await Promise.all([
            d.collection("beta_testers").deleteMany({expiresAt:{$lte:now}}),
            d.collection("beta_test_sessions").deleteMany({expiresAt:{$lte:now}}),
            d.collection("beta_test_daily").deleteMany({expiresAt:{$lte:now}}),
            d.collection("beta_test_events").deleteMany({expiresAt:{$lte:now}})
          ]);
          expiresAt = new Date(now.getTime() + 20 * 24 * 60 * 60 * 1000);
        }
      } else {
        const activeTester = await d.collection("beta_testers").findOne({uid,expiresAt:{$gt:now}},{projection:{expiresAt:1}});
        if (!activeTester) return send(res,200,{tracked:false,betaWindowExpired:true,retentionDays:20});
        expiresAt = activeTester.expiresAt;
      }
      await d.collection("beta_testers").updateOne(
        {uid},
        {$set:{uid,email:String(identity.email || "").slice(0,200),displayName:String(identity.name || identity.email?.split("@")[0] || "CastDoo Tester").slice(0,100),platform,device,appVersion,versionCode,lastSeenAt:now,expiresAt},
         $setOnInsert:{firstSeenAt:now,firstBetaLoginAt:now}},
        {upsert:true}
      );
      if (action === "start") {
        await d.collection("beta_test_sessions").updateOne(
          {sessionId,uid},
          {$set:{lastHeartbeatAt:now,status:"active",device,platform,appVersion,versionCode,expiresAt},
           $setOnInsert:{sessionId,uid,startedAt:now,activeSeconds:0}},
          {upsert:true}
        );
        await d.collection("beta_test_daily").updateOne(
          {uid,day},
          {$inc:{sessions:1},$set:{lastActiveAt:now,expiresAt},$setOnInsert:{uid,day,activeSeconds:0,streamStarts:0,recordingStarts:0,screenShareStarts:0,partyJoins:0,featureOpens:0,skippedSteps:0}},
          {upsert:true}
        );
        await d.collection("beta_test_events").insertOne({uid,sessionId,type:"app_open",createdAt:now,expiresAt,metadata:{appVersion,versionCode,device}});
      } else {
        await d.collection("beta_test_sessions").updateOne(
          {sessionId,uid},
          {$inc:{activeSeconds:delta},$set:{lastHeartbeatAt:now,status:action === "end" ? "ended" : "active",...(action === "end" ? {endedAt:now} : {}),expiresAt}}
        );
        if (delta > 0) await d.collection("beta_test_daily").updateOne(
          {uid,day},
          {$inc:{activeSeconds:delta},$set:{lastActiveAt:now,expiresAt},$setOnInsert:{uid,day,sessions:0,streamStarts:0,recordingStarts:0,screenShareStarts:0,partyJoins:0,featureOpens:0}},
          {upsert:true}
        );
      }
      const lastSeen = previous?.lastSeenAt ? new Date(previous.lastSeenAt).getTime() : 0;
      if (!lastSeen || now.getTime() - lastSeen >= 10 * 60 * 1000) {
        await d.collection("admin_events").insertOne({type:"app.session",uid,platform,createdAt:now,expiresAt});
      }
      return send(res,200,{tracked:true,action,sessionId,retentionDays:20,source:"authenticated_beta_usage"});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"App session tracking failed"}); }
  }
  if (req.method === "POST" && url.pathname === "/api/usage/event") {
    try {
      const identity = await firebaseUser(req);
      if (!identity?.uid) return send(res,SERVICE_ACCOUNT ? 401 : 503,{error:SERVICE_ACCOUNT ? "Sign in required" : "Firebase Admin credentials are missing on the server."});
      const input = await body(req);
      const allowed = new Set(["stream_start","stream_end","recording_start","recording_end","screen_share_start","screen_share_end","party_join","party_leave","feature_open","feedback_sent","skip_step"]);
      const type = String(input.type || "");
      if (!allowed.has(type)) return send(res,400,{error:"Unsupported beta testing event"});
      const d = await database();
      const now = new Date();
      const uid = identity.uid;
      const activeTester = await d.collection("beta_testers").findOne({uid,expiresAt:{$gt:now}},{projection:{expiresAt:1}});
      if (!activeTester) return send(res,200,{tracked:false,betaWindowExpired:true,retentionDays:20});
      const day = now.toISOString().slice(0,10);
      const expiresAt = activeTester.expiresAt;
      const metadata = input.metadata && typeof input.metadata === "object" ? input.metadata : {};
      const safeMetadata = {
        feature:String(metadata.feature || "").slice(0,60),
        reason:String(metadata.reason || "").slice(0,100),
        build:String(metadata.build || "").slice(0,40)
      };
      await d.collection("beta_test_events").insertOne({uid,sessionId:String(input.sessionId || "").slice(0,100),type,createdAt:now,expiresAt,metadata:safeMetadata});
      const counter = ({stream_start:"streamStarts",recording_start:"recordingStarts",screen_share_start:"screenShareStarts",party_join:"partyJoins",feature_open:"featureOpens",skip_step:"skippedSteps"})[type];
      if (counter) await d.collection("beta_test_daily").updateOne(
        {uid,day},
        {$inc:{[counter]:1},$set:{lastActiveAt:now,expiresAt},$setOnInsert:{uid,day,activeSeconds:0,sessions:0}},
        {upsert:true}
      );
      await d.collection("beta_testers").updateOne({uid},{$set:{lastSeenAt:now,expiresAt}});
      return send(res,201,{tracked:true,type,retentionDays:20});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Beta event tracking failed"}); }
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
  const infraRange = value => ({ "1h": 60, "24h": 1440, "7d": 10080, "30d": 43200 }[value] || 1440);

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
      const hydrated = servers.map(server => {
        const sample = latest.get(server.id);
        const stamp = sample ? Date.parse(sample.captured_at) : 0;
        const fresh = stamp > 0 && now - stamp < 180000;
        return {
          ...server,
          health: fresh ? "healthy" : "unknown",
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
      const lat50 = [...recentTelemetry, ...recentSamples].map(row => Number(row.latency_p50_ms)).filter(v => Number.isFinite(v) && v >= 0);
      const lat95 = [...recentTelemetry, ...recentSamples].map(row => Number(row.latency_p95_ms)).filter(v => Number.isFinite(v) && v >= 0);
      const pollCount = sum(recentTelemetry, "room_poll_count");
      const pollSeconds = recentTelemetry.reduce((total, row) => total + Math.max(1, Number(row.poll_window_seconds) || 60), 0);
      const providerConnections = {
        render: process.env.RENDER_API_KEY ? "API key configured · provider samples depend on collector" : "Add RENDER_API_KEY to enable Render metrics collection",
        cloudflare1: process.env.CLOUDFLARE_API_TOKEN_ACCOUNT_1 ? "API token configured · provider samples depend on collector" : "Add CLOUDFLARE_API_TOKEN_ACCOUNT_1",
        cloudflare2: process.env.CLOUDFLARE_API_TOKEN_ACCOUNT_2 ? "API token configured · provider samples depend on collector" : "Add CLOUDFLARE_API_TOKEN_ACCOUNT_2"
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
        serverMetrics, providerConnections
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
    if (req.method === "GET" && url.pathname === "/api/admin/testing/overview") {
    try {
      const d = await database();
      const now = new Date();
      const [testers,sessions,daily] = await Promise.all([
        d.collection("beta_testers").find({expiresAt:{$gt:now}}).sort({firstSeenAt:1}).limit(1000).toArray(),
        d.collection("beta_test_sessions").find({expiresAt:{$gt:now}}).sort({startedAt:-1}).limit(5000).toArray(),
        d.collection("beta_test_daily").find({expiresAt:{$gt:now}}).sort({day:-1}).limit(20000).toArray()
      ]);
      const start = testers.map(t=>new Date(t.firstBetaLoginAt || t.firstSeenAt || now)).sort((a,b)=>a-b)[0] || null;
      const currentDay = start ? Math.min(20,Math.max(1,Math.floor((now.getTime()-start.getTime())/86400000)+1)) : 0;
      const today = now.toISOString().slice(0,10);
      const activeToday = new Set(daily.filter(row=>row.day===today && (row.activeSeconds>0 || row.sessions>0)).map(row=>row.uid)).size;
      const byUid = new Map();
      for (const row of daily) {
        const v=byUid.get(row.uid)||{activeSeconds:0,sessions:0,streamStarts:0,recordingStarts:0,screenShareStarts:0,partyJoins:0,featureOpens:0,skippedSteps:0,daysActive:0,lastActiveAt:null};
        v.activeSeconds+=Number(row.activeSeconds)||0; v.sessions+=Number(row.sessions)||0;
        for (const k of ["streamStarts","recordingStarts","screenShareStarts","partyJoins","featureOpens","skippedSteps"]) v[k]+=Number(row[k])||0;
        if ((Number(row.activeSeconds)||0)>0 || (Number(row.sessions)||0)>0) v.daysActive++;
        if (!v.lastActiveAt || new Date(row.lastActiveAt||0)>new Date(v.lastActiveAt)) v.lastActiveAt=row.lastActiveAt;
        byUid.set(row.uid,v);
      }
      const recentSessions = sessions.filter(s=>now.getTime()-new Date(s.startedAt||now).getTime()<=86400000);
      return send(res,200,{status:testers.length===0?"WAITING":currentDay>=20?"REVIEW":"LIVE",cooldownDays:2,currentDay,totalDays:20,testerCount:testers.length,targetTesters:12,activeToday,sessionCount24h:recentSessions.length,
        totalActiveSeconds:[...byUid.values()].reduce((n,v)=>n+v.activeSeconds,0),
        testers:testers.map(t=>({uid:t.uid,email:t.email||"",displayName:t.displayName||"CastDoo Tester",device:t.device||"",appVersion:t.appVersion||"",versionCode:t.versionCode||0,firstSeenAt:t.firstSeenAt||null,firstBetaLoginAt:t.firstBetaLoginAt||null,lastSeenAt:t.lastSeenAt||null,...(byUid.get(t.uid)||{activeSeconds:0,sessions:0,streamStarts:0,recordingStarts:0,screenShareStarts:0,partyJoins:0,featureOpens:0,skippedSteps:0,daysActive:0,lastActiveAt:null})}))
      });
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Beta testing dashboard unavailable"}); }
  }
  const betaTesterDetail = url.pathname.match(/^\/api\/admin\/testing\/testers\/([^/]+)$/);
  if (req.method === "GET" && betaTesterDetail) {
    try {
      const d = await database();
      const uid=decodeURIComponent(betaTesterDetail[1]);
      const now=new Date();
      const [tester,sessions,daily,events]=await Promise.all([
        d.collection("beta_testers").findOne({uid,expiresAt:{$gt:now}}),
        d.collection("beta_test_sessions").find({uid,expiresAt:{$gt:now}}).sort({startedAt:-1}).limit(500).toArray(),
        d.collection("beta_test_daily").find({uid,expiresAt:{$gt:now}}).sort({day:-1}).limit(20).toArray(),
        d.collection("beta_test_events").find({uid,expiresAt:{$gt:now}}).sort({createdAt:-1}).limit(500).toArray()
      ]);
      if (!tester) return send(res,404,{error:"Beta tester not found"});
      const dayMap=new Map(daily.map(row=>[row.day,row]));
      const start=new Date(tester.firstBetaLoginAt||tester.firstSeenAt||now);
      const history=Array.from({length:20},(_,i)=>{
        const date=new Date(start); date.setUTCDate(date.getUTCDate()+i); const key=date.toISOString().slice(0,10); const row=dayMap.get(key);
        return {day:key,dayNumber:i+1,activeSeconds:Number(row?.activeSeconds)||0,sessions:Number(row?.sessions)||0,streamStarts:Number(row?.streamStarts)||0,recordingStarts:Number(row?.recordingStarts)||0,screenShareStarts:Number(row?.screenShareStarts)||0,partyJoins:Number(row?.partyJoins)||0,featureOpens:Number(row?.featureOpens)||0,skippedSteps:Number(row?.skippedSteps)||0,status:key>now.toISOString().slice(0,10)?"UPCOMING":row && ((row.activeSeconds||0)>0||(row.sessions||0)>0)?"ACTIVE":"SKIPPED"};
      });
      return send(res,200,{tester:{uid:tester.uid,email:tester.email||"",displayName:tester.displayName||"CastDoo Tester",device:tester.device||"",appVersion:tester.appVersion||"",versionCode:tester.versionCode||0,firstSeenAt:tester.firstSeenAt||null,firstBetaLoginAt:tester.firstBetaLoginAt||null,lastSeenAt:tester.lastSeenAt||null},sessions:sessions.map(s=>{const stale=!s.endedAt && now.getTime()-new Date(s.lastHeartbeatAt||s.startedAt||now).getTime()>120000;return {sessionId:s.sessionId,startedAt:s.startedAt,endedAt:s.endedAt|| (stale?s.lastHeartbeatAt:null),lastHeartbeatAt:s.lastHeartbeatAt||null,activeSeconds:Number(s.activeSeconds)||0,status:s.endedAt?"ended":stale?"interrupted":"active",device:s.device||"",appVersion:s.appVersion||""};}),daily:history,events:events.map(e=>({type:e.type,createdAt:e.createdAt,metadata:e.metadata||{}}))});
    } catch(error) { return send(res,error.status||500,{error:error.status?error.message:"Tester details unavailable"}); }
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
