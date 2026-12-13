const DEFAULT_DISCOVERY_UPSTREAM = "https://fugpeyjaxilvosneiuzf.supabase.co/functions/v1/castdoo-api";
const DEFAULT_MEDIA_API = "https://castdoo-media-api.castdoo-dc.workers.dev";
const cors = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "POST,OPTIONS,GET",
  "access-control-allow-headers": "authorization,apikey,content-type,x-requested-with",
  "access-control-expose-headers": "content-type,etag,x-castdoo-service",
  "access-control-max-age": "86400"
};
function json(data, status = 200) {
  return new Response(JSON.stringify(data), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", ...cors } });
}
function serviceDirectory(request, env) {
  const origin = new URL(request.url).origin;
  const mediaUrl = env.MEDIA_API_BASE_URL || DEFAULT_MEDIA_API;
  return {
    ok: true, contract_version: 1, control_plane: "castdoo-community-api",
    services: {
      discovery: { base_url: origin + "/discovery", provider: env.DISCOVERY_PROVIDER || "castdoo-api", status: "active" },
      media: { base_url: mediaUrl, provider: env.MEDIA_PROVIDER || "cloudflare-r2-central", status: "active" }
    },
    storage_policy: { model: "single-central-object-storage", provider: "cloudflare-r2", account_role: "Dc", client_direct_bucket_access: false }
  };
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const discoveryUpstream = env.DISCOVERY_UPSTREAM_URL || DEFAULT_DISCOVERY_UPSTREAM;
    if (request.method === "OPTIONS") return new Response(null, { status: 204, headers: cors });
    if (url.pathname === "/health") return json({ ok: true, service: "castdoo-community-api", role: "discovery-api-edge", provider: env.DISCOVERY_PROVIDER || "supabase-edge", media_provider: env.MEDIA_PROVIDER || "cloudflare-r2-central", media_status: "active", contract_version: 1 });
    if (url.pathname === "/v1/services" && request.method === "GET") return json(serviceDirectory(request, env));
    const isDiscovery = url.pathname === "/discovery" || url.pathname === "/discovery/";
    const isMediaUpload = url.pathname === "/discovery/media/upload";
    if (!isDiscovery && !isMediaUpload) return json({ ok: false, error: "ROUTE_NOT_FOUND" }, 404);
    if (request.method !== "POST") return json({ ok: false, error: "METHOD_NOT_ALLOWED" }, 405);
    const authorization = request.headers.get("authorization"), apikey = request.headers.get("apikey");
    if (!authorization || !apikey) return json({ ok: false, error: "AUTHORIZATION_REQUIRED" }, 401);
    const headers = new Headers({ authorization, apikey, "content-type": request.headers.get("content-type") || "application/json", accept: "application/json", "x-castdoo-gateway": "castdoo-community-api" });
    try {
      const upstreamUrl = isMediaUpload ? discoveryUpstream.replace(/\\/$/, "") + "/media/upload" : discoveryUpstream;
      const upstream = await fetch(upstreamUrl, { method: "POST", headers, body: request.body, redirect: "manual" });
      const responseHeaders = new Headers(upstream.headers);
      for (const [key, value] of Object.entries(cors)) responseHeaders.set(key, value);
      responseHeaders.set("cache-control", "no-store");
      responseHeaders.set("x-castdoo-service", "discovery");
      responseHeaders.set("x-castdoo-provider", env.DISCOVERY_PROVIDER || "supabase-edge");
      return new Response(upstream.body, { status: upstream.status, statusText: upstream.statusText, headers: responseHeaders });
    } catch (error) {
      return json({ ok: false, error: "DISCOVERY_UPSTREAM_UNAVAILABLE", message: String(error?.message || error).slice(0, 160) }, 502);
    }
  }
};