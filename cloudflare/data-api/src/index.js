const SUPABASE_URL = "https://gpqvxqtqqsqfheecermk.supabase.co";
const SUPABASE_ANON_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr";
const json = (value, status = 200) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
});
function validServerId(value) { return /^[0-9a-f-]{36}$/i.test(value || ""); }
async function castdooAction(action, serverId, token) {
  const response = await fetch(SUPABASE_URL + "/functions/v1/castdoo-servers", {
    method: "POST",
    headers: { "content-type": "application/json", apikey: SUPABASE_ANON_KEY, authorization: "Bearer " + token },
    body: JSON.stringify({ action, server_id: serverId })
  });
  const data = await response.json().catch(() => ({ ok: false, error: "CASTDOO_RESPONSE_INVALID" }));
  if (!response.ok || !data.ok) throw new Error(data.error || "CASTDOO_AUTHORIZATION_FAILED");
  return data;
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
    const token = (request.headers.get("authorization") || "").replace(/^Bearer\s+/i, "").trim();
    if (!token) return json({ ok: false, error: "AUTH_REQUIRED" }, 401);
    const serverId = url.pathname.split("/")[3];
    if (!validServerId(serverId)) return json({ ok: false, error: "INVALID_SERVER_ID" }, 400);
    let body;
    try { body = await request.json(); } catch { return json({ ok: false, error: "INVALID_JSON" }, 400); }
    try {
      // The worker never trusts a client supplied member list. It re-reads the live
      // Supabase membership index through the authenticated CastDoo server API.
      const [server, memberResult] = await Promise.all([
        castdooAction("get_server", serverId, token),
        castdooAction("list_members", serverId, token)
      ]);
      const exclude = String(body.exclude_profile_id || "");
      if (exclude && exclude !== String(server.current_profile_id || "")) {
        return json({ ok: false, error: "INVALID_MEMBER_EXCLUSION" }, 403);
      }
      const members = (memberResult.members || [])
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
      if (members.some(member => !member.profile_id)) return json({ ok: false, error: "MEMBER_ID_REQUIRED" }, 400);
      const key = "servers/" + serverId + "/members/snapshot.json";
      const payload = { schema_version: 1, server_id: serverId, generated_at: new Date().toISOString(), member_count: members.length, members };
      const bytes = new TextEncoder().encode(JSON.stringify(payload));
      await env.ARCHIVES.put(key, bytes, {
        httpMetadata: { contentType: "application/json", cacheControl: "private, max-age=60" },
        customMetadata: { server_id: serverId, kind: "member-snapshot", schema_version: "1" }
      });
      console.log(JSON.stringify({ event: "member_snapshot_written", server_id: serverId, member_count: members.length, object_key: key, bytes: bytes.byteLength }));\n      return json({ ok: true, key, member_count: members.length, bytes: bytes.byteLength });
    } catch (error) {
      const message = error instanceof Error ? error.message : "SNAPSHOT_FAILED";
      console.error(JSON.stringify({ event: "member_snapshot_failed", server_id: serverId, error: message }));\n      const status = ["AUTH_REQUIRED", "INVALID_TOKEN", "NOT_A_MEMBER", "SERVER_PRIVATE", "PERMISSION_DENIED"].includes(message) ? 403 : 500;
      return json({ ok: false, error: message }, status);
    }
  }
};
