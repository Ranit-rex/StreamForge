import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";

const URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin = createClient(URL, SERVICE, { auth: { persistSession: false, autoRefreshToken: false } });
const FIREBASE_PROJECT = "castdoo";
const jwks = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const headers = { "Access-Control-Allow-Origin": "*", "Access-Control-Allow-Headers": "authorization, apikey, content-type", "Access-Control-Allow-Methods": "POST, OPTIONS", "Content-Type": "application/json" };
const json = (data: unknown, status = 200) => new Response(JSON.stringify(data), { status, headers });
const clean = (v: unknown, max = 80) => typeof v === "string" ? v.trim().slice(0, max) : "";
const slugify = (v: string) => v.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g, "-").replace(/^-|-$/g, "").slice(0, 48);
const err = (code: string): never => { throw new Error(code); };

async function caller(req: Request) {
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
  if (!token) err("AUTH_REQUIRED");
  let claims: Record<string, unknown>;
  try { claims = decodeJwt(token) as Record<string, unknown>; } catch { err("INVALID_TOKEN"); }
  const issuer = String(claims.iss ?? "");
  if (issuer === `https://securetoken.google.com/${FIREBASE_PROJECT}`) {
    const verified = await jwtVerify(token, jwks, { issuer, audience: FIREBASE_PROJECT, algorithms: ["RS256"] });
    const uid = String(verified.payload.sub ?? "");
    if (!uid) err("INVALID_TOKEN");
    return { provider: "firebase" as const, subject: uid };
  }
  const { data, error } = await admin.auth.getUser(token);
  if (error || !data.user) err("INVALID_TOKEN");
  return { provider: "supabase" as const, subject: data.user.id };
}
async function profileId(c: Awaited<ReturnType<typeof caller>>) {
  const col = c.provider === "firebase" ? "firebase_uid" : "auth_user_id";
  const { data, error } = await admin.from("profiles").select("id,display_name,username,avatar_url,public_id").eq(col, c.subject).maybeSingle();
  if (error) throw error;
  if (!data) err("PROFILE_NOT_READY");
  return data;
}
async function membership(serverId: string, userId: string) {
  const { data, error } = await admin.from("castdoo_server_members").select("server_id,profile_id,role_id,nickname,castdoo_server_roles(name,permissions)").eq("server_id", serverId).eq("profile_id", userId).maybeSingle();
  if (error) throw error;
  if (!data) err("NOT_A_MEMBER");
  const role = (data as any).castdoo_server_roles;
  return { ...data, roleName: role?.name ?? "Member", permissions: Array.isArray(role?.permissions) ? role.permissions as string[] : [] };
}
async function requirePermission(serverId: string, userId: string, permission: string) {
  const { data: server, error } = await admin.from("castdoo_servers").select("owner_profile_id").eq("id", serverId).is("deleted_at", null).maybeSingle();
  if (error) throw error;
  if (!server) err("SERVER_NOT_FOUND");
  if (server.owner_profile_id === userId) return { roleName: "Owner", permissions: ["*"] };
  const m = await membership(serverId, userId);
  if (!m.permissions.includes("*") && !m.permissions.includes(permission)) err("PERMISSION_DENIED");
  return m;
}
const ownerPerms = ["*"];
const adminPerms = ["Manage server","Manage channels","Manage roles","Manage members","Kick members","Ban members","Manage messages","Create invites","Manage invites","View channels","Send messages"];
const modPerms = ["Manage messages","Kick members","Ban members","Manage members","Create invites","View channels","Send messages"];
const memberPerms = ["View channels","Send messages"];

async function run(action: string, input: Record<string, unknown>, user: any) {
  const me = await profileId(user);
  const serverId = clean(input.server_id, 64);
  if (action === "list_servers") {
    const [publicRows, joinedRows] = await Promise.all([
      admin.from("castdoo_servers").select("id,slug,name,description,owner_profile_id,icon_object_key,banner_object_key,visibility,discoverable,member_count,created_at").is("deleted_at", null).eq("visibility","public").eq("discoverable",true).order("created_at",{ascending:false}).limit(100),
      admin.from("castdoo_server_members").select("server_id,castdoo_servers(id,slug,name,description,icon_object_key,banner_object_key,visibility,member_count)").eq("profile_id",me.id).limit(100)
    ]);
    if (publicRows.error) throw publicRows.error; if (joinedRows.error) throw joinedRows.error;
    return { servers: publicRows.data ?? [], joined: (joinedRows.data ?? []).map((r:any)=>r.castdoo_servers).filter(Boolean) };
  }
  if (action === "create_server") {
    const name = clean(input.name,80), description = clean(input.description,500);
    if (name.length < 2) err("INVALID_SERVER_NAME");
    const slugBase = slugify(name) || "community";
    const slug = `${slugBase}-${crypto.randomUUID().slice(0,6)}`;
    const id = crypto.randomUUID();
    const { data: server, error } = await admin.from("castdoo_servers").insert({
      id, slug, name, description, owner_profile_id: me.id, visibility: ["public","private","unlisted"].includes(String(input.visibility)) ? input.visibility : "public",
      discoverable: input.discoverable !== false, r2_manifest_key: `servers/${id}/manifest.json`, member_count: 1
    }).select("*").single();
    if (error) throw error;
    const roles = [
      { server_id:id,name:"Owner",color:"#E4B84B",position:100,permissions:ownerPerms,is_system:true },
      { server_id:id,name:"Admin",color:"#D77CE7",position:80,permissions:adminPerms,is_system:true },
      { server_id:id,name:"Moderator",color:"#4D9CEB",position:60,permissions:modPerms,is_system:true },
      { server_id:id,name:"Member",color:"#A7B0C0",position:10,permissions:memberPerms,is_system:true }
    ];
    const { data: roleRows, error: roleError } = await admin.from("castdoo_server_roles").insert(roles).select("id,name");
    if (roleError) { await admin.from("castdoo_servers").delete().eq("id",id); throw roleError; }
    const ownerRole = roleRows.find((r:any)=>r.name==="Owner");
    const { data: category, error: catError } = await admin.from("castdoo_server_categories").insert({server_id:id,name:"TEXT CHANNELS",position:0}).select("id").single();
    if (catError) throw catError;
    const { data: channel, error: channelError } = await admin.from("castdoo_server_channels").insert({server_id:id,category_id:category.id,name:"general",topic:"Start the conversation",position:0}).select("id").single();
    if (channelError) throw channelError;
    const { error: defaultError } = await admin.from("castdoo_servers").update({default_channel_id:channel.id}).eq("id",id);
    if (defaultError) throw defaultError;
    const { error: memberError } = await admin.from("castdoo_server_members").insert({server_id:id,profile_id:me.id,role_id:ownerRole.id});
    if (memberError) throw memberError;
    return { server, roles:roleRows, category, channel };
  }
  if (action === "get_server") {
    const { data: server, error } = await admin.from("castdoo_servers").select("id,slug,name,description,owner_profile_id,icon_object_key,banner_object_key,visibility,discoverable,default_channel_id,member_count,created_at").eq("id",serverId).is("deleted_at",null).maybeSingle();
    if (error) throw error; if (!server) err("SERVER_NOT_FOUND");
    const [cats,channels,roles,member] = await Promise.all([
      admin.from("castdoo_server_categories").select("id,name,position").eq("server_id",serverId).order("position"),
      admin.from("castdoo_server_channels").select("id,category_id,name,topic,position,read_only,slow_mode_seconds").eq("server_id",serverId).order("position"),
      admin.from("castdoo_server_roles").select("id,name,color,position,permissions").eq("server_id",serverId).order("position",{ascending:false}),
      admin.from("castdoo_server_members").select("profile_id").eq("server_id",serverId).eq("profile_id",me.id).maybeSingle()
    ]);
    for(const x of [cats,channels,roles,member]) if(x.error) throw x.error;
    if (!member.data && server.visibility !== "public") err("SERVER_PRIVATE");
    return { server, categories:cats.data??[], channels:channels.data??[], roles:roles.data??[], is_member:!!member.data };
  }
  if (action === "update_server") {
    await requirePermission(serverId,me.id,"Manage server");
    const patch:Record<string,unknown>={updated_at:new Date().toISOString()};
    if (Object.hasOwn(input,"name")) { const v=clean(input.name,80); if(v.length<2) err("INVALID_SERVER_NAME"); patch.name=v; }
    if (Object.hasOwn(input,"description")) patch.description=clean(input.description,500);
    if (["public","private","unlisted"].includes(String(input.visibility))) patch.visibility=input.visibility;
    if (typeof input.discoverable==="boolean") patch.discoverable=input.discoverable;
    if (Object.hasOwn(input,"icon_object_key")) patch.icon_object_key=clean(input.icon_object_key,300)||null;
    if (Object.hasOwn(input,"banner_object_key")) patch.banner_object_key=clean(input.banner_object_key,300)||null;
    const {data,error}=await admin.from("castdoo_servers").update(patch).eq("id",serverId).select("*").single();
    if(error) throw error; return {server:data};
  }
  if (action === "delete_server") {
    await requirePermission(serverId,me.id,"Manage server");
    const {error}=await admin.from("castdoo_servers").update({deleted_at:new Date().toISOString(),discoverable:false}).eq("id",serverId);
    if(error) throw error; return {deleted:true};
  }
  if (action === "join_server") {
    const {data:s,error}=await admin.from("castdoo_servers").select("id,visibility,deleted_at").eq("id",serverId).maybeSingle();
    if(error) throw error; if(!s || s.deleted_at) err("SERVER_NOT_FOUND"); if(s.visibility==="private") err("INVITE_REQUIRED");
    const {data:ban}=await admin.from("castdoo_server_bans").select("profile_id").eq("server_id",serverId).eq("profile_id",me.id).or("expires_at.is.null,expires_at.gt."+new Date().toISOString()).maybeSingle();
    if(ban) err("BANNED_FROM_SERVER");
    const {data:member,error:insertError}=await admin.from("castdoo_server_members").upsert({server_id:serverId,profile_id:me.id},{onConflict:"server_id,profile_id",ignoreDuplicates:true}).select().maybeSingle();
    if(insertError) throw insertError;
    await admin.from("castdoo_servers").update({member_count:await countMembers(serverId)}).eq("id",serverId);
    return {joined:true,member};
  }
  if (action === "leave_server") {
    const {data:s,error}=await admin.from("castdoo_servers").select("owner_profile_id").eq("id",serverId).maybeSingle();
    if(error) throw error; if(s?.owner_profile_id===me.id) err("TRANSFER_OWNERSHIP_OR_DELETE_SERVER");
    const {error:delError}=await admin.from("castdoo_server_members").delete().eq("server_id",serverId).eq("profile_id",me.id);
    if(delError) throw delError;
    await admin.from("castdoo_servers").update({member_count:await countMembers(serverId)}).eq("id",serverId);
    return {left:true};
  }
  if (action === "list_members") {
    await membership(serverId,me.id);
    const {data,error}=await admin.from("castdoo_server_members").select("profile_id,nickname,joined_at,profiles(id,public_id,username,display_name,avatar_url),castdoo_server_roles(name,color)").eq("server_id",serverId).order("joined_at").limit(200);
    if(error) throw error; return {members:data??[]};
  }
  if (action === "create_category") {
    await requirePermission(serverId,me.id,"Manage channels");
    const name=clean(input.name,50); if(!name) err("INVALID_CATEGORY");
    const {data,error}=await admin.from("castdoo_server_categories").insert({server_id:serverId,name,position:Number(input.position)||0}).select().single();
    if(error) throw error; return {category:data};
  }
  if (action === "create_channel") {
    await requirePermission(serverId,me.id,"Manage channels");
    const name=slugify(clean(input.name,64)); if(!name) err("INVALID_CHANNEL_NAME");
    const {data,error}=await admin.from("castdoo_server_channels").insert({
      server_id:serverId,category_id:clean(input.category_id,64)||null,name,topic:clean(input.topic,160),
      position:Number(input.position)||0,read_only:input.read_only===true,slow_mode_seconds:Math.min(21600,Math.max(0,Number(input.slow_mode_seconds)||0))
    }).select().single();
    if(error) throw error; return {channel:data};
  }
  if (action === "delete_channel") {
    await requirePermission(serverId,me.id,"Manage channels");
    const channelId=clean(input.channel_id,64);
    const {data:channel,error}=await admin.from("castdoo_server_channels").select("id,name").eq("server_id",serverId).eq("id",channelId).maybeSingle();
    if(error) throw error; if(!channel) err("CHANNEL_NOT_FOUND"); if(channel.name==="general") err("DEFAULT_CHANNEL_REQUIRED");
    const {error:delError}=await admin.from("castdoo_server_channels").delete().eq("id",channelId);
    if(delError) throw delError; return {deleted:true};
  }
  if (action === "create_invite") {
    await requirePermission(serverId,me.id,"Create invites");
    const code=Array.from({length:10},()=> "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"[Math.floor(Math.random()*32)]).join("");
    const expires=Number(input.expires_in_hours)>0?new Date(Date.now()+Math.min(8760,Number(input.expires_in_hours))*3600000).toISOString():null;
    const {data,error}=await admin.from("castdoo_server_invites").insert({server_id:serverId,code,created_by:me.id,max_uses:Number(input.max_uses)>0?Number(input.max_uses):null,expires_at:expires}).select().single();
    if(error) throw error; return {invite:data};
  }
  if (action === "join_invite") {
    const code=clean(input.code,16);
    const {data:invite,error}=await admin.from("castdoo_server_invites").select("*").eq("code",code).is("revoked_at",null).maybeSingle();
    if(error) throw error; if(!invite || (invite.expires_at && Date.parse(invite.expires_at)<Date.now()) || (invite.max_uses && invite.uses>=invite.max_uses)) err("INVITE_INVALID");
    const {data:ban}=await admin.from("castdoo_server_bans").select("profile_id").eq("server_id",invite.server_id).eq("profile_id",me.id).or("expires_at.is.null,expires_at.gt."+new Date().toISOString()).maybeSingle();
    if(ban) err("BANNED_FROM_SERVER");
    const {error:joinError}=await admin.from("castdoo_server_members").upsert({server_id:invite.server_id,profile_id:me.id},{onConflict:"server_id,profile_id",ignoreDuplicates:true});
    if(joinError) throw joinError;
    await admin.from("castdoo_server_invites").update({uses:invite.uses+1}).eq("id",invite.id);
    await admin.from("castdoo_servers").update({member_count:await countMembers(invite.server_id)}).eq("id",invite.server_id);
    return {joined:true,server_id:invite.server_id};
  }
  if (action === "moderate_member") {
    const target=clean(input.profile_id,64); if(target===me.id) err("CANNOT_MODERATE_SELF");
    const op=clean(input.operation,16);
    await requirePermission(serverId,me.id,op==="ban"?"Ban members":"Kick members");
    if(op==="ban"){
      const {error}=await admin.from("castdoo_server_bans").upsert({server_id:serverId,profile_id:target,actor_profile_id:me.id,reason:clean(input.reason,300),expires_at:input.expires_in_hours?new Date(Date.now()+Math.min(8760,Number(input.expires_in_hours))*3600000).toISOString():null});
      if(error) throw error;
    }
    const {error:removeError}=await admin.from("castdoo_server_members").delete().eq("server_id",serverId).eq("profile_id",target);
    if(removeError) throw removeError;
    await admin.from("castdoo_servers").update({member_count:await countMembers(serverId)}).eq("id",serverId);
    return {moderated:true,operation:op};
  }
  if (action === "unban_member") {
    await requirePermission(serverId,me.id,"Ban members");
    const {error}=await admin.from("castdoo_server_bans").delete().eq("server_id",serverId).eq("profile_id",clean(input.profile_id,64));
    if(error) throw error; return {unbanned:true};
  }
  if (action === "list_messages") {
    await requirePermission(serverId,me.id,"View channels");
    const channelId=clean(input.channel_id,64);
    const {data:channel,error:ce}=await admin.from("castdoo_server_channels").select("id").eq("server_id",serverId).eq("id",channelId).maybeSingle();
    if(ce) throw ce; if(!channel) err("CHANNEL_NOT_FOUND");
    let q=admin.from("castdoo_channel_messages").select("id,server_id,channel_id,sender_profile_id,content,edited_at,deleted_at,created_at,profiles(display_name,username,avatar_url)").eq("server_id",serverId).eq("channel_id",channelId).order("created_at",{ascending:false}).limit(Math.min(100,Math.max(1,Number(input.limit)||50)));
    if(input.before) q=q.lt("created_at",String(input.before));
    const {data,error}=await q; if(error) throw error;
    return {messages:(data??[]).reverse()};
  }
  if (action === "send_message") {
    await requirePermission(serverId,me.id,"Send messages");
    const channelId=clean(input.channel_id,64), content=clean(input.content,4000);
    if(!content) err("EMPTY_MESSAGE");
    const {data:channel,error:ce}=await admin.from("castdoo_server_channels").select("id,read_only,slow_mode_seconds").eq("server_id",serverId).eq("id",channelId).maybeSingle();
    if(ce) throw ce; if(!channel) err("CHANNEL_NOT_FOUND"); if(channel.read_only) err("CHANNEL_READ_ONLY");
    if(channel.slow_mode_seconds>0){
      const cutoff=new Date(Date.now()-channel.slow_mode_seconds*1000).toISOString();
      const {data:recent}=await admin.from("castdoo_channel_messages").select("id").eq("channel_id",channelId).eq("sender_profile_id",me.id).gte("created_at",cutoff).limit(1);
      if(recent?.length) err("SLOW_MODE");
    }
    const {data,error}=await admin.from("castdoo_channel_messages").insert({server_id:serverId,channel_id:channelId,sender_profile_id:me.id,content}).select("id,server_id,channel_id,sender_profile_id,content,created_at").single();
    if(error) throw error; return {message:data};
  }
  if (action === "delete_message") {
    const messageId=clean(input.message_id,64);
    const {data:msg,error}=await admin.from("castdoo_channel_messages").select("id,sender_profile_id").eq("server_id",serverId).eq("channel_id",clean(input.channel_id,64)).eq("id",messageId).maybeSingle();
    if(error) throw error; if(!msg) err("MESSAGE_NOT_FOUND");
    if(msg.sender_profile_id!==me.id) await requirePermission(serverId,me.id,"Manage messages");
    const {error:delError}=await admin.from("castdoo_channel_messages").update({deleted_at:new Date().toISOString(),content:""}).eq("id",messageId);
    if(delError) throw delError; return {deleted:true};
  }
  err("UNKNOWN_ACTION");
}
async function countMembers(serverId:string){const {count,error}=await admin.from("castdoo_server_members").select("*",{count:"exact",head:true}).eq("server_id",serverId);if(error)throw error;return count??0;}

Deno.serve(async req => {
  if(req.method==="OPTIONS") return new Response("ok",{headers});
  if(req.method!=="POST") return json({ok:false,error:"METHOD_NOT_ALLOWED"},405);
  try {
    const c=await caller(req);
    const body=await req.json();
    const action=clean(body.action,40);
    const result=await run(action,body,c);
    return json({ok:true,...result});
  } catch(e) {
    const code=e instanceof Error?e.message:"INTERNAL_ERROR";
    const known=new Set(["AUTH_REQUIRED","INVALID_TOKEN","PROFILE_NOT_READY","PERMISSION_DENIED","NOT_A_MEMBER","SERVER_NOT_FOUND","SERVER_PRIVATE","INVALID_SERVER_NAME","INVALID_CATEGORY","INVALID_CHANNEL_NAME","CHANNEL_NOT_FOUND","DEFAULT_CHANNEL_REQUIRED","INVITE_REQUIRED","BANNED_FROM_SERVER","INVITE_INVALID","CANNOT_MODERATE_SELF","TRANSFER_OWNERSHIP_OR_DELETE_SERVER","EMPTY_MESSAGE","CHANNEL_READ_ONLY","SLOW_MODE","MESSAGE_NOT_FOUND","UNKNOWN_ACTION"]);
    const status=code==="AUTH_REQUIRED"?401:code==="INVALID_TOKEN"?401:known.has(code)?400:500;
    if(status===500) console.error("castdoo-servers error",e);
    return json({ok:false,error:known.has(code)?code:"SERVER_ERROR"},status);
  }
});
