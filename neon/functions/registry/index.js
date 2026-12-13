// Neon is authoritative for server membership and permissions; message bodies stay in private R2 objects.
import postgres from "./vendor/postgres/src/index.js";
let sql;
const getSql = () => {
  if (!process.env.DATABASE_URL) throw new Error("DATABASE_URL_MISSING");
  return sql ??= postgres(process.env.DATABASE_URL, { max: 5, idle_timeout: 30, connect_timeout: 10, prepare: false });
};
const execute = async (client, query, params = []) => {
  const rows = await client.unsafe(query, params);
  return { rows, rowCount: rows.count ?? rows.length };
};
const pool = {
  query: (query, params = []) => execute(getSql(), query, params),
  connect: async () => {
    const client = await getSql().reserve();
    return { query: (query, params = []) => execute(client, query, params), release: () => client.release() };
  }
};
const SB = process.env.SUPABASE_URL;
const KEY = process.env.SUPABASE_ANON_KEY;
const headers = { "access-control-allow-origin": "*", "access-control-allow-headers": "authorization, apikey, content-type", "access-control-allow-methods": "POST, OPTIONS, GET", "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };
const reply = (v, s = 200) => new Response(JSON.stringify(v), { status: s, headers });
const clean = (v, n = 100) => typeof v === "string" ? v.trim().slice(0, n) : "";
const slug = v => v.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "").slice(0, 48);
const fail = code => { throw Object.assign(new Error(code), { code }); };

async function getProfile(req, serverId = "") {
  const token = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "").trim();
  if (!token || !SB || !KEY) fail("AUTH_REQUIRED");
  const response = await fetch(SB + "/functions/v1/castdoo-neon-identity", {
    method: "POST",
    headers: { apikey: KEY, authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify(serverId ? { server_id: serverId } : {})
  });
  const payload = await response.json().catch(() => ({ ok: false, error: "IDENTITY_RESPONSE_INVALID" }));
  if (!response.ok || !payload.ok || !payload.profile?.id) fail(payload.error || "INVALID_TOKEN");
  return { profile: payload.profile, token, membership: payload.membership || null };
}
async function getMembership(sid, profileId, legacy = null) {
  let member = await pool.query("SELECT m.server_id,m.profile_id,m.role_id,m.nickname,m.joined_at,r.name AS role_name,r.permissions FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id AND r.server_id=m.server_id WHERE m.server_id=$1 AND m.profile_id=$2", [sid, profileId]);
  if (!member.rowCount) {
    const owner=await pool.query("SELECT owner_profile_id,settings ? 'legacy_members_synced_at' AS legacy_synced FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
    const isOwner=owner.rowCount && owner.rows[0].owner_profile_id===profileId;
    const canBootstrapLegacy=owner.rowCount && owner.rows[0].legacy_synced!==true && legacy?.server_id===sid && legacy?.is_member===true && legacy?.is_banned!==true;
    if (isOwner || canBootstrapLegacy) {
      let roleId=null;
      if(isOwner){
        const ownerRole=await pool.query("SELECT id FROM public.castdoo_registry_roles WHERE server_id=$1 AND name='Owner' ORDER BY position DESC LIMIT 1", [sid]);
        if(ownerRole.rowCount) roleId=ownerRole.rows[0].id;
      }else if(legacy.role_id){
        const role=await pool.query("SELECT id FROM public.castdoo_registry_roles WHERE server_id=$1 AND id=$2", [sid,legacy.role_id]);
        if(role.rowCount) roleId=role.rows[0].id;
      }
      await pool.query("INSERT INTO public.castdoo_registry_members(server_id,profile_id,role_id) VALUES($1,$2,$3) ON CONFLICT(server_id,profile_id) DO NOTHING", [sid,profileId,roleId]);
      member = await pool.query("SELECT m.server_id,m.profile_id,m.role_id,m.nickname,m.joined_at,r.name AS role_name,r.permissions FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id AND r.server_id=m.server_id WHERE m.server_id=$1 AND m.profile_id=$2", [sid, profileId]);
    }
  }
  const ban = await pool.query("SELECT profile_id FROM public.castdoo_registry_bans WHERE server_id=$1 AND profile_id=$2 AND (expires_at IS NULL OR expires_at>now())", [sid, profileId]);
  if (!member.rowCount) return { is_member:false, is_banned:!!ban.rowCount, permissions:[] };
  const permissions = Array.isArray(member.rows[0].permissions) ? member.rows[0].permissions : ["View channels","Send messages"];
  return { ...member.rows[0], is_member:true, is_banned:!!ban.rowCount, permissions };
}
async function syncLegacyMembers(sid, identity) {
  const state=await pool.query("SELECT settings->>'legacy_members_synced_at' AS synced_at FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
  if(!state.rowCount) fail("SERVER_NOT_FOUND");
  if(state.rows[0].synced_at) return;
  if (!SB || !KEY || !identity.token) fail("LEGACY_SYNC_UNAVAILABLE");
  let offset=0;
  for(let pageNumber=0;pageNumber<10000;pageNumber++) {
    const response=await fetch(SB+"/functions/v1/castdoo-neon-identity",{
      method:"POST",
      headers:{apikey:KEY,authorization:"Bearer "+identity.token,"content-type":"application/json"},
      body:JSON.stringify({action:"list_legacy_members",server_id:sid,offset})
    });
    const payload=await response.json().catch(()=>({ok:false,error:"LEGACY_SYNC_RESPONSE_INVALID"}));
    if(!response.ok||!payload.ok) fail(payload.error||"LEGACY_SYNC_FAILED");
    const c=await pool.connect();
    try {
      await c.query("BEGIN");
      const roleMap=new Map();
      for(const role of (payload.roles||[]).slice(0,100)) {
        const name=clean(role.name,32);
        if(!name) continue;
        const permissions=Array.isArray(role.permissions)?role.permissions.filter(x=>typeof x==="string").slice(0,32):["View channels","Send messages"];
        const color=/^#[0-9a-fA-F]{6}$/.test(clean(role.color,7))?role.color:"#A7B0C0";
        const saved=await c.query("INSERT INTO public.castdoo_registry_roles(server_id,name,color,position,permissions,is_system) VALUES($1,$2,$3,$4,$5::jsonb,$6) ON CONFLICT(server_id,name) DO UPDATE SET color=EXCLUDED.color,position=EXCLUDED.position,permissions=EXCLUDED.permissions,is_system=EXCLUDED.is_system RETURNING id,name", [sid,name,color,Math.min(100,Math.max(0,Number(role.position)||0)),JSON.stringify(permissions),role.is_system===true]);
        roleMap.set(String(role.id),saved.rows[0].id);
      }
      const members=(payload.members||[]).map(member=>{
        const profileId=clean(member.profile_id,64);
        const joinedAt=member.joined_at&&!Number.isNaN(Date.parse(member.joined_at))?new Date(member.joined_at).toISOString():new Date().toISOString();
        return {profile_id:profileId,role_id:member.role_id?roleMap.get(String(member.role_id))||null:null,nickname:clean(member.nickname,32)||null,joined_at:joinedAt};
      }).filter(member=>member.profile_id);
      for(let offset=0;offset<members.length;offset+=200) {
        const batch=members.slice(offset,offset+200),params=[sid];
        const values=batch.map((member,index)=>{
          const base=2+index*4;
          params.push(member.profile_id,member.role_id,member.nickname,member.joined_at);
          return `($1,$${base},$${base+1}::uuid,$${base+2},$${base+3}::timestamptz,now())`;
        });
        await c.query(
          "INSERT INTO public.castdoo_registry_members(server_id,profile_id,role_id,nickname,joined_at,updated_at) VALUES "+values.join(",")+" ON CONFLICT(server_id,profile_id) DO UPDATE SET role_id=EXCLUDED.role_id,nickname=EXCLUDED.nickname,joined_at=LEAST(public.castdoo_registry_members.joined_at,EXCLUDED.joined_at),updated_at=now()",
          params
        );
      }
      const bans=(payload.bans||[]).map(ban=>({
        profile_id:clean(ban.profile_id,64),
        actor_profile_id:clean(ban.actor_profile_id,64)||identity.profile.id,
        reason:clean(ban.reason,300),
        expires_at:ban.expires_at&&!Number.isNaN(Date.parse(ban.expires_at))?new Date(ban.expires_at).toISOString():null
      })).filter(ban=>ban.profile_id);
      for(let offset=0;offset<bans.length;offset+=200) {
        const batch=bans.slice(offset,offset+200),params=[sid];
        const values=batch.map((ban,index)=>{
          const base=2+index*4;
          params.push(ban.profile_id,ban.actor_profile_id,ban.reason,ban.expires_at);
          return `($1,$${base},$${base+1},$${base+2},$${base+3}::timestamptz)`;
        });
        await c.query(
          "INSERT INTO public.castdoo_registry_bans(server_id,profile_id,actor_profile_id,reason,expires_at) VALUES "+values.join(",")+" ON CONFLICT(server_id,profile_id) DO UPDATE SET actor_profile_id=EXCLUDED.actor_profile_id,reason=EXCLUDED.reason,expires_at=EXCLUDED.expires_at",
          params
        );
      }
      await c.query("COMMIT");
    } catch(error) {
      await c.query("ROLLBACK");
      throw error;
    } finally { c.release(); }
    if(payload.next_offset===null||payload.next_offset===undefined) break;
    offset=Number(payload.next_offset);
    if(!Number.isSafeInteger(offset)||offset<0) fail("LEGACY_SYNC_CURSOR_INVALID");
    if(pageNumber===9999) fail("LEGACY_SYNC_PAGE_LIMIT");
  }
  await pool.query("UPDATE public.castdoo_registry_servers SET member_count=(SELECT count(*)::integer FROM public.castdoo_registry_members WHERE server_id=$1),settings=COALESCE(settings,'{}'::jsonb)||jsonb_build_object('legacy_members_synced_at',now()),updated_at=now() WHERE id=$1", [sid]);
}
async function requirePermission(sid, identity, permission) {
  const r = await pool.query("SELECT * FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
  if (!r.rowCount) fail("SERVER_NOT_FOUND");
  if (r.rows[0].owner_profile_id === identity.profile.id) return r.rows[0];
  const membership = await getMembership(sid, identity.profile.id, identity.membership);
  if (membership.is_banned) fail("BANNED_FROM_SERVER");
  if (!membership.is_member) fail("NOT_A_MEMBER");
  if (!membership.permissions.includes("*") && !membership.permissions.includes(permission)) fail("PERMISSION_DENIED");
  return r.rows[0];
}
async function run(action, b, identity) {
  const profile = identity.profile, token = identity.token, sid = clean(b.server_id, 64);
  const requiredPermission = { create_category:"Manage channels", create_channel:"Manage channels", delete_channel:"Manage channels", create_role:"Manage roles", delete_role:"Manage roles", create_invite:"Create invites", ban_member:"Ban members", unban_member:"Ban members" }[action];
  if (requiredPermission) await requirePermission(sid, identity, requiredPermission);
  if (action === "list_servers") {
    const r = await pool.query("SELECT id,slug,name,description,owner_profile_id,icon_object_key,banner_object_key,visibility,discoverable,default_channel_id,member_count,created_at FROM public.castdoo_registry_servers WHERE deleted_at IS NULL AND visibility='public' AND discoverable=true ORDER BY created_at DESC LIMIT 100");
    return { servers: r.rows };
  }
  if (action === "create_server") {
    const name = clean(b.name, 80), description = clean(b.description, 500);
    if (name.length < 2) fail("INVALID_SERVER_NAME");
    const id = crypto.randomUUID(), base = slug(name) || "community";
    const serverSlug = base + "-" + crypto.randomUUID().slice(0, 6);
    const visibility = ["public", "private", "unlisted"].includes(b.visibility) ? b.visibility : "public";
    const c = await pool.connect();
    try {
      await c.query("BEGIN");
      const server = (await c.query("INSERT INTO public.castdoo_registry_servers(id,slug,name,description,owner_profile_id,visibility,discoverable,r2_manifest_key,member_count) VALUES($1,$2,$3,$4,$5,$6,$7,$8,1) RETURNING *", [id, serverSlug, name, description, profile.id, visibility, b.discoverable !== false, "servers/" + id + "/manifest.json"])).rows[0];
      const role = (await c.query("INSERT INTO public.castdoo_registry_roles(server_id,name,color,position,permissions,is_system) VALUES($1,'Owner','#E4B84B',100,jsonb_build_array('*'),true) RETURNING *", [id])).rows[0];
      await c.query("INSERT INTO public.castdoo_registry_members(server_id,profile_id,role_id) VALUES($1,$2,$3)", [id, profile.id, role.id]);
      const category = (await c.query("INSERT INTO public.castdoo_registry_categories(server_id,name,position) VALUES($1,'TEXT CHANNELS',0) RETURNING *", [id])).rows[0];
      const channel = (await c.query("INSERT INTO public.castdoo_registry_channels(server_id,category_id,name,topic,position) VALUES($1,$2,'general','Start the conversation',0) RETURNING *", [id, category.id])).rows[0];
      await c.query("UPDATE public.castdoo_registry_servers SET default_channel_id=$1 WHERE id=$2", [channel.id, id]);
      await c.query("COMMIT");
      return { server: { ...server, default_channel_id: channel.id }, roles: [role], category, channel };
    } catch (e) { await c.query("ROLLBACK"); throw e; } finally { c.release(); }
  }
  if (action === "get_server") {
    const s = await pool.query("SELECT id,slug,name,description,owner_profile_id,icon_object_key,banner_object_key,visibility,discoverable,default_channel_id,member_count,created_at FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
    if (!s.rowCount) fail("SERVER_NOT_FOUND");
    const membership = await getMembership(sid, profile.id, identity.membership);
    if (membership.is_banned) fail("BANNED_FROM_SERVER");
    if (s.rows[0].visibility !== "public" && s.rows[0].owner_profile_id !== profile.id && !membership.is_member) fail("SERVER_PRIVATE");
    const [cats, channels, roles] = await Promise.all([
      pool.query("SELECT id,name,position FROM public.castdoo_registry_categories WHERE server_id=$1 ORDER BY position", [sid]),
      pool.query("SELECT id,category_id,name,topic,position,read_only,slow_mode_seconds FROM public.castdoo_registry_channels WHERE server_id=$1 ORDER BY position", [sid]),
      pool.query("SELECT id,name,color,position,permissions FROM public.castdoo_registry_roles WHERE server_id=$1 ORDER BY position DESC", [sid])
    ]);
    return { server: s.rows[0], categories: cats.rows, channels: channels.rows, roles: roles.rows, is_member:membership.is_member, current_profile_id:profile.id };
  }
  if (action === "update_server") {
    await requirePermission(sid, identity, "Manage server");
    const sets = [], vals = [], add = (k,v) => { vals.push(v); sets.push(k + "=$" + vals.length); };
    if ("name" in b) { const n = clean(b.name,80); if (n.length < 2) fail("INVALID_SERVER_NAME"); add("name",n); }
    if ("description" in b) add("description",clean(b.description,500));
    if (["public","private","unlisted"].includes(b.visibility)) add("visibility",b.visibility);
    if (typeof b.discoverable === "boolean") add("discoverable",b.discoverable);
    if ("icon_object_key" in b) add("icon_object_key",clean(b.icon_object_key,300)||null);
    if ("banner_object_key" in b) add("banner_object_key",clean(b.banner_object_key,300)||null);
    add("updated_at",new Date().toISOString()); vals.push(sid);
    const r = await pool.query("UPDATE public.castdoo_registry_servers SET " + sets.join(",") + " WHERE id=$" + vals.length + " RETURNING *", vals);
    return { server: r.rows[0] };
  }
  if (action === "delete_server") {
    await requirePermission(sid, identity, "Manage server");
    await pool.query("UPDATE public.castdoo_registry_servers SET deleted_at=now(),discoverable=false,updated_at=now() WHERE id=$1",[sid]);
    return { deleted:true };
  }
  if (action === "prepare_message") {
    await syncLegacyMembers(sid, identity);
    await requirePermission(sid, identity, "Send messages");
    const channelId=clean(b.channel_id,64);
    const channel=await pool.query("SELECT id,server_id,name,read_only,slow_mode_seconds FROM public.castdoo_registry_channels WHERE server_id=$1 AND id=$2", [sid,channelId]);
    if(!channel.rowCount) fail("CHANNEL_NOT_FOUND");
    if(channel.rows[0].read_only) fail("CHANNEL_READ_ONLY");
    const configuredSlowMs=Math.max(0,Number(channel.rows[0].slow_mode_seconds)||0)*1000;
    const cooldownMs=Math.min(21600000,Math.max(250,configuredSlowMs));
    const reserved=await pool.query("INSERT INTO public.castdoo_registry_message_throttle(server_id,channel_id,profile_id,last_sent_at) VALUES($1,$2,$3,now()) ON CONFLICT(server_id,channel_id,profile_id) DO UPDATE SET last_sent_at=now() WHERE public.castdoo_registry_message_throttle.last_sent_at <= now() - ($4::double precision * interval '1 millisecond') RETURNING last_sent_at", [sid,channelId,identity.profile.id,cooldownMs]);
    if(!reserved.rowCount) fail("SLOW_MODE");
    return { channel:channel.rows[0], profile:identity.profile, reserved:true };
  }
  if (action === "reserve_message_slot") {
    await requirePermission(sid, identity, "Send messages");
    const channelId=clean(b.channel_id,64);
    const channel=await pool.query("SELECT id FROM public.castdoo_registry_channels WHERE server_id=$1 AND id=$2", [sid,channelId]);
    if(!channel.rowCount) fail("CHANNEL_NOT_FOUND");
    const requestedMs=Number(b.cooldown_ms)||Number(b.cooldown_seconds)*1000||250;
    const cooldownMs=Math.min(21600000,Math.max(250,requestedMs));
    const reserved=await pool.query("INSERT INTO public.castdoo_registry_message_throttle(server_id,channel_id,profile_id,last_sent_at) VALUES($1,$2,$3,now()) ON CONFLICT(server_id,channel_id,profile_id) DO UPDATE SET last_sent_at=now() WHERE public.castdoo_registry_message_throttle.last_sent_at <= now() - ($4::double precision * interval '1 millisecond') RETURNING last_sent_at", [sid,channelId,profile.id,cooldownMs]);
    if(!reserved.rowCount) fail("SLOW_MODE");
    return { reserved:true, last_sent_at:reserved.rows[0].last_sent_at };
  }
  if (action === "get_channel") {
    await syncLegacyMembers(sid, identity);
    await requirePermission(sid, identity, "View channels");
    const channel=await pool.query("SELECT id,server_id,name,read_only,slow_mode_seconds FROM public.castdoo_registry_channels WHERE server_id=$1 AND id=$2", [sid,clean(b.channel_id,64)]);
    if(!channel.rowCount) fail("CHANNEL_NOT_FOUND");
    return { channel:channel.rows[0] };
  }
  if (action === "check_permission") {
    await syncLegacyMembers(sid, identity);
    const permission=clean(b.permission,64);
    const allowed=["View channels","Send messages","Manage messages","Manage channels","Manage members","Kick members","Ban members","Create invites","Manage invites","Manage roles","Manage server"];
    if(!allowed.includes(permission)) fail("INVALID_PERMISSION");
    await requirePermission(sid, identity, permission);
    return { allowed:true };
  }
  if (action === "join_server") {
    const server = await pool.query("SELECT id,visibility,deleted_at FROM public.castdoo_registry_servers WHERE id=$1", [sid]);
    if (!server.rowCount || server.rows[0].deleted_at) fail("SERVER_NOT_FOUND");
    if (server.rows[0].visibility === "private") fail("INVITE_REQUIRED");
    const state = await getMembership(sid, profile.id);
    if (state.is_banned) fail("BANNED_FROM_SERVER");
    await pool.query("INSERT INTO public.castdoo_registry_members(server_id,profile_id) VALUES($1,$2) ON CONFLICT(server_id,profile_id) DO NOTHING", [sid, profile.id]);
    const count = await pool.query("SELECT count(*)::integer AS n FROM public.castdoo_registry_members WHERE server_id=$1", [sid]);
    await pool.query("UPDATE public.castdoo_registry_servers SET member_count=$1,updated_at=now() WHERE id=$2", [Number(count.rows[0].n)||0,sid]);
    return { joined:true, server_id:sid };
  }
  if (action === "leave_server") {
    const server = await pool.query("SELECT owner_profile_id FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
    if (!server.rowCount) fail("SERVER_NOT_FOUND");
    if (server.rows[0].owner_profile_id === profile.id) fail("TRANSFER_OWNERSHIP_OR_DELETE_SERVER");
    await pool.query("DELETE FROM public.castdoo_registry_members WHERE server_id=$1 AND profile_id=$2", [sid,profile.id]);
    const count = await pool.query("SELECT count(*)::integer AS n FROM public.castdoo_registry_members WHERE server_id=$1", [sid]);
    await pool.query("UPDATE public.castdoo_registry_servers SET member_count=$1,updated_at=now() WHERE id=$2", [Number(count.rows[0].n)||0,sid]);
    return { left:true };
  }
  if (action === "list_members") {
    await syncLegacyMembers(sid, identity);
    await requirePermission(sid, identity, "View channels");
    const limit=Math.min(100,Math.max(1,Number(b.limit)||50));
    let cursorTime=null,cursorProfile="";
    if(b.cursor){
      const parts=String(b.cursor).split("|");
      if(parts.length!==2||Number.isNaN(Date.parse(parts[0]))||!parts[1]) fail("INVALID_MEMBER_CURSOR");
      cursorTime=parts[0];
      cursorProfile=clean(parts[1],64);
    }
    const [page,total]=await Promise.all([
      pool.query("SELECT m.profile_id,m.nickname,m.joined_at,m.role_id,r.name AS role_name,r.color AS role_color FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id AND r.server_id=m.server_id WHERE m.server_id=$1 AND ($2::timestamptz IS NULL OR (m.joined_at,m.profile_id)>($2::timestamptz,$3::text)) ORDER BY m.joined_at ASC,m.profile_id ASC LIMIT $4", [sid,cursorTime,cursorProfile,limit+1]),
      pool.query("SELECT count(*)::integer AS total FROM public.castdoo_registry_members WHERE server_id=$1", [sid])
    ]);
    const hasMore=page.rows.length>limit;
    const members=page.rows.slice(0,limit);
    const last=members[members.length-1];
    return { members, total:Number(total.rows[0]?.total||0), next_cursor:hasMore&&last?String(last.joined_at)+"|"+String(last.profile_id):null };
  }
  if (action === "update_member_role") {
    await requirePermission(sid, identity, "Manage roles");
    const target=clean(b.profile_id,64),roleId=clean(b.role_id,64);
    if (!target || target===profile.id) fail("INVALID_MEMBER");
    const role=await pool.query("SELECT id,name,position FROM public.castdoo_registry_roles WHERE server_id=$1 AND id=$2", [sid,roleId]);
    if (!role.rowCount) fail("ROLE_NOT_FOUND");
    if (role.rows[0].name==="Owner" || Number(role.rows[0].position)>=100) fail("OWNER_ROLE_LOCKED");
    const targetMember=await pool.query("SELECT m.profile_id,r.position FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id WHERE m.server_id=$1 AND m.profile_id=$2", [sid,target]);
    if (!targetMember.rowCount) fail("MEMBER_NOT_FOUND");
    if (Number(targetMember.rows[0].position)>=100) fail("OWNER_ROLE_LOCKED");
    await pool.query("UPDATE public.castdoo_registry_members SET role_id=$1,updated_at=now() WHERE server_id=$2 AND profile_id=$3", [roleId,sid,target]);
    return { updated:true };
  }
  if (action === "moderate_member") {
    const target=clean(b.profile_id,64),op=clean(b.operation,16);
    if (!target || target===profile.id || !["kick","ban"].includes(op)) fail("INVALID_MEMBER");
    await requirePermission(sid, identity, op==="ban" ? "Ban members" : "Kick members");
    const targetMember=await pool.query("SELECT m.profile_id,r.position FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id WHERE m.server_id=$1 AND m.profile_id=$2", [sid,target]);
    if (!targetMember.rowCount) fail("MEMBER_NOT_FOUND");
    if (Number(targetMember.rows[0].position)>=100) fail("OWNER_ROLE_LOCKED");
    if (op==="ban") {
      const expires=Number(b.expires_in_hours)>0?new Date(Date.now()+Math.min(8760,Number(b.expires_in_hours))*3600000).toISOString():null;
      await pool.query("INSERT INTO public.castdoo_registry_bans(server_id,profile_id,actor_profile_id,reason,expires_at) VALUES($1,$2,$3,$4,$5) ON CONFLICT(server_id,profile_id) DO UPDATE SET actor_profile_id=EXCLUDED.actor_profile_id,reason=EXCLUDED.reason,expires_at=EXCLUDED.expires_at,created_at=now()", [sid,target,profile.id,clean(b.reason,300),expires]);
    }
    await pool.query("DELETE FROM public.castdoo_registry_members WHERE server_id=$1 AND profile_id=$2", [sid,target]);
    const count=await pool.query("SELECT count(*)::integer AS n FROM public.castdoo_registry_members WHERE server_id=$1", [sid]);
    await pool.query("UPDATE public.castdoo_registry_servers SET member_count=$1,updated_at=now() WHERE id=$2", [Number(count.rows[0].n)||0,sid]);
    return { moderated:true, operation:op };
  }
  if (action === "create_category") {
    const name=clean(b.name,50); if(!name)fail("INVALID_CATEGORY");
    const r=await pool.query("INSERT INTO public.castdoo_registry_categories(server_id,name,position) VALUES($1,$2,$3) RETURNING *",[sid,name,Number(b.position)||0]);
    return {category:r.rows[0]};
  }
  if (action === "create_channel") {
    const name=slug(clean(b.name,64)); if(!name)fail("INVALID_CHANNEL_NAME");
    const r=await pool.query("INSERT INTO public.castdoo_registry_channels(server_id,category_id,name,topic,position,read_only,slow_mode_seconds) VALUES($1,$2,$3,$4,$5,$6,$7) RETURNING *",[sid,clean(b.category_id,64)||null,name,clean(b.topic,160),Number(b.position)||0,b.read_only===true,Math.min(21600,Math.max(0,Number(b.slow_mode_seconds)||0))]);
    return {channel:r.rows[0]};
  }
  if (action === "delete_channel") {
    const id=clean(b.channel_id,64),r=await pool.query("SELECT c.id,c.name,s.default_channel_id FROM public.castdoo_registry_channels c JOIN public.castdoo_registry_servers s ON s.id=c.server_id WHERE c.server_id=$1 AND c.id=$2",[sid,id]);
    if(!r.rowCount)fail("CHANNEL_NOT_FOUND"); if(r.rows[0].id===r.rows[0].default_channel_id||r.rows[0].name==="general")fail("DEFAULT_CHANNEL_REQUIRED");
    await pool.query("DELETE FROM public.castdoo_registry_channels WHERE id=$1",[id]); return {deleted:true};
  }
  if (action === "create_role") {
    const name=clean(b.name,32); if(!name)fail("INVALID_ROLE");
    const allowed=["View channels","Send messages","Manage messages","Manage channels","Manage members","Kick members","Ban members","Create invites","Manage invites","Manage roles","Manage server"];
    const permissions=Array.isArray(b.permissions)?b.permissions.filter(x=>allowed.includes(x)):["View channels","Send messages"];
    const color=/^#[0-9a-fA-F]{6}$/.test(clean(b.color,7))?b.color:"#A7B0C0";
    const r=await pool.query("INSERT INTO public.castdoo_registry_roles(server_id,name,color,position,permissions,is_system) VALUES($1,$2,$3,$4,$5::jsonb,false) RETURNING *",[sid,name,color,Math.min(90,Math.max(1,Number(b.position)||20)),JSON.stringify(permissions)]);
    return {role:r.rows[0]};
  }
  if (action === "delete_role") {
    const id=clean(b.role_id,64),r=await pool.query("SELECT id,name,is_system FROM public.castdoo_registry_roles WHERE server_id=$1 AND id=$2",[sid,id]);
    if(!r.rowCount)fail("ROLE_NOT_FOUND"); if(r.rows[0].is_system||r.rows[0].name==="Owner")fail("SYSTEM_ROLE_LOCKED");
    await pool.query("DELETE FROM public.castdoo_registry_roles WHERE id=$1",[id]); return {deleted:true};
  }
  if (action === "ban_member") {
    const target = clean(b.profile_id, 64);
    if (!target || target===profile.id) fail("INVALID_MEMBER");
    await requirePermission(sid, identity, "Ban members");
    const targetMember=await pool.query("SELECT m.profile_id,r.position FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.id=m.role_id WHERE m.server_id=$1 AND m.profile_id=$2", [sid,target]);
    if (!targetMember.rowCount) fail("MEMBER_NOT_FOUND");
    if (Number(targetMember.rows[0].position)>=100) fail("OWNER_ROLE_LOCKED");
    const reason = clean(b.reason, 300);
    const expires = b.expires_at && !Number.isNaN(Date.parse(b.expires_at)) ? new Date(b.expires_at).toISOString() : null;
    await pool.query("INSERT INTO public.castdoo_registry_bans(server_id,profile_id,actor_profile_id,reason,expires_at) VALUES($1,$2,$3,$4,$5) ON CONFLICT(server_id,profile_id) DO UPDATE SET actor_profile_id=EXCLUDED.actor_profile_id,reason=EXCLUDED.reason,expires_at=EXCLUDED.expires_at,created_at=now()", [sid, target, profile.id, reason, expires]);
    await pool.query("DELETE FROM public.castdoo_registry_members WHERE server_id=$1 AND profile_id=$2", [sid,target]);
    const total=await pool.query("SELECT count(*)::integer AS n FROM public.castdoo_registry_members WHERE server_id=$1", [sid]);
    await pool.query("UPDATE public.castdoo_registry_servers SET member_count=$1,updated_at=now() WHERE id=$2", [Number(total.rows[0].n)||0,sid]);
    return { banned: true };
  }
  if (action === "unban_member") {
    const target = clean(b.profile_id, 64);
    const result = await pool.query("DELETE FROM public.castdoo_registry_bans WHERE server_id=$1 AND profile_id=$2", [sid, target]);
    return { unbanned: result.rowCount > 0 };
  }
  if (action === "create_invite") {
    const alphabet="ABCDEFGHJKLMNPQRSTUVWXYZ23456789",bytes=crypto.getRandomValues(new Uint8Array(10));
    const code=Array.from(bytes,x=>alphabet[x%alphabet.length]).join("");
    const hours=Number(b.expires_in_hours),expires=hours>0?new Date(Date.now()+Math.min(8760,hours)*3600000).toISOString():null;
    const max=Number(b.max_uses)>0?Number(b.max_uses):null;
    const r=await pool.query("INSERT INTO public.castdoo_registry_invites(server_id,code,created_by_profile_id,max_uses,expires_at) VALUES($1,$2,$3,$4,$5) RETURNING *",[sid,code,profile.id,max,expires]);
    return {invite:r.rows[0]};
  }
  if (action === "refresh_member_count") {
    const server = await pool.query("SELECT id FROM public.castdoo_registry_servers WHERE id=$1 AND deleted_at IS NULL", [sid]);
    if (!server.rowCount) fail("SERVER_NOT_FOUND");
    await requirePermission(sid, identity, "View channels");
    const total = await pool.query("SELECT count(*)::integer AS n FROM public.castdoo_registry_members WHERE server_id=$1", [sid]);
    const count = Number(total.rows[0]?.n) || 0;
    await pool.query("UPDATE public.castdoo_registry_servers SET member_count=$1,updated_at=now() WHERE id=$2", [count, sid]);
    return { member_count: count };
  }
  if (action === "join_invite") {
    const c=await pool.connect();
    try {
      await c.query("BEGIN");
      const r=await c.query("SELECT * FROM public.castdoo_registry_invites WHERE code=$1 AND revoked_at IS NULL FOR UPDATE",[clean(b.code,16)]);
      if(!r.rowCount)fail("INVITE_INVALID");
      const i=r.rows[0];
      if((i.expires_at&&Date.parse(i.expires_at)<Date.now())||(i.max_uses&&i.uses>=i.max_uses))fail("INVITE_INVALID");
      const banned=await c.query("SELECT profile_id FROM public.castdoo_registry_bans WHERE server_id=$1 AND profile_id=$2 AND (expires_at IS NULL OR expires_at>now())",[i.server_id,profile.id]);
      if(banned.rowCount)fail("BANNED_FROM_SERVER");
      await c.query("INSERT INTO public.castdoo_registry_members(server_id,profile_id) VALUES($1,$2) ON CONFLICT(server_id,profile_id) DO NOTHING",[i.server_id,profile.id]);
      await c.query("UPDATE public.castdoo_registry_invites SET uses=uses+1 WHERE id=$1",[i.id]);
      await c.query("UPDATE public.castdoo_registry_servers SET member_count=(SELECT count(*)::integer FROM public.castdoo_registry_members WHERE server_id=$1),updated_at=now() WHERE id=$1",[i.server_id]);
      await c.query("COMMIT"); return {server_id:i.server_id,invite_id:i.id,joined:true};
    } catch(e) { await c.query("ROLLBACK"); throw e; } finally { c.release(); }
  }
  fail("UNKNOWN_ACTION");
}
export default { async fetch(req) {
  if(req.method==="OPTIONS") return new Response(null,{status:204,headers});
  if(req.method==="GET" && new URL(req.url).pathname==="/health") {
    return reply({ok:true,service:"castdoo-neon-registry",runtime:process.version,databaseUrlConfigured:Boolean(process.env.DATABASE_URL)});
  }
  if(req.method==="GET" && new URL(req.url).pathname==="/health/db") {
    try { await pool.query("SELECT 1"); return reply({ok:true,database:"connected"}); }
    catch (error) { console.error("registry-db-health",error); return reply({ok:false,database:"unavailable",error:error instanceof Error?error.message:"DATABASE_ERROR"},503); }
  }
  if(req.method!=="POST") return reply({ok:false,error:"METHOD_NOT_ALLOWED"},405);
  const declared=Number(req.headers.get("content-length")||0);
  if(declared>16384)return reply({ok:false,error:"REQUEST_TOO_LARGE"},413);
  try {
    const raw=await req.text();
    if(new TextEncoder().encode(raw).byteLength>16384)return reply({ok:false,error:"REQUEST_TOO_LARGE"},413);
    let body;try{body=JSON.parse(raw)}catch{return reply({ok:false,error:"INVALID_JSON"},400)}
    const action=clean(body.action,40),identity=await getProfile(req,clean(body.server_id,64));
    return reply({ok:true,...await run(action,body,identity)});
  }
  catch(e) {
    const code=e?.code||e?.message||"SERVER_ERROR";
    const known=["AUTH_REQUIRED","INVALID_TOKEN","PROFILE_NOT_READY","PROFILE_LOOKUP_FAILED","MEMBERSHIP_LOOKUP_FAILED","PERMISSION_LOOKUP_FAILED","SERVER_PRIVATE","NOT_A_MEMBER","PERMISSION_DENIED","SERVER_NOT_FOUND","INVALID_SERVER_NAME","INVALID_CATEGORY","INVALID_CHANNEL_NAME","CHANNEL_NOT_FOUND","DEFAULT_CHANNEL_REQUIRED","ROLE_NOT_FOUND","SYSTEM_ROLE_LOCKED","INVALID_ROLE","INVALID_MEMBER","INVITE_INVALID","BANNED_FROM_SERVER","MEMBERSHIP_CONTEXT_REQUIRED","MEMBER_NOT_FOUND","OWNER_ROLE_LOCKED","INVALID_MEMBER","INVITE_REQUIRED","TRANSFER_OWNERSHIP_OR_DELETE_SERVER","INVALID_PERMISSION","CHANNEL_NOT_FOUND","CHANNEL_READ_ONLY","SLOW_MODE","LEGACY_SYNC_UNAVAILABLE","LEGACY_SYNC_FAILED","PERMISSION_DENIED","REQUEST_TOO_LARGE","UNKNOWN_ACTION"];
    const status=["AUTH_REQUIRED","INVALID_TOKEN"].includes(code)?401:known.includes(code)?400:500;
    if(status===500) console.error("castdoo-neon-registry",e);
    return reply({ok:false,error:known.includes(code)?code:"SERVER_ERROR"},status);
  }
} };
