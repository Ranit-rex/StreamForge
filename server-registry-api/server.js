import http from "node:http";
import {
  S3Client,
  GetObjectCommand,
  PutObjectCommand,
  HeadObjectCommand,
  ListObjectsV2Command
} from "@aws-sdk/client-s3";

const PORT = Number(process.env.PORT || 3000);
const BUCKET = (process.env.R2_BUCKET || "castdoo-server-registry").trim();
const ACCOUNT_ID = (process.env.R2_ACCOUNT_ID || "").trim();
const ACCESS_KEY_ID = (process.env.R2_ACCESS_KEY_ID || "").trim();
const SECRET_ACCESS_KEY = (process.env.R2_SECRET_ACCESS_KEY || "").trim();
const ADMIN_KEY = (process.env.SERVER_REGISTRY_ADMIN_KEY || "").trim();
const SUPABASE_URL = "https://gpqvxqtqqsqfheecermk.supabase.co";
const SUPABASE_ANON_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr";
const NEON_REGISTRY_URL = "https://br-dry-hill-bivm7x3v-castdooregistry.compute.c-5.ap-southeast-1.aws.neon.tech/";

if (!ACCOUNT_ID || !ACCESS_KEY_ID || !SECRET_ACCESS_KEY) {
  throw new Error("R2_ACCOUNT_ID, R2_ACCESS_KEY_ID and R2_SECRET_ACCESS_KEY are required.");
}

const s3 = new S3Client({
  region: "auto",
  endpoint: `https://${ACCOUNT_ID}.r2.cloudflarestorage.com`,
  credentials: { accessKeyId: ACCESS_KEY_ID, secretAccessKey: SECRET_ACCESS_KEY }
});

const REGISTRY_KEY = "registry/servers.json";
const DEFAULT_SERVER = {
  id: "castdoo-community",
  name: "CastDoo Community",
  description: "The official CastDoo community. Meet creators, share streams and chat.",
  iconUrl: null,
  bannerUrl: null,
  visibility: "public",
  discoverable: true,
  createdBy: null,
  systemSeeded: true,
  memberCount: 0,
  verificationLevel: "low",
  defaultChannelId: "general",
  roles: [
    { id: "owner", name: "Owner", color: "#F5B942", position: 100, permissions: ["*"] },
    { id: "admin", name: "Admin", color: "#E879F9", position: 80, permissions: ["server.manage", "channels.manage", "roles.manage", "members.manage", "messages.moderate", "invites.manage"] },
    { id: "moderator", name: "Moderator", color: "#60A5FA", position: 60, permissions: ["messages.delete", "members.timeout", "members.kick", "reports.review"] },
    { id: "member", name: "Member", color: "#A7B0C0", position: 10, permissions: ["channels.view", "messages.read", "messages.send", "reactions.add", "voice.join"] }
  ],
  categories: [
    {
      id: "start-here",
      name: "START HERE",
      position: 0,
      channels: [
        { id: "welcome", name: "welcome", type: "text", topic: "Say hello and learn about CastDoo.", position: 0, readOnly: true },
        { id: "announcements", name: "announcements", type: "announcement", topic: "Official CastDoo updates.", position: 1, readOnly: true },
        { id: "rules", name: "rules", type: "text", topic: "Community guidelines and safety.", position: 2, readOnly: true }
      ]
    },
    {
      id: "community",
      name: "COMMUNITY",
      position: 1,
      channels: [
        { id: "general", name: "general", type: "text", topic: "Chat with the CastDoo community.", position: 0, readOnly: false },
        { id: "introductions", name: "introductions", type: "text", topic: "Introduce yourself to the community.", position: 1, readOnly: false },
        { id: "creator-showcase", name: "creator-showcase", type: "text", topic: "Share your streams and creator work.", position: 2, readOnly: false },
        { id: "clips-and-media", name: "clips-and-media", type: "media", topic: "Share highlights and moments.", position: 3, readOnly: false }
      ]
    },
    {
      id: "hangout",
      name: "HANGOUT",
      position: 2,
      channels: [
        { id: "voice-lounge", name: "Voice Lounge", type: "voice", topic: "Hang out with the community.", position: 0, userLimit: 0 }
      ]
    }
  ],
  settings: {
    defaultRoleId: "member",
    allowMemberInvites: true,
    requireInviteApproval: false,
    slowModeSeconds: 0,
    mediaUploadsEnabled: true,
    voiceEnabled: true,
    notifications: { announcements: true, mentions: true, allMessages: false },
    moderation: { profanityFilter: false, spamProtection: true, raidProtection: true, reportEnabled: true }
  },
  guidelines: [
    "Be respectful. Harassment, hate and threats are not allowed.",
    "Do not spam, scam, impersonate or share malicious links.",
    "Post in the appropriate channel and respect creator boundaries.",
    "Use report tools for problems; do not start public pile-ons."
  ],
  createdAt: "2026-12-12T00:00:00.000Z",
  updatedAt: "2026-12-12T00:00:00.000Z",
  schemaVersion: 1
};

function send(res, status, payload) {
  res.writeHead(status, {
    "content-type": "application/json; charset=utf-8",
    "cache-control": "no-store",
    "access-control-allow-origin": "*",
    "access-control-allow-headers": "content-type,authorization,apikey,x-server-registry-key",
    "access-control-allow-methods": "GET,POST,DELETE,OPTIONS"
  });
  res.end(JSON.stringify(payload));
}

async function readBody(req) {
  let raw = "";
  for await (const chunk of req) {
    raw += chunk;
    if (raw.length > 30000) throw Object.assign(new Error("Request body too large"), { status: 413 });
  }
  return raw ? JSON.parse(raw) : {};
}

async function objectExists(key) {
  try {
    await s3.send(new HeadObjectCommand({ Bucket: BUCKET, Key: key }));
    return true;
  } catch (error) {
    if (error?.$metadata?.httpStatusCode === 404 || error?.name === "NotFound" || error?.name === "NoSuchKey") return false;
    throw error;
  }
}

async function readJson(key) {
  const result = await s3.send(new GetObjectCommand({ Bucket: BUCKET, Key: key }));
  return JSON.parse(await result.Body.transformToString());
}

async function writeJson(key, value) {
  await s3.send(new PutObjectCommand({
    Bucket: BUCKET,
    Key: key,
    Body: JSON.stringify(value, null, 2),
    ContentType: "application/json; charset=utf-8",
    CacheControl: "no-store"
  }));
}

async function ensureSeed() {
  const detailKey = "servers/castdoo-community.json";
  if (!(await objectExists(detailKey))) await writeJson(detailKey, DEFAULT_SERVER);
  let registry;
  if (await objectExists(REGISTRY_KEY)) {
    registry = await readJson(REGISTRY_KEY);
  } else {
    registry = { schemaVersion: 1, servers: [], updatedAt: new Date().toISOString() };
  }
  if (!Array.isArray(registry.servers)) registry.servers = [];
  if (!registry.servers.some(server => server.id === DEFAULT_SERVER.id)) {
    registry.servers.push({
      id: DEFAULT_SERVER.id,
      name: DEFAULT_SERVER.name,
      description: DEFAULT_SERVER.description,
      iconUrl: DEFAULT_SERVER.iconUrl,
      visibility: DEFAULT_SERVER.visibility,
      discoverable: DEFAULT_SERVER.discoverable,
      memberCount: 0,
      defaultChannelId: DEFAULT_SERVER.defaultChannelId,
      createdAt: DEFAULT_SERVER.createdAt
    });
    registry.updatedAt = new Date().toISOString();
    await writeJson(REGISTRY_KEY, registry);
  }
}


function messagePrefix(serverId, channelId) {
  return "servers/" + serverId + "/channels/" + channelId + "/messages/";
}
function validUuid(value) { return /^[0-9a-f-]{36}$/i.test(value || ""); }
async function castdooAction(action, serverId, token, extra = {}) {
  const response = await fetch(SUPABASE_URL + "/functions/v1/castdoo-servers", {
    method: "POST",
    headers: { "content-type": "application/json", apikey: SUPABASE_ANON_KEY, authorization: "Bearer " + token },
    body: JSON.stringify({ action, server_id: serverId, ...extra })
  });
  const data = await response.json().catch(() => ({ ok: false, error: "CASTDOO_RESPONSE_INVALID" }));
  if (!response.ok || !data.ok) throw new Error(data.error || "CASTDOO_AUTHORIZATION_FAILED");
  return data;
}
async function neonAction(action, serverId, token, extra = {}) {
  const response = await fetch(NEON_REGISTRY_URL, {
    method: "POST",
    headers: { "content-type": "application/json", authorization: "Bearer " + token },
    body: JSON.stringify({ action, server_id: serverId, ...extra })
  });
  const data = await response.json().catch(() => ({ ok: false, error: "NEON_REGISTRY_INVALID_RESPONSE" }));
  if (!response.ok || !data.ok) throw new Error(data.error || "NEON_REGISTRY_FAILED");
  return data;
}
async function getIdentity(token) {
  const response = await fetch(SUPABASE_URL + "/functions/v1/castdoo-neon-identity", {
    method: "POST",
    headers: { apikey: SUPABASE_ANON_KEY, authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({})
  });
  const data = await response.json().catch(() => ({ ok: false, error: "IDENTITY_RESPONSE_INVALID" }));
  if (!response.ok || !data.ok || !data.profile?.id) throw new Error(data.error || "INVALID_TOKEN");
  return data.profile;
}
async function readR2Json(key) {
  const result = await s3.send(new GetObjectCommand({ Bucket: BUCKET, Key: key }));
  return JSON.parse(await result.Body.transformToString());
}
async function writeR2Json(key, value, metadata = {}) {
  await s3.send(new PutObjectCommand({
    Bucket: BUCKET, Key: key, Body: JSON.stringify(value),
    ContentType: "application/json; charset=utf-8", CacheControl: "private, no-store",
    Metadata: metadata
  }));
}
async function importLegacyMessages(serverId, channelId, token) {
  const markerKey = "servers/" + serverId + "/channels/" + channelId + "/_legacy_imported.json";
  let marker = null;
  try { marker = await readR2Json(markerKey); } catch {}
  if (marker?.done === true) return false;
  let before = marker?.next_before || null;
  let beforeId = marker?.next_before_id || null;
  let importedCount = Math.max(0, Number(marker?.imported_count) || 0);
  if (marker && importedCount > 0 && !before) {
    const listed = await s3.send(new ListObjectsV2Command({ Bucket: BUCKET, Prefix: messagePrefix(serverId, channelId), MaxKeys: 1000 }));
    const existing = await Promise.all((listed.Contents || []).filter(item => item.Key && !item.Key.endsWith("/_legacy_imported.json")).map(async item => {
      try { return await readR2Json(item.Key); } catch { return null; }
    }));
    const oldest = existing.filter(Boolean).sort((a, b) => String(a.created_at).localeCompare(String(b.created_at)))[0];
    if (oldest) { before = String(oldest.created_at); beforeId = String(oldest.id || ""); }
    else return false;
  }
  let done = false;
  for (let page = 0; page < 20; page++) {
    const legacy = await castdooAction("export_legacy_messages", serverId, token, {
      channel_id: channelId, limit: 1000, ...(before ? { before } : {}), ...(beforeId ? { before_id: beforeId } : {})
    });
    const messages = Array.isArray(legacy.messages) ? legacy.messages : [];
    if (!messages.length) { done = true; break; }
    for (let offset = 0; offset < messages.length; offset += 25) {
      await Promise.all(messages.slice(offset, offset + 25).map(async message => {
        const stamp = Date.parse(message.created_at || "");
        if (!Number.isFinite(stamp) || !message.id) return;
        const reverseTime = String(9999999999999 - stamp).padStart(13, "0");
        const safeId = String(message.id).replace(/[^a-zA-Z0-9_-]/g, "").slice(0, 80);
        const key = messagePrefix(serverId, channelId) + reverseTime + "_" + (safeId || crypto.randomUUID()) + ".json";
        await writeR2Json(key, message, {
          server_id: serverId, channel_id: channelId, message_id: String(message.id),
          sender_profile_id: String(message.sender_profile_id || ""), kind: "channel-message"
        });
      }));
    }
    importedCount += messages.length;
    if (messages.length < 1000) { done = true; break; }
    before = String(messages[0].created_at);
    beforeId = String(messages[0].id || "");
    await writeR2Json(markerKey, {
      server_id: serverId, channel_id: channelId, imported_at: new Date().toISOString(),
      imported_count: importedCount, next_before: before, next_before_id: beforeId, done: false
    }, { server_id: serverId, channel_id: channelId, kind: "legacy-import-marker" });
  }
  await writeR2Json(markerKey, {
    server_id: serverId, channel_id: channelId, imported_at: new Date().toISOString(),
    imported_count: importedCount, next_before: done ? null : before, next_before_id: done ? null : beforeId, done
  }, { server_id: serverId, channel_id: channelId, kind: "legacy-import-marker" });
  return !done;
}
async function readMessages(prefix, limit) {
  const listed = await s3.send(new ListObjectsV2Command({
    Bucket: BUCKET, Prefix: prefix, MaxKeys: Math.min(100, Math.max(1, limit))
  }));
  const messages = await Promise.all((listed.Contents || []).map(async object => {
    if (!object.Key || object.Key.endsWith("/_legacy_imported.json")) return null;
    try { return await readR2Json(object.Key); } catch { return null; }
  }));
  return messages.filter(Boolean).sort((a, b) => String(a.created_at).localeCompare(String(b.created_at)));
}
async function handleMessages(req, res, url, match, token) {
  const [, serverId, channelId, messageId = ""] = match;
  if (!validUuid(serverId) || !validUuid(channelId)) return send(res, 400, { ok: false, error: "INVALID_SERVER_OR_CHANNEL_ID" });
  const prefix = messagePrefix(serverId, channelId);
  if (req.method === "GET" && !messageId) {
    await neonAction("check_permission", serverId, token, { permission: "View channels" });
    const legacyImportPending = await importLegacyMessages(serverId, channelId, token);
    const limit = Math.min(100, Math.max(1, Number(url.searchParams.get("limit")) || 80));
    return send(res, 200, { ok: true, messages: await readMessages(prefix, limit), legacy_import_pending: legacyImportPending });
  }
  if (req.method === "POST" && !messageId) {
    const input = await readBody(req);
    const content = typeof input.content === "string" ? input.content.trim() : "";
    if (!content) return send(res, 400, { ok: false, error: "EMPTY_MESSAGE" });
    if (content.length > 4000) return send(res, 413, { ok: false, error: "MESSAGE_TOO_LARGE" });
    const prepared = await neonAction("prepare_message", serverId, token, { channel_id: channelId });
    const identity = prepared.profile;
    const createdAt = new Date().toISOString();
    const id = crypto.randomUUID();
    const reverseTime = String(9999999999999 - Date.now()).padStart(13, "0");
    const key = prefix + reverseTime + "_" + id + ".json";
    const message = {
      id, server_id: serverId, channel_id: channelId, sender_profile_id: identity.id,
      content, created_at: createdAt, edited_at: null, deleted_at: null,
      profiles: {
        display_name: String(identity.display_name || "").slice(0, 80),
        username: String(identity.username || "").slice(0, 32),
        avatar_url: String(identity.avatar_url || "").slice(0, 500)
      }
    };
    await writeR2Json(key, message, {
      server_id: serverId, channel_id: channelId, message_id: id,
      sender_profile_id: String(identity.id), kind: "channel-message"
    });
    return send(res, 200, { ok: true, message });
  }
  if (req.method === "DELETE" && validUuid(messageId)) {
    const identity = await getIdentity(token);
    await neonAction("check_permission", serverId, token, { permission: "View channels" });
    const listed = await s3.send(new ListObjectsV2Command({ Bucket: BUCKET, Prefix: prefix, MaxKeys: 1000 }));
    const object = (listed.Contents || []).find(item => item.Key?.endsWith("_" + messageId + ".json"));
    if (!object?.Key) return send(res, 404, { ok: false, error: "MESSAGE_NOT_FOUND" });
    const message = await readR2Json(object.Key);
    if (message.sender_profile_id !== identity.id) {
      await neonAction("check_permission", serverId, token, { permission: "Manage messages" });
    }
    message.content = "";
    message.deleted_at = new Date().toISOString();
    await writeR2Json(object.Key, message, {
      server_id: serverId, channel_id: channelId, message_id: messageId,
      sender_profile_id: String(message.sender_profile_id || ""), kind: "channel-message"
    });
    return send(res, 200, { ok: true, deleted: true });
  }
  return send(res, 405, { ok: false, error: "METHOD_NOT_ALLOWED" });
}
async function handleMemberSnapshot(req, res, serverId, token) {
  if (!validUuid(serverId)) return send(res, 400, { ok: false, error: "INVALID_SERVER_ID" });
  const input = await readBody(req);
  const server = await castdooAction("get_server", serverId, token);
  const exclude = String(input.exclude_profile_id || "");
  if (exclude && exclude !== String(server.current_profile_id || "")) {
    return send(res, 403, { ok: false, error: "INVALID_MEMBER_EXCLUSION" });
  }
  const allMembers = [];
  let cursor = null;
  for (let page = 0; page < 10000; page++) {
    const memberResult = await castdooAction("list_members", serverId, token, { limit: 100, cursor });
    allMembers.push(...(memberResult.members || []));
    cursor = memberResult.next_cursor || null;
    if (!cursor) break;
    if (page === 9999) return send(res, 413, { ok: false, error: "MEMBER_SNAPSHOT_TOO_LARGE" });
  }
  const members = allMembers
    .filter(member => !exclude || String(member.profile_id) !== exclude)
    .map(member => ({
      profile_id: String(member.profile_id || ""),
      public_id: String(member.profiles?.public_id || ""),
      nickname: String(member.nickname || "").slice(0, 32),
      display_name: String(member.profiles?.display_name || "").slice(0, 80),
      username: String(member.profiles?.username || "").slice(0, 32),
      avatar_url: String(member.profiles?.avatar_url || "").slice(0, 500),
      role_name: String(member.castdoo_server_roles?.name || "Member").slice(0, 32),
      joined_at: String(member.joined_at || "")
    }));
  if (members.some(member => !member.profile_id)) return send(res, 400, { ok: false, error: "MEMBER_ID_REQUIRED" });
  const key = "servers/" + serverId + "/members/snapshot.json";
  const payload = { schema_version: 1, server_id: serverId, generated_at: new Date().toISOString(), member_count: members.length, members };
  const bytes = Buffer.from(JSON.stringify(payload));
  await s3.send(new PutObjectCommand({
    Bucket: BUCKET, Key: key, Body: bytes, ContentType: "application/json",
    CacheControl: "private, max-age=60",
    Metadata: { server_id: serverId, kind: "member-snapshot", schema_version: "1" }
  }));
  return send(res, 200, { ok: true, key, member_count: members.length, bytes: bytes.byteLength });
}

async function handler(req, res) {
  if (req.method === "OPTIONS") return send(res, 204, {});
  const url = new URL(req.url, "http://localhost");

  if (req.method === "GET" && url.pathname === "/health") {
    return send(res, 200, { ok: true, service: "castdoo-server-registry", storage: "cloudflare-r2", bucket: BUCKET });
  }


  const token = String(req.headers.authorization || "").replace(/^Bearer\s+/i, "").trim();
  const routePath = url.pathname.replace(/\/+$/, "");
  const routeStart = routePath.indexOf("/internal/servers/");
  const normalizedPath = routeStart >= 0 ? routePath.slice(routeStart) : routePath;
  const messageMatch = normalizedPath.match(/^\/internal\/servers\/([^/]+)\/channels\/([^/]+)\/messages(?:\/([^/]+))?$/i);
  if (messageMatch) {
    if (!token) return send(res, 401, { ok: false, error: "AUTH_REQUIRED" });
    try { return await handleMessages(req, res, url, messageMatch, token); }
    catch (error) {
      const message = String(error?.message || "MESSAGE_API_FAILED");
      const status = message === "SLOW_MODE" ? 429 :
        ["AUTH_REQUIRED", "INVALID_TOKEN", "NOT_A_MEMBER", "BANNED_FROM_SERVER", "PERMISSION_DENIED", "SERVER_PRIVATE"].includes(message) ? 403 :
        ["CHANNEL_READ_ONLY", "CHANNEL_NOT_FOUND", "EMPTY_MESSAGE"].includes(message) ? 400 :
        message === "MESSAGE_TOO_LARGE" ? 413 : 500;
      console.error("r2_channel_message_error", { server_id: messageMatch[1], channel_id: messageMatch[2], error: message });
      return send(res, status, { ok: false, error: message });
    }
  }
  const memberMatch = normalizedPath.match(/^\/internal\/servers\/([^/]+)\/members$/i);
  if (req.method === "POST" && memberMatch) {
    if (!token) return send(res, 401, { ok: false, error: "AUTH_REQUIRED" });
    try { return await handleMemberSnapshot(req, res, memberMatch[1], token); }
    catch (error) {
      const message = String(error?.message || "SNAPSHOT_FAILED");
      console.error("member_snapshot_failed", { server_id: memberMatch[1], error: message });
      const status = ["AUTH_REQUIRED", "INVALID_TOKEN", "NOT_A_MEMBER", "SERVER_PRIVATE", "PERMISSION_DENIED"].includes(message) ? 403 : 500;
      return send(res, status, { ok: false, error: message });
    }
  }

  if (req.method === "GET" && url.pathname === "/api/servers") {
    try {
      const registry = await readJson(REGISTRY_KEY);
      return send(res, 200, registry);
    } catch {
      return send(res, 503, { error: "Server directory is temporarily unavailable." });
    }
  }

  const serverMatch = url.pathname.match(/^\/api\/servers\/([a-z0-9-]{3,64})$/);
  if (req.method === "GET" && serverMatch) {
    try {
      const server = await readJson(`servers/${serverMatch[1]}.json`);
      return send(res, 200, server);
    } catch (error) {
      if (error?.$metadata?.httpStatusCode === 404 || error?.name === "NoSuchKey" || error?.name === "NotFound") {
        return send(res, 404, { error: "Server not found." });
      }
      return send(res, 503, { error: "Server configuration is temporarily unavailable." });
    }
  }

  if (req.method === "POST" && url.pathname === "/api/admin/servers") {
    const supplied = String(req.headers["x-server-registry-key"] || "");
    if (!ADMIN_KEY || supplied.length !== ADMIN_KEY.length || supplied !== ADMIN_KEY) {
      return send(res, 401, { error: "Admin authorization required." });
    }
    try {
      const input = await readBody(req);
      const id = String(input.id || "").trim().toLowerCase();
      const name = String(input.name || "").trim();
      if (!/^[a-z0-9-]{3,64}$/.test(id) || !name || name.length > 80) {
        return send(res, 400, { error: "A valid server id and name are required." });
      }
      const key = `servers/${id}.json`;
      if (await objectExists(key)) return send(res, 409, { error: "That server id already exists." });
      const server = {
        ...input,
        id,
        name,
        visibility: input.visibility === "private" ? "private" : "public",
        discoverable: input.discoverable !== false,
        createdAt: new Date().toISOString(),
        updatedAt: new Date().toISOString(),
        schemaVersion: 1
      };
      await writeJson(key, server);
      const registry = await readJson(REGISTRY_KEY);
      registry.servers = Array.isArray(registry.servers) ? registry.servers : [];
      registry.servers.push({
        id: server.id, name: server.name, description: String(server.description || ""),
        iconUrl: server.iconUrl || null, visibility: server.visibility,
        discoverable: server.discoverable, memberCount: Number(server.memberCount || 0),
        defaultChannelId: server.defaultChannelId || null, createdAt: server.createdAt
      });
      registry.updatedAt = new Date().toISOString();
      await writeJson(REGISTRY_KEY, registry);
      return send(res, 201, server);
    } catch (error) {
      return send(res, error.status || 500, { error: error.status ? error.message : "Could not create server." });
    }
  }

  console.warn("r2_unmatched_route", { method: req.method, path: url.pathname });
  return send(res, 404, { error: "Route not found." });
}

const server = http.createServer((req, res) => {
  handler(req, res).catch(error => {
    console.error("server_registry_error", error?.message || error);
    if (!res.headersSent) send(res, 500, { error: "Internal server error." });
    else if (!res.writableEnded) res.end();
  });
});

ensureSeed().then(() => {
  server.listen(PORT, "0.0.0.0", () => console.log("CastDoo R2 Server Registry listening on", PORT));
}).catch(error => {
  console.error("server_registry_startup_failed", error);
  process.exit(1);
});

process.on("SIGTERM", () => {
  server.close(() => process.exit(0));
});
