const SERVICES = {
  community: "https://castdoo-data-api.castdoo-dc.workers.dev",
  realtime: "https://castdoo-chat-relay-01.gameyt444.workers.dev"
};

const cors = {
  "access-control-allow-origin": "*",
  "access-control-allow-methods": "GET,POST,PUT,PATCH,DELETE,OPTIONS",
  "access-control-allow-headers": "authorization,content-type,x-requested-with",
  "access-control-expose-headers": "content-type,etag,x-castdoo-upstream",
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

function withCors(response, service) {
  // A WebSocket upgrade response owns a live socket; cloning it into a
  // regular Response would silently break the connection.
  if (response.webSocket) return response;

  const headers = new Headers(response.headers);
  for (const [key, value] of Object.entries(cors)) headers.set(key, value);
  headers.set("x-castdoo-gateway", "castdoo-community-api");
  headers.set("x-castdoo-upstream", service);
  headers.set("cache-control", "no-store");
  return new Response(response.body, {
    status: response.status,
    statusText: response.statusText,
    headers
  });
}

export default {
  async fetch(request) {
    const url = new URL(request.url);

    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: cors });
    }

    if (url.pathname === "/health") {
      return json({
        ok: true,
        service: "castdoo-community-api",
        role: "discord-like-community-api-gateway",
        routes: {
          servers_channels_messages: SERVICES.community,
          dm_group_chat_voice: SERVICES.realtime
        },
        storage: "central-r2-via-community-data-api",
        metadata: "neon-via-community-data-api"
      });
    }

    let upstream;
    let service;
    if (url.pathname.startsWith("/internal/servers/")) {
      upstream = SERVICES.community;
      service = "community-data";
    } else if (url.pathname.startsWith("/v1/") || url.pathname.startsWith("/api/voice/")) {
      upstream = SERVICES.realtime;
      service = "chat-realtime";
    } else {
      return json({ ok: false, error: "ROUTE_NOT_FOUND" }, 404);
    }

    const target = new URL(url.pathname + url.search, upstream);
    const headers = new Headers(request.headers);
    headers.delete("host");
    headers.set("x-castdoo-gateway", "castdoo-community-api");

    try {
      const init = {
        method: request.method,
        headers,
        redirect: "manual"
      };
      if (!["GET", "HEAD"].includes(request.method)) init.body = request.body;

      const response = await fetch(new Request(target, init));
      return withCors(response, service);
    } catch (error) {
      return json({
        ok: false,
        error: "UPSTREAM_UNAVAILABLE",
        service,
        message: String(error?.message || error).slice(0, 180)
      }, 502);
    }
  }
};
