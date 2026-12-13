const DEFAULT_DISCOVERY_UPSTREAM = "https://gpqvxqtqqsqfheecermk.supabase.co/functions/v1/castdoo-social";

const cors = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "POST,OPTIONS,GET",
  "access-control-allow-headers": "authorization,apikey,content-type,x-requested-with",
  "access-control-expose-headers": "content-type,etag,x-castdoo-service",
  "access-control-max-age": "86400"
};

function json(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "content-type": "application/json; charset=utf-8",
      "cache-control": "no-store",
      ...cors
    }
  });
}

function serviceDirectory(request, env) {
  const origin = new URL(request.url).origin;
  return {
    ok: true,
    contract_version: 1,
    control_plane: "castdoo-community-api",
    services: {
      discovery: {
        base_url: origin + "/discovery",
        provider: env.DISCOVERY_PROVIDER || "supabase-edge",
        status: "active"
      },
      media: {
        base_url: env.MEDIA_API_BASE_URL || null,
        provider: env.MEDIA_PROVIDER || "cloudflare-r2-central",
        status: env.MEDIA_API_BASE_URL ? "configured" : "pending"
      }
    },
    storage_policy: {
      model: "single-central-object-storage",
      provider: "cloudflare-r2",
      account_role: "Dc",
      client_direct_bucket_access: false
    }
  };
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const discoveryUpstream = env.DISCOVERY_UPSTREAM_URL || DEFAULT_DISCOVERY_UPSTREAM;

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: cors });
    }

    if (url.pathname === "/health") {
      return json({
        ok: true,
        service: "castdoo-community-api",
        role: "discovery-api-edge",
        provider: env.DISCOVERY_PROVIDER || "supabase-edge",
        media_provider: env.MEDIA_PROVIDER || "cloudflare-r2-central",
        media_status: env.MEDIA_API_BASE_URL ? "configured" : "pending",
        contract_version: 1
      });
    }

    if (url.pathname === "/v1/services" && request.method === "GET") {
      return json(serviceDirectory(request, env));
    }

    if (url.pathname !== "/discovery" && url.pathname !== "/discovery/") {
      return json({ ok: false, error: "ROUTE_NOT_FOUND" }, 404);
    }
    if (request.method !== "POST") {
      return json({ ok: false, error: "METHOD_NOT_ALLOWED" }, 405);
    }

    const authorization = request.headers.get("authorization");
    const apikey = request.headers.get("apikey");
    if (!authorization || !apikey) {
      return json({ ok: false, error: "AUTHORIZATION_REQUIRED" }, 401);
    }

    const headers = new Headers({
      "authorization": authorization,
      "apikey": apikey,
      "content-type": request.headers.get("content-type") || "application/json",
      "accept": "application/json",
      "x-castdoo-gateway": "castdoo-community-api"
    });

    try {
      const upstream = await fetch(discoveryUpstream, {
        method: "POST",
        headers,
        body: request.body,
        redirect: "manual"
      });
      const responseHeaders = new Headers(upstream.headers);
      for (const [key, value] of Object.entries(cors)) {
        responseHeaders.set(key, value);
      }
      responseHeaders.set("cache-control", "no-store");
      responseHeaders.set("x-castdoo-service", "discovery");
      responseHeaders.set("x-castdoo-provider", env.DISCOVERY_PROVIDER || "supabase-edge");

      return new Response(upstream.body, {
        status: upstream.status,
        statusText: upstream.statusText,
        headers: responseHeaders
      });
    } catch (error) {
      return json({
        ok: false,
        error: "DISCOVERY_UPSTREAM_UNAVAILABLE",
        message: String(error?.message || error).slice(0, 160)
      }, 502);
    }
  }
};
