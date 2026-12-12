import http from "node:http";
import {
  S3Client,
  GetObjectCommand,
  PutObjectCommand,
  HeadObjectCommand
} from "@aws-sdk/client-s3";

const PORT = Number(process.env.PORT || 3000);
const BUCKET = (process.env.R2_BUCKET || "castdoo-server-registry").trim();
const ACCOUNT_ID = (process.env.R2_ACCOUNT_ID || "").trim();
const ACCESS_KEY_ID = (process.env.R2_ACCESS_KEY_ID || "").trim();
const SECRET_ACCESS_KEY = (process.env.R2_SECRET_ACCESS_KEY || "").trim();
const ADMIN_KEY = (process.env.SERVER_REGISTRY_ADMIN_KEY || "").trim();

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
    "access-control-allow-headers": "content-type,authorization,x-server-registry-key",
    "access-control-allow-methods": "GET,POST,OPTIONS"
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

async function handler(req, res) {
  if (req.method === "OPTIONS") return send(res, 204, {});
  const url = new URL(req.url, "http://localhost");

  if (req.method === "GET" && url.pathname === "/health") {
    return send(res, 200, { ok: true, service: "castdoo-server-registry", storage: "cloudflare-r2", bucket: BUCKET });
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
