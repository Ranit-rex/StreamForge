/**
 * CastDoo Mail API — Firebase-authenticated foundation.
 * No mailbox reads/writes until least-privilege Neon credentials are installed.
 */
const PROJECT_ID = "castdoo";
const JWKS_URL = "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";
const json = (body, status = 200) => Response.json(body, { status, headers: { "Cache-Control": "no-store", "X-Content-Type-Options": "nosniff" } });
function decodeBase64Url(input) {
  if (!/^[A-Za-z0-9_-]+$/.test(input)) throw Error("Invalid JWT encoding");
  const s = input.replace(/-/g, "+").replace(/_/g, "/");
  const raw = atob(s + "=".repeat((4 - s.length % 4) % 4));
  return Uint8Array.from(raw, c => c.charCodeAt(0));
}
function parsePart(part) { return JSON.parse(new TextDecoder().decode(decodeBase64Url(part))); }
async function verifyFirebaseIdToken(token, projectId) {
  if (!token || token.length > 8192) throw Error("Invalid token");
  const parts = token.split(".");
  if (parts.length !== 3) throw Error("Malformed token");
  const header = parsePart(parts[0]);
  const payload = parsePart(parts[1]);
  if (header.alg !== "RS256" || !header.kid || typeof header.kid !== "string") throw Error("Unsupported JWT");
  const now = Math.floor(Date.now() / 1000);
  if (payload.aud !== projectId || payload.iss !== `https://securetoken.google.com/${projectId}` ||
      typeof payload.sub !== "string" || !payload.sub || payload.sub.length > 128 ||
      !Number.isFinite(payload.exp) || payload.exp <= now ||
      !Number.isFinite(payload.iat) || payload.iat > now + 60 ||
      !Number.isFinite(payload.auth_time) || payload.auth_time > now + 60) throw Error("Invalid claims");
  const response = await fetch(JWKS_URL, { cf: { cacheTtl: 600, cacheEverything: true } });
  if (!response.ok) throw Error("Unable to retrieve signing keys");
  const jwks = await response.json();
  const jwk = jwks.keys?.find(k => k.kid === header.kid && k.kty === "RSA" && k.use === "sig");
  if (!jwk) throw Error("Unknown signing key");
  const key = await crypto.subtle.importKey("jwk", jwk, { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
  const ok = await crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, decodeBase64Url(parts[2]), new TextEncoder().encode(parts[0] + "." + parts[1]));
  if (!ok) throw Error("Invalid signature");
  return payload;
}
async function getMailDb(env) {
  if (!env.DATABASE_URL) return null;
  const connection = new URL(env.DATABASE_URL);
  if (connection.protocol !== "postgresql:" && connection.protocol !== "postgres:") throw Error("Invalid database protocol");
  if (!connection.hostname.endsWith(".neon.tech")) throw Error("Unexpected database host");
  const endpoint = `https://${connection.hostname}/sql`;
  return async (strings, ...values) => {
    const query = strings.reduce((out, segment, i) => out + segment + (i < values.length ? "$" + (i + 1) : ""), "");
    const response = await fetch(endpoint, {
      method: "POST",
      headers: { "Content-Type": "application/json", "Neon-Connection-String": env.DATABASE_URL },
      body: JSON.stringify({ query, params: values }),
    });
    if (!response.ok) throw Error("Database request failed");
    const result = await response.json();
    if (!Array.isArray(result.rows)) throw Error("Invalid database response");
    return result.rows;
  };
}
async function getMailbox(sql, uid) {
  const rows = await sql`SELECT id, address, display_name, quota_bytes, used_bytes, status
    FROM castdoo_mail.mailboxes WHERE firebase_uid = ${uid} LIMIT 1`;
  return rows[0] || null;
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ service: "castdoo-mail", status: "setup", domain: "castdoo.com",
        storageConfigured: Boolean(env.MAIL_BUCKET),
        databaseConfigured: Boolean(env.DATABASE_URL),
        firebaseConfigured: (env.FIREBASE_PROJECT_ID || PROJECT_ID) === PROJECT_ID });
    }
    if (request.method === "GET" && url.pathname === "/v1/me") {
      const authorization = request.headers.get("Authorization") || "";
      if (!authorization.startsWith("Bearer ")) return json({ error: "Unauthorized" }, 401);
      try {
        const user = await verifyFirebaseIdToken(authorization.slice(7), env.FIREBASE_PROJECT_ID || PROJECT_ID);
        return json({ uid: user.sub, email: user.email || null, emailVerified: user.email_verified === true });
      } catch (_) { return json({ error: "Invalid or expired Firebase token" }, 401); }
    }
    if (request.method === "GET" && (url.pathname === "/v1/mailbox" || url.pathname === "/v1/messages")) {
      const authorization = request.headers.get("Authorization") || "";
      if (!authorization.startsWith("Bearer ")) return json({ error: "Unauthorized" }, 401);
      let user;
      try { user = await verifyFirebaseIdToken(authorization.slice(7), env.FIREBASE_PROJECT_ID || PROJECT_ID); }
      catch (_) { return json({ error: "Invalid or expired Firebase token" }, 401); }
      if (!env.DATABASE_URL) return json({ error: "Database not configured" }, 503);
      try {
        const sql = await getMailDb(env);
        const mailbox = await getMailbox(sql, user.sub);
        if (!mailbox) return json({ error: "Mailbox not provisioned" }, 404);
        if (mailbox.status !== "active") return json({ error: "Mailbox unavailable" }, 403);
        if (url.pathname === "/v1/mailbox") {
          return json({ address: mailbox.address, displayName: mailbox.display_name,
            quotaBytes: String(mailbox.quota_bytes), usedBytes: String(mailbox.used_bytes) });
        }
        const folder = url.searchParams.get("folder") || "inbox";
        if (!["inbox", "sent", "drafts", "trash", "spam"].includes(folder))
          return json({ error: "Invalid folder" }, 400);
        const limit = Math.min(50, Math.max(1, Number.parseInt(url.searchParams.get("limit") || "25", 10) || 25));
        const rows = await sql`SELECT m.id, m.sender_address, m.subject, m.received_at, m.sent_at,
          m.expires_at, e.is_read, e.is_starred
          FROM castdoo_mail.mailbox_entries e
          JOIN castdoo_mail.messages m ON m.id = e.message_id
          WHERE e.mailbox_id = ${mailbox.id} AND m.mailbox_id = ${mailbox.id}
            AND e.folder = ${folder} AND e.deleted_at IS NULL
            AND m.deleted_at IS NULL AND m.expires_at > now()
          ORDER BY COALESCE(m.received_at, m.sent_at, m.created_at) DESC, m.id DESC
          LIMIT ${limit}`;
        return json({ folder, messages: rows });
      } catch (_) { return json({ error: "Mailbox temporarily unavailable" }, 503); }
    }
    if (request.method === "POST" && url.pathname === "/v1/mailbox") {
      const authorization = request.headers.get("Authorization") || "";
      if (!authorization.startsWith("Bearer ")) return json({ error: "Unauthorized" }, 401);
      let user;
      try { user = await verifyFirebaseIdToken(authorization.slice(7), env.FIREBASE_PROJECT_ID || PROJECT_ID); }
      catch (_) { return json({ error: "Invalid or expired Firebase token" }, 401); }
      if (user.email_verified !== true) return json({ error: "Verified Firebase email required" }, 403);
      if (!env.DATABASE_URL) return json({ error: "Database not configured" }, 503);
      if (Number(request.headers.get("Content-Length") || 0) > 2048) return json({ error: "Request too large" }, 413);
      let input;
      try { input = await request.json(); } catch (_) { return json({ error: "Invalid JSON" }, 400); }
      const localPart = typeof input?.localPart === "string" ? input.localPart.trim().toLowerCase() : "";
      if (!/^[a-z][a-z0-9._-]{2,29}$/.test(localPart) || /[._-]{2}/.test(localPart) || /[._-]$/.test(localPart))
        return json({ error: "Invalid mailbox name" }, 400);
      if (/^(admin|administrator|abuse|postmaster|support|security|billing|help|contact|root|system|noreply|no-reply|mail|info|webmaster|hostmaster|privacy|legal|staff|team|castdoo)$/.test(localPart))
        return json({ error: "Reserved mailbox name" }, 400);
      try {
        const sql = await getMailDb(env);
        const existing = await getMailbox(sql, user.sub);
        if (existing) return json({ error: "Mailbox already assigned", address: existing.address }, 409);
        const address = localPart + "@castdoo.com";
        const rows = await sql`INSERT INTO castdoo_mail.mailboxes (firebase_uid, local_part, address, display_name)
          VALUES (${user.sub}, ${localPart}, ${address}, ${localPart})
          ON CONFLICT DO NOTHING RETURNING address, quota_bytes, used_bytes`;
        if (!rows.length) return json({ error: "Mailbox name unavailable or already assigned" }, 409);
        return json({ address: rows[0].address, quotaBytes: String(rows[0].quota_bytes),
          usedBytes: String(rows[0].used_bytes) }, 201);
      } catch (_) { return json({ error: "Mailbox provisioning unavailable" }, 503); }
    }
    return json({ error: "Mail endpoints not enabled" }, 503);
  },
  async scheduled() { /* cleanup remains disabled until R2 + Neon transaction workflow is tested */ }
};
