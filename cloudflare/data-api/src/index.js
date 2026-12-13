const SUPABASE_URL = "https://gpqvxqtqqsqfheecermk.supabase.co";
const SUPABASE_ANON_KEY = "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr";
const NEON_REGISTRY_URL = "https://br-dry-hill-bivm7x3v-castdooregistry.compute.c-5.ap-southeast-1.aws.neon.tech/";
const json = (value, status = 200) => new Response(JSON.stringify(value), {
  status,
  headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" }
});
function validServerId(value) { return /^[0-9a-f-]{36}$/i.test(value || ""); }
function validChannelId(value) { return /^[0-9a-f-]{36}$/i.test(value || ""); }
function validMessageId(value) { return /^[0-9a-f-]{36}$/i.test(value || ""); }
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
function messagePrefix(serverId, channelId) {
  return "servers/" + serverId + "/channels/" + channelId + "/messages/";
}
async function importLegacyMessages(env, serverId, channelId, token) {
  const markerKey="servers/"+serverId+"/channels/"+channelId+"/_legacy_imported.json";
  if(await env.ARCHIVES.head(markerKey)) return;
  const legacy=await castdooAction("export_legacy_messages",serverId,token,{channel_id:channelId,limit:500});
  const messages=Array.isArray(legacy.messages)?legacy.messages:[];
  for(let offset=0;offset<messages.length;offset+=25) {
    const batch=messages.slice(offset,offset+25);
    await Promise.all(batch.map(async message=>{
      const stamp=Date.parse(message.created_at||"");
      if(!Number.isFinite(stamp)||!message.id) return;
      const reverseTime=String(9999999999999-stamp).padStart(13,"0");
      const safeId=String(message.id).replace(/[^a-zA-Z0-9_-]/g,"").slice(0,80)||crypto.randomUUID();
      const key=messagePrefix(serverId,channelId)+reverseTime+"_"+safeId+".json";
      await env.ARCHIVES.put(key,JSON.stringify(message),{
        httpMetadata:{contentType:"application/json",cacheControl:"private, no-store"},
        customMetadata:{server_id:serverId,channel_id:channelId,message_id:String(message.id),sender_profile_id:String(message.sender_profile_id||""),kind:"channel-message"}
      });
    }));
  }
  await env.ARCHIVES.put(markerKey,JSON.stringify({server_id:serverId,channel_id:channelId,imported_at:new Date().toISOString(),imported_count:messages.length}),{
    httpMetadata:{contentType:"application/json",cacheControl:"private, no-store"},
    customMetadata:{server_id:serverId,channel_id:channelId,kind:"legacy-import-marker"}
  });
}
async function readMessages(env, prefix, limit) {
  const listed = await env.ARCHIVES.list({ prefix, limit: Math.min(100, Math.max(1, limit)) });
  const messages = await Promise.all(listed.objects.map(async object => {
    const stored = await env.ARCHIVES.get(object.key);
    if (!stored) return null;
    try { return await stored.json(); } catch { return null; }
  }));
  return messages.filter(Boolean).sort((a, b) => String(a.created_at).localeCompare(String(b.created_at)));
}
async function handleMessages(request, env, url, parts, token) {
  const serverId = parts[3], channelId = parts[5], messageId = parts[7] || "";
  if (!validServerId(serverId) || !validChannelId(channelId)) return json({ ok:false,error:"INVALID_SERVER_OR_CHANNEL_ID" },400);
  const prefix = messagePrefix(serverId, channelId);
  if (request.method === "GET" && parts.length === 7) {
    await neonAction("check_permission",serverId,token,{permission:"View channels"});
    await importLegacyMessages(env,serverId,channelId,token);
    const limit = Math.min(100,Math.max(1,Number(url.searchParams.get("limit"))||80));
    const messages = await readMessages(env,prefix,limit);
    return json({ok:true,messages});
  }
  if (request.method === "POST" && parts.length === 7) {
    const declared = Number(request.headers.get("content-length") || 0);
    if (declared > 8192) return json({ok:false,error:"MESSAGE_TOO_LARGE"},413);
    const raw = await request.text();
    if (new TextEncoder().encode(raw).byteLength > 8192) return json({ok:false,error:"MESSAGE_TOO_LARGE"},413);
    let body;
    try { body=JSON.parse(raw); } catch { return json({ok:false,error:"INVALID_JSON"},400); }
    const content = typeof body.content === "string" ? body.content.trim() : "";
    if (!content) return json({ok:false,error:"EMPTY_MESSAGE"},400);
    if (content.length > 4000) return json({ok:false,error:"MESSAGE_TOO_LARGE"},413);
    const prepared=await neonAction("prepare_message",serverId,token,{channel_id:channelId});
    const identity=prepared.profile;
    const createdAt = new Date().toISOString();
    const id = crypto.randomUUID();
    const reverseTime = String(9999999999999-Date.now()).padStart(13,"0");
    const key = prefix + reverseTime + "_" + id + ".json";
    const message = {
      id, server_id:serverId, channel_id:channelId, sender_profile_id:identity.id,
      content, created_at:createdAt, edited_at:null, deleted_at:null,
      profiles:{display_name:String(identity.display_name||"").slice(0,80),username:String(identity.username||"").slice(0,32),avatar_url:String(identity.avatar_url||"").slice(0,500)}
    };
    await env.ARCHIVES.put(key,JSON.stringify(message),{
      httpMetadata:{contentType:"application/json",cacheControl:"private, no-store"},
      customMetadata:{server_id:serverId,channel_id:channelId,message_id:id,sender_profile_id:identity.id,kind:"channel-message"}
    });
    return json({ok:true,message});
  }
  if (request.method === "DELETE" && parts.length === 8 && validMessageId(messageId)) {
    const identity=await getIdentity(token);
    await neonAction("check_permission",serverId,token,{permission:"View channels"});
    const listed=await env.ARCHIVES.list({prefix,limit:1000});
    const object=listed.objects.find(item=>item.key.endsWith("_"+messageId+".json"));
    if(!object) return json({ok:false,error:"MESSAGE_NOT_FOUND"},404);
    const stored=await env.ARCHIVES.get(object.key);
    if(!stored) return json({ok:false,error:"MESSAGE_NOT_FOUND"},404);
    const message=await stored.json();
    if(message.sender_profile_id!==identity.id) await neonAction("check_permission",serverId,token,{permission:"Manage messages"});
    message.content="";
    message.deleted_at=new Date().toISOString();
    await env.ARCHIVES.put(object.key,JSON.stringify(message),{
      httpMetadata:{contentType:"application/json",cacheControl:"private, no-store"},
      customMetadata:{server_id:serverId,channel_id:channelId,message_id:messageId,sender_profile_id:message.sender_profile_id,kind:"channel-message"}
    });
    return json({ok:true,deleted:true});
  }
  return json({ok:false,error:"METHOD_NOT_ALLOWED"},405);
}
export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method === "GET" && url.pathname === "/health") {
      return json({ service: "CastDoo data API", status: "ok", storage: "R2", scope: "server-channel-messages-and-member-snapshots" });
    }
    const token = (request.headers.get("authorization") || "").replace(/^Bearer\\s+/i, "").trim();
    if (!token) return json({ ok:false,error:"AUTH_REQUIRED" },401);
    const parts = url.pathname.split("/");
    if (parts[1] === "internal" && parts[2] === "servers" && parts[4] === "channels" && parts[6] === "messages") {
      try { return await handleMessages(request,env,url,parts,token); }
      catch(error) {
        const message=error instanceof Error?error.message:"MESSAGE_API_FAILED";
        const status=message==="SLOW_MODE"?429:["AUTH_REQUIRED","INVALID_TOKEN","NOT_A_MEMBER","BANNED_FROM_SERVER","PERMISSION_DENIED","SERVER_PRIVATE"].includes(message)?403:["CHANNEL_READ_ONLY","CHANNEL_NOT_FOUND"].includes(message)?400:500;
        console.error(JSON.stringify({event:"r2_channel_message_error",server_id:parts[3],channel_id:parts[5],error:message}));
        return json({ok:false,error:message},status);
      }
    }
    if (request.method !== "POST" || !url.pathname.startsWith("/internal/servers/") || !url.pathname.endsWith("/members")) {
      return json({ ok:false,error:"NOT_FOUND" },404);
    }
    const serverId = parts[3];
    if (!validServerId(serverId)) return json({ ok:false,error:"INVALID_SERVER_ID" },400);
    const declared=Number(request.headers.get("content-length")||0);
    if(declared>4096)return json({ok:false,error:"REQUEST_TOO_LARGE"},413);
    let raw,body;
    try { raw=await request.text(); if(new TextEncoder().encode(raw).byteLength>4096)return json({ok:false,error:"REQUEST_TOO_LARGE"},413); body=JSON.parse(raw); }
    catch { return json({ ok:false,error:"INVALID_JSON" },400); }
    try {
      // Member snapshot is rebuilt from the Neon-backed member-list endpoint.
      const [server, memberResult] = await Promise.all([
        castdooAction("get_server", serverId, token),
        castdooAction("list_members", serverId, token)
      ]);
      const exclude = String(body.exclude_profile_id || "");
      if (exclude && exclude !== String(server.current_profile_id || "")) {
        return json({ ok:false,error:"INVALID_MEMBER_EXCLUSION" },403);
      }
      const members = (memberResult.members || [])
        .filter(member => !exclude || String(member.profile_id) !== exclude)
        .map(member => ({
          profile_id: String(member.profile_id || ""),
          public_id: String(member.profiles?.public_id || ""),
          nickname: String(member.nickname || "").slice(0,32),
          display_name: String(member.profiles?.display_name || "").slice(0,80),
          username: String(member.profiles?.username || "").slice(0,32),
          avatar_url: String(member.profiles?.avatar_url || "").slice(0,500),
          role_name: String(member.castdoo_server_roles?.name || "Member").slice(0,32),
          joined_at: String(member.joined_at || "")
        }));
      if (members.some(member => !member.profile_id)) return json({ ok:false,error:"MEMBER_ID_REQUIRED" },400);
      const key = "servers/" + serverId + "/members/snapshot.json";
      const payload = { schema_version:1,server_id:serverId,generated_at:new Date().toISOString(),member_count:members.length,members };
      const bytes = new TextEncoder().encode(JSON.stringify(payload));
      await env.ARCHIVES.put(key,bytes,{
        httpMetadata:{contentType:"application/json",cacheControl:"private, max-age=60"},
        customMetadata:{server_id:serverId,kind:"member-snapshot",schema_version:"1"}
      });
      console.log(JSON.stringify({event:"member_snapshot_written",server_id:serverId,member_count:members.length,object_key:key,bytes:bytes.byteLength}));
      return json({ok:true,key,member_count:members.length,bytes:bytes.byteLength});
    } catch(error) {
      const message=error instanceof Error?error.message:"SNAPSHOT_FAILED";
      console.error(JSON.stringify({event:"member_snapshot_failed",server_id:serverId,error:message}));
      const status=["AUTH_REQUIRED","INVALID_TOKEN","NOT_A_MEMBER","SERVER_PRIVATE","PERMISSION_DENIED"].includes(message)?403:500;
      return json({ok:false,error:message},status);
    }
  }
};
