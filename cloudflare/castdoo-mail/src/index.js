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
    return json({ error: "Mail endpoints not enabled" }, 503);
  },
  async scheduled() { /* cleanup remains disabled until R2 + Neon transaction workflow is tested */ }
};
