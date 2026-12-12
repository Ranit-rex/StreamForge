const json = (value, status = 200) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
});

function validServerId(value) {
  return /^[0-9a-f-]{36}$/i.test(value || "");
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ service: "CastDoo data API", status: "ok", storage: "R2", scope: "member-snapshots-only" });
    }
    if (request.method !== "POST" || !url.pathname.startsWith("/internal/servers/") || !url.pathname.endsWith("/members")) {
      return json({ ok: false, error: "NOT_FOUND" }, 404);
    }
    if (!env.MEMBER_SYNC_SECRET || request.headers.get("x-castdoo-sync") !== env.MEMBER_SYNC_SECRET) {
      return json({ ok: false, error: "UNAUTHORIZED" }, 401);
    }
    const serverId = url.pathname.split("/")[3];
    if (!validServerId(serverId)) return json({ ok: false, error: "INVALID_SERVER_ID" }, 400);

    let body;
    try { body = await request.json(); } catch { return json({ ok: false, error: "INVALID_JSON" }, 400); }
    if (!Array.isArray(body.members) || body.members.length > 10000) {
      return json({ ok: false, error: "INVALID_MEMBER_SNAPSHOT" }, 400);
    }
    // This service deliberately accepts member metadata only. It has no chat/message route.
    const members = body.members.map((member) => ({
      profile_id: String(member.profile_id || ""),
      public_id: String(member.public_id || ""),
      nickname: String(member.nickname || "").slice(0, 32),
      display_name: String(member.display_name || "").slice(0, 80),
      username: String(member.username || "").slice(0, 32),
      avatar_object_key: String(member.avatar_object_key || "").slice(0, 300),
      role_name: String(member.role_name || "Member").slice(0, 32),
      joined_at: String(member.joined_at || "")
    }));
    if (members.some((member) => !member.profile_id)) {
      return json({ ok: false, error: "MEMBER_ID_REQUIRED" }, 400);
    }

    const key = `servers/${serverId}/members/snapshot.json`;
    const payload = {
      schema_version: 1,
      server_id: serverId,
      generated_at: new Date().toISOString(),
      member_count: members.length,
      members
    };
    const bytes = new TextEncoder().encode(JSON.stringify(payload));
    await env.ARCHIVES.put(key, bytes, {
      httpMetadata: { contentType: "application/json", cacheControl: "private, max-age=60" },
      customMetadata: { server_id: serverId, kind: "member-snapshot", schema_version: "1" }
    });
    return json({ ok: true, key, member_count: members.length, bytes: bytes.byteLength });
  }
};
