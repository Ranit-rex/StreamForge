import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";
const SUPABASE_URL=Deno.env.get("SUPABASE_URL")!, SERVICE=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin=createClient(SUPABASE_URL,SERVICE,{auth:{persistSession:false,autoRefreshToken:false}});
const FIREBASE_PROJECTS=new Set(["castdoo","play-hub-688e8"]), jwks=createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const headers={"Access-Control-Allow-Origin":"*","Access-Control-Allow-Headers":"authorization, apikey, content-type, x-client-info, x-supabase-api-version, x-requested-with","Access-Control-Allow-Methods":"POST, OPTIONS","Access-Control-Max-Age":"86400","Content-Type":"application/json"};
const json=(v:unknown,s=200)=>new Response(JSON.stringify(v),{status:s,headers});
const clean=(v:unknown,n=80)=>typeof v==="string"?v.trim().slice(0,n):"";
const slug=(v:string)=>v.toLowerCase().normalize("NFKD").replace(/[^a-z0-9]+/g,"-").replace(/^-|-$/g,"").slice(0,48);
function fail(s:string):never{throw new Error(s)}
async function authenticate(req:Request){
 const token=(req.headers.get("authorization")??"").replace(/^Bearer\s+/i,"").trim();if(!token)fail("AUTH_REQUIRED");
 let claims:any;try{claims=decodeJwt(token)}catch{fail("INVALID_TOKEN")}
 const firebaseProject=typeof claims.iss==="string"&&claims.iss.startsWith("https://securetoken.google.com/")?claims.iss.slice("https://securetoken.google.com/".length):"";
 if(FIREBASE_PROJECTS.has(firebaseProject)){
  const v=await jwtVerify(token,jwks,{issuer:claims.iss,audience:firebaseProject,algorithms:["RS256"]});
  if(!v.payload.sub)fail("INVALID_TOKEN");
  return {provider:"firebase",subject:String(v.payload.sub),email:clean(v.payload.email,254),display_name:clean(v.payload.name,80),avatar_url:clean(v.payload.picture,500),token};
 }
 const {data,error}=await admin.auth.getUser(token);if(error||!data.user)fail("INVALID_TOKEN");
 return {provider:"supabase",subject:data.user.id,email:data.user.email??"",display_name:clean(data.user.user_metadata?.display_name??data.user.user_metadata?.full_name,80),avatar_url:clean(data.user.user_metadata?.avatar_url,500),token};
}
async function profile(c:any){
 const col=c.provider==="firebase"?"firebase_uid":"auth_user_id";
 const {data,error}=await admin.from("profiles").select("id,display_name,username,avatar_url,public_id").eq(col,c.subject).maybeSingle();
 if(error)throw error;if(data)return data;
 if(c.provider!=="firebase")fail("PROFILE_NOT_READY");
 const fallback=(c.email||"").split("@")[0].replace(/[^a-zA-Z0-9_.]/g,"").slice(0,24);
 const record={auth_provider:"firebase",firebase_uid:c.subject,public_id:crypto.randomUUID().replace(/-/g,"").slice(0,10).toUpperCase(),display_name:c.display_name||fallback||"Playovia User",avatar_url:c.avatar_url||null};
 const created=await admin.from("profiles").insert(record).select("id,display_name,username,avatar_url,public_id").single();
 if(!created.error&&created.data)return created.data;
 const retry=await admin.from("profiles").select("id,display_name,username,avatar_url,public_id").eq(col,c.subject).maybeSingle();
 if(retry.error)throw retry.error;if(retry.data)return retry.data;throw created.error;
}
async function permission(s:string,u:string,p:string,registry:(action:string,payload:any)=>Promise<any>){await registry("check_permission",{server_id:s,permission:p})}
async function count(s:string){const {count,error}=await admin.from("castdoo_server_members").select("*",{count:"exact",head:true}).eq("server_id",s);if(error)throw error;return count??0}
async function syncMemberSnapshot(serverId:string,token:string,excludeProfileId?:string){
 const endpoint="https://castdoo-server-registry.onrender.com";
 const response=await fetch(endpoint.replace(/\/$/,"")+"/internal/servers/"+serverId+"/members",{method:"POST",headers:{"content-type":"application/json","authorization":"Bearer "+token},body:JSON.stringify({exclude_profile_id:excludeProfileId??null})});
 const result=await response.json().catch(()=>({ok:false,error:"R2_MEMBER_SNAPSHOT_FAILED"}));
 if(!response.ok||!result.ok)throw new Error("R2_MEMBER_SNAPSHOT_FAILED:"+String(result.error??response.status));
 return {synced:true,member_count:result.member_count,key:result.key};
}
const R2_API="https://castdoo-server-registry.onrender.com";
async function dataApiRequest(path:string,token:string,method="GET",body?:unknown){
 const response=await fetch(R2_API+path,{method,headers:{"authorization":"Bearer "+token,"content-type":"application/json"},...(body===undefined?{}:{body:JSON.stringify(body)})});
 const data=await response.json().catch(()=>({ok:false,error:"R2_DATA_API_INVALID_RESPONSE"}));
 if(!response.ok||!data.ok)throw new Error(data.error??"R2_DATA_API_FAILED");
 return data;
}
async function broadcastServerMessage(serverId:string,channelId:string,registry:(action:string,payload:any)=>Promise<any>){
 let channel:any=null;
 try{
  const config=await registry("get_server",{server_id:serverId});
  if(config.server?.visibility!=="public")return;
  channel=admin.channel("server:"+serverId+":channel:"+channelId);
  await channel.send({type:"broadcast",event:"message",payload:{server_id:serverId,channel_id:channelId}});
 }catch(error){console.warn("castdoo-realtime-broadcast",error)}
 finally{if(channel){try{await admin.removeChannel(channel)}catch(error){console.warn("castdoo-realtime-cleanup",error)}}}
}
async function run(a:string,b:any,u:any){
 const me=await profile(u),sid=clean(b.server_id,64);
 const registry=async(action:string,payload:any)=>{const response=await fetch("https://br-dry-hill-bivm7x3v-castdooregistry.compute.c-5.ap-southeast-1.aws.neon.tech/",{method:"POST",headers:{"content-type":"application/json","authorization":"Bearer "+u.token},body:JSON.stringify({action,...payload})});const data=await response.json().catch(()=>({ok:false,error:"NEON_REGISTRY_FAILED"}));if(!response.ok||!data.ok)throw new Error(data.error??"NEON_REGISTRY_FAILED");return data};
 if(a==="list_servers"){
  {const [pub,joined]=await Promise.all([registry("list_servers",{}),admin.from("castdoo_server_members").select("server_id,castdoo_servers(id,slug,name,description,icon_object_key,banner_object_key,visibility,member_count)").eq("profile_id",me.id).limit(100)]);if(joined.error)throw joined.error;return {servers:pub.servers??[],joined:(joined.data??[]).map((x:any)=>x.castdoo_servers).filter(Boolean)};}
  const [pub,joined]=await Promise.all([admin.from("castdoo_servers").select("id,slug,name,description,icon_object_key,banner_object_key,visibility,member_count").is("deleted_at",null).eq("visibility","public").eq("discoverable",true).order("created_at",{ascending:false}).limit(100),admin.from("castdoo_server_members").select("server_id,castdoo_servers(id,slug,name,description,icon_object_key,banner_object_key,visibility,member_count)").eq("profile_id",me.id).limit(100)]);
  if(pub.error)throw pub.error;if(joined.error)throw joined.error;return {servers:pub.data??[],joined:(joined.data??[]).map((x:any)=>x.castdoo_servers).filter(Boolean)};
 }
 if(a==="create_server"){
  {
   const made=await registry("create_server",{name:b.name,description:b.description,visibility:b.visibility,discoverable:b.discoverable});
   const s=made.server,r=made.roles[0],cat=made.category,ch=made.channel;
   const anchor=await admin.from("castdoo_servers").upsert({id:s.id,slug:s.slug,name:s.name,description:s.description,owner_profile_id:me.id,visibility:s.visibility,discoverable:s.discoverable,default_channel_id:null,r2_manifest_key:s.r2_manifest_key,member_count:1},{onConflict:"id"}).select("*").single();if(anchor.error)throw anchor.error;
   const rr=await admin.from("castdoo_server_roles").upsert({id:r.id,server_id:s.id,name:r.name,color:r.color,position:r.position,permissions:r.permissions,is_system:true},{onConflict:"id"});if(rr.error)throw rr.error;
   const cc=await admin.from("castdoo_server_categories").upsert({id:cat.id,server_id:s.id,name:cat.name,position:cat.position},{onConflict:"id"});if(cc.error)throw cc.error;
   const hh=await admin.from("castdoo_server_channels").upsert({id:ch.id,server_id:s.id,category_id:cat!.id,name:ch.name,topic:ch.topic,position:ch.position,read_only:ch.read_only,slow_mode_seconds:ch.slow_mode_seconds},{onConflict:"id"});if(hh.error)throw hh.error;
   const defaultChannel=await admin.from("castdoo_servers").update({default_channel_id:ch.id}).eq("id",s.id).select("*").single();if(defaultChannel.error)throw defaultChannel.error;
   const mm=await admin.from("castdoo_server_members").upsert({server_id:s.id,profile_id:me.id,role_id:r.id},{onConflict:"server_id,profile_id"});if(mm.error)throw mm.error;
   await syncMemberSnapshot(s.id,u.token);return {server:defaultChannel.data,roles:[r],category:cat,channel:ch};
  }
  const name=clean(b.name,80),description=clean(b.description,500);if(name.length<2)fail("INVALID_SERVER_NAME");
  const id=crypto.randomUUID(),base=slug(name),s=base.length>=3?base:(base+"-hub").slice(0,48),serverSlug=`${s}-${crypto.randomUUID().slice(0,6)}`;
  const {data:server,error}=await admin.from("castdoo_servers").insert({id,slug:serverSlug,name,description,owner_profile_id:me.id,visibility:["public","private","unlisted"].includes(b.visibility)?b.visibility:"public",discoverable:b.discoverable!==false,r2_manifest_key:`servers/${id}/manifest.json`,member_count:1}).select("*").single();if(error)throw error;
  const roles=[["Owner","#E4B84B",100,["*"]]].map(([name,color,position,permissions]:any)=>({server_id:id,name,color,position,permissions,is_system:true}));
  const {data:rr,error:re}=await admin.from("castdoo_server_roles").insert(roles).select("id,name");if(re)throw re;if(!rr?.length)throw new Error("OWNER_ROLE_CREATE_FAILED");
  const {data:cat,error:ce}=await admin.from("castdoo_server_categories").insert({server_id:id,name:"TEXT CHANNELS",position:0}).select("id").single();if(ce)throw ce;if(!cat)throw new Error("CATEGORY_CREATE_FAILED");
  const {data:ch,error:che}=await admin.from("castdoo_server_channels").insert({server_id:id,category_id:cat!.id,name:"general",topic:"Start the conversation",position:0}).select("id").single();if(che)throw che;if(!ch)throw new Error("CHANNEL_CREATE_FAILED");
  const {error:de}=await admin.from("castdoo_servers").update({default_channel_id:ch!.id}).eq("id",id);if(de)throw de;
  const {error:meErr}=await admin.from("castdoo_server_members").insert({server_id:id,profile_id:me.id,role_id:rr!.find((x:any)=>x.name==="Owner")!.id});if(meErr)throw meErr;
  await syncMemberSnapshot(id,u.token);
  return {server,roles:rr,category:cat,channel:ch};
 }
 if(a==="get_server"){
  {const cfg=await registry("get_server",{server_id:sid});return {...cfg,current_profile_id:me.id};}
  const {data:s,error}=await admin.from("castdoo_servers").select("id,slug,name,description,owner_profile_id,icon_object_key,banner_object_key,visibility,discoverable,default_channel_id,member_count,created_at").eq("id",sid).is("deleted_at",null).maybeSingle();if(error)throw error;if(!s)throw new Error("SERVER_NOT_FOUND");const currentServer=s;
  const [c,ch,r,m]=await Promise.all([admin.from("castdoo_server_categories").select("id,name,position").eq("server_id",sid).order("position"),admin.from("castdoo_server_channels").select("id,category_id,name,topic,position,read_only,slow_mode_seconds").eq("server_id",sid).order("position"),admin.from("castdoo_server_roles").select("id,name,color,position,permissions").eq("server_id",sid).order("position",{ascending:false}),admin.from("castdoo_server_members").select("profile_id").eq("server_id",sid).eq("profile_id",me.id).maybeSingle()]);for(const x of [c,ch,r,m])if(x.error)throw x.error;if(!m.data&&currentServer!.visibility!=="public")fail("SERVER_PRIVATE");return {server:currentServer,categories:c.data??[],channels:ch.data??[],roles:r.data??[],is_member:!!m.data,current_profile_id:me.id};
 }
 if(a==="update_server"){await permission(sid,me.id,"Manage server",registry);const p:any={updated_at:new Date().toISOString()};if("name"in b){p.name=clean(b.name,80);if(p.name.length<2)fail("INVALID_SERVER_NAME")}if("description"in b)p.description=clean(b.description,500);if(["public","private","unlisted"].includes(b.visibility))p.visibility=b.visibility;if(typeof b.discoverable==="boolean")p.discoverable=b.discoverable;if("icon_object_key"in b)p.icon_object_key=clean(b.icon_object_key,300)||null;if("banner_object_key"in b)p.banner_object_key=clean(b.banner_object_key,300)||null;{const cfg=await registry("update_server",{server_id:sid,...p});const {error}=await admin.from("castdoo_servers").update(p).eq("id",sid);if(error)throw error;return {server:cfg.server}}const {data,error}=await admin.from("castdoo_servers").update(p).eq("id",sid).select("*").single();if(error)throw error;return {server:data}}
 if(a==="delete_server"){await permission(sid,me.id,"Manage server",registry);await registry("delete_server",{server_id:sid});const {error}=await admin.from("castdoo_servers").update({deleted_at:new Date().toISOString(),discoverable:false}).eq("id",sid);if(error)throw error;return {deleted:true}}
 if(a==="join_server"||a==="join_invite"){
  let target=sid,invite:any=null;if(a==="join_invite"){const {data,error}=await admin.from("castdoo_server_invites").select("*").eq("code",clean(b.code,16)).is("revoked_at",null).maybeSingle();if(error)throw error;invite=data;if(!invite||(invite.expires_at&&Date.parse(invite.expires_at)<Date.now())||(invite.max_uses&&invite.uses>=invite.max_uses))fail("INVITE_INVALID");target=invite.server_id;}
  const {data:s,error}=await admin.from("castdoo_servers").select("id,visibility,deleted_at").eq("id",target).maybeSingle();if(error)throw error;if(!s||s.deleted_at)fail("SERVER_NOT_FOUND");if(a==="join_server"&&s.visibility==="private")fail("INVITE_REQUIRED");
  const {data:ban}=await admin.from("castdoo_server_bans").select("profile_id").eq("server_id",target).eq("profile_id",me.id).or("expires_at.is.null,expires_at.gt."+new Date().toISOString()).maybeSingle();if(ban)fail("BANNED_FROM_SERVER");
  if(invite){await registry("join_invite",{code:clean(b.code,16)});}else{await registry("join_server",{server_id:target});}
  const {error:je}=await admin.from("castdoo_server_members").upsert({server_id:target,profile_id:me.id,role_id:null},{onConflict:"server_id,profile_id",ignoreDuplicates:true});if(je)throw je;
  if(invite){await admin.from("castdoo_server_invites").update({uses:invite.uses+1}).eq("id",invite.id);}
  const memberCount=await count(target);await admin.from("castdoo_servers").update({member_count:memberCount}).eq("id",target);await registry("refresh_member_count",{server_id:target});await syncMemberSnapshot(target,u.token);return {joined:true,server_id:target};
 }
 if(a==="leave_server"){const {data:s,error}=await admin.from("castdoo_servers").select("owner_profile_id").eq("id",sid).maybeSingle();if(error)throw error;if(s?.owner_profile_id===me.id)fail("TRANSFER_OWNERSHIP_OR_DELETE_SERVER");await syncMemberSnapshot(sid,u.token,me.id);await registry("leave_server",{server_id:sid});const {error:e}=await admin.from("castdoo_server_members").delete().eq("server_id",sid).eq("profile_id",me.id);if(e)throw e;const memberCount=await count(sid);await admin.from("castdoo_servers").update({member_count:memberCount}).eq("id",sid);return {left:true}}
 if(a==="list_members"){await permission(sid,me.id,"View channels",registry);const limit=Math.min(100,Math.max(1,Number(b.limit)||50));const result=await registry("list_members",{server_id:sid,limit,cursor:typeof b.cursor==="string"?b.cursor:null});const rows=result.members??[],ids=rows.map((x:any)=>x.profile_id).filter(Boolean);const profiles=ids.length?await admin.from("profiles").select("id,public_id,username,display_name,avatar_url").in("id",ids):{data:[],error:null};if(profiles.error)throw profiles.error;const byId=new Map((profiles.data??[]).map((p:any)=>[p.id,p]));return {members:rows.map((m:any)=>({profile_id:m.profile_id,nickname:m.nickname,joined_at:m.joined_at,profiles:byId.get(m.profile_id)??null,castdoo_server_roles:{name:m.role_name??"Member",color:m.role_color??"#A7B0C0"}})),total:Number(result.total||0),next_cursor:result.next_cursor??null}}
 if(a==="create_category"){await permission(sid,me.id,"Manage channels",registry);const name=clean(b.name,50);if(!name)fail("INVALID_CATEGORY");{const cfg=await registry("create_category",{server_id:sid,name,position:Number(b.position)||0});const {error}=await admin.from("castdoo_server_categories").insert({id:cfg.category.id,server_id:sid,name:cfg.category.name,position:cfg.category.position});if(error)throw error;return {category:cfg.category}}const {data,error}=await admin.from("castdoo_server_categories").insert({server_id:sid,name,position:Number(b.position)||0}).select().single();if(error)throw error;return {category:data}}
 if(a==="create_channel"){await permission(sid,me.id,"Manage channels",registry);const name=slug(clean(b.name,64));if(!name)fail("INVALID_CHANNEL_NAME");const payload={server_id:sid,category_id:clean(b.category_id,64)||null,name,topic:clean(b.topic,160),position:Number(b.position)||0,read_only:b.read_only===true,slow_mode_seconds:Math.min(21600,Math.max(0,Number(b.slow_mode_seconds)||0))};{const cfg=await registry("create_channel",payload),ch=cfg.channel;const mirror=await admin.from("castdoo_server_channels").upsert({id:ch.id,server_id:sid,category_id:ch.category_id,name:ch.name,topic:ch.topic,position:ch.position,read_only:ch.read_only,slow_mode_seconds:ch.slow_mode_seconds},{onConflict:"id"});if(mirror.error)console.warn("castdoo-channel-mirror-sync",{channel_id:ch.id,error:mirror.error.message});return {channel:ch,mirror_synced:!mirror.error}}const {data,error}=await admin.from("castdoo_server_channels").insert(payload).select().single();if(error)throw error;return {channel:data}}
 if(a==="delete_channel"){await permission(sid,me.id,"Manage channels",registry);const cid=clean(b.channel_id,64);const cfg=await registry("get_channel",{server_id:sid,channel_id:cid}),ch=cfg.channel;if(!ch)fail("CHANNEL_NOT_FOUND");if(ch.name==="general")fail("DEFAULT_CHANNEL_REQUIRED");await registry("delete_channel",{server_id:sid,channel_id:cid});const mirror=await admin.from("castdoo_server_channels").delete().eq("server_id",sid).eq("id",cid);if(mirror.error)console.warn("castdoo-channel-mirror-delete",{channel_id:cid,error:mirror.error.message});return {deleted:true}}
 if(a==="create_invite"){await permission(sid,me.id,"Create invites",registry);{const cfg=await registry("create_invite",{server_id:sid,expires_in_hours:b.expires_in_hours,max_uses:b.max_uses}),i=cfg.invite;const {error}=await admin.from("castdoo_server_invites").insert({id:i.id,server_id:sid,code:i.code,created_by:me.id,max_uses:i.max_uses,expires_at:i.expires_at,uses:i.uses});if(error)throw error;return {invite:i}}const alphabet="ABCDEFGHJKLMNPQRSTUVWXYZ23456789",code=Array.from({length:10},()=>alphabet[Math.floor(Math.random()*alphabet.length)]).join("");const exp=Number(b.expires_in_hours)>0?new Date(Date.now()+Math.min(8760,Number(b.expires_in_hours))*3600000).toISOString():null;const {data,error}=await admin.from("castdoo_server_invites").insert({server_id:sid,code,created_by:me.id,max_uses:Number(b.max_uses)>0?Number(b.max_uses):null,expires_at:exp}).select().single();if(error)throw error;return {invite:data}}
 if(a==="moderate_member"){const target=clean(b.profile_id,64),op=clean(b.operation,16);if(target===me.id)fail("CANNOT_MODERATE_SELF");if(!["kick","ban"].includes(op))fail("INVALID_MEMBER");await permission(sid,me.id,op==="ban"?"Ban members":"Kick members",registry);await registry("moderate_member",{server_id:sid,profile_id:target,operation:op,reason:clean(b.reason,300),expires_in_hours:Number(b.expires_in_hours)||0});if(op==="ban"){const exp=Number(b.expires_in_hours)>0?new Date(Date.now()+Math.min(8760,Number(b.expires_in_hours))*3600000).toISOString():null;const {error}=await admin.from("castdoo_server_bans").upsert({server_id:sid,profile_id:target,actor_profile_id:me.id,reason:clean(b.reason,300),expires_at:exp});if(error)throw error;}const {error}=await admin.from("castdoo_server_members").delete().eq("server_id",sid).eq("profile_id",target);if(error)throw error;const memberCount=await count(sid);await admin.from("castdoo_servers").update({member_count:memberCount}).eq("id",sid);await syncMemberSnapshot(sid,u.token);return {moderated:true,operation:op}}
 if(a==="unban_member"){await permission(sid,me.id,"Ban members",registry);const {error}=await admin.from("castdoo_server_bans").delete().eq("server_id",sid).eq("profile_id",clean(b.profile_id,64));if(error)throw error;await registry("unban_member",{server_id:sid,profile_id:clean(b.profile_id,64)});return {unbanned:true}}
 if(a==="export_legacy_messages"){await permission(sid,me.id,"View channels",registry);const cid=clean(b.channel_id,64);await registry("get_channel",{server_id:sid,channel_id:cid});let q=admin.from("castdoo_channel_messages").select("id,server_id,channel_id,sender_profile_id,content,edited_at,deleted_at,created_at,profiles(display_name,username,avatar_url)").eq("server_id",sid).eq("channel_id",cid).order("created_at",{ascending:false}).limit(Math.min(1000,Math.max(1,Number(b.limit)||1000)));if(b.before&&b.before_id)q=q.or("created_at.lt."+String(b.before)+",and(created_at.eq."+String(b.before)+",id.lt."+String(b.before_id)+")");else if(b.before)q=q.lt("created_at",String(b.before));q=q.order("id",{ascending:false});const {data,error}=await q;if(error)throw error;return {messages:(data??[]).reverse()}}
 if(a==="list_messages"){const cid=clean(b.channel_id,64);return await dataApiRequest("/internal/servers/"+encodeURIComponent(sid)+"/channels/"+encodeURIComponent(cid)+"/messages?limit="+Math.min(100,Math.max(1,Number(b.limit)||80)),u.token,"GET")}
 if(a==="send_message"){const cid=clean(b.channel_id,64),content=clean(b.content,4000);if(!content)fail("EMPTY_MESSAGE");const result=await dataApiRequest("/internal/servers/"+encodeURIComponent(sid)+"/channels/"+encodeURIComponent(cid)+"/messages",u.token,"POST",{content});void broadcastServerMessage(sid,cid,registry).catch(error=>console.warn("castdoo-message-broadcast",error));return {message:result.message}}
 if(a==="delete_message"){const cid=clean(b.channel_id,64),mid=clean(b.message_id,64);return await dataApiRequest("/internal/servers/"+encodeURIComponent(sid)+"/channels/"+encodeURIComponent(cid)+"/messages/"+encodeURIComponent(mid),u.token,"DELETE")}
 if(a==="update_member_role"){await permission(sid,me.id,"Manage roles",registry);const target=clean(b.profile_id,64),roleId=clean(b.role_id,64);await registry("update_member_role",{server_id:sid,profile_id:target,role_id:roleId});const {error}=await admin.from("castdoo_server_members").update({role_id:roleId}).eq("server_id",sid).eq("profile_id",target);if(error)throw error;await syncMemberSnapshot(sid,u.token);return {updated:true}}
 if(a==="create_role"){await permission(sid,me.id,"Manage roles",registry);const name=clean(b.name,32);if(!name)fail("INVALID_ROLE");const allowed=["View channels","Send messages","Manage messages","Manage channels","Manage members","Kick members","Ban members","Create invites","Manage invites","Manage roles","Manage server"];const permissions=Array.isArray(b.permissions)?b.permissions.filter((p:any)=>allowed.includes(p)):["View channels","Send messages"];const color=/^#[0-9a-fA-F]{6}$/.test(clean(b.color,7))?b.color:"#A7B0C0",position=Math.min(90,Math.max(1,Number(b.position)||20));{const cfg=await registry("create_role",{server_id:sid,name,color,position,permissions}),role=cfg.role;const {error}=await admin.from("castdoo_server_roles").insert({id:role.id,server_id:sid,name:role.name,color:role.color,position:role.position,permissions:role.permissions,is_system:false});if(error)throw error;return {role}}const {data,error}=await admin.from("castdoo_server_roles").insert({server_id:sid,name,color,position,permissions,is_system:false}).select().single();if(error)throw error;return {role:data}}
 if(a==="delete_role"){await permission(sid,me.id,"Manage roles",registry);const rid=clean(b.role_id,64);const {data:r,error:re}=await admin.from("castdoo_server_roles").select("id,name,is_system").eq("server_id",sid).eq("id",rid).maybeSingle();if(re)throw re;if(!r)fail("ROLE_NOT_FOUND");if(r.is_system||r.name==="Owner")fail("SYSTEM_ROLE_LOCKED");await registry("delete_role",{server_id:sid,role_id:rid});const {error}=await admin.from("castdoo_server_roles").delete().eq("id",rid);if(error)throw error;return {deleted:true}}
 fail("UNKNOWN_ACTION")
}
Deno.serve(async req=>{
 if(req.method==="OPTIONS")return new Response(null,{status:204,headers});
 if(req.method!=="POST")return json({ok:false,error:"METHOD_NOT_ALLOWED"},405);
 const declared=Number(req.headers.get("content-length")||0);
 if(declared>16384)return json({ok:false,error:"REQUEST_TOO_LARGE"},413);
 try{
  const raw=await req.text();
  if(new TextEncoder().encode(raw).byteLength>16384)return json({ok:false,error:"REQUEST_TOO_LARGE"},413);
  let b:any;try{b=JSON.parse(raw)}catch{return json({ok:false,error:"INVALID_JSON"},400)}
  const c=await authenticate(req),a=clean(b.action,40);
  return json({ok:true,...await run(a,b,c)});
 }catch(e){
  const code=e instanceof Error?e.message:"SERVER_ERROR";
  const known=["AUTH_REQUIRED","INVALID_TOKEN","PROFILE_NOT_READY","PERMISSION_DENIED","NOT_A_MEMBER","SERVER_NOT_FOUND","SERVER_PRIVATE","INVALID_SERVER_NAME","INVALID_CATEGORY","INVALID_CHANNEL_NAME","CHANNEL_NOT_FOUND","DEFAULT_CHANNEL_REQUIRED","INVITE_REQUIRED","BANNED_FROM_SERVER","INVITE_INVALID","CANNOT_MODERATE_SELF","TRANSFER_OWNERSHIP_OR_DELETE_SERVER","EMPTY_MESSAGE","CHANNEL_READ_ONLY","SLOW_MODE","MESSAGE_TOO_LARGE","MESSAGE_NOT_FOUND","ROLE_NOT_FOUND","MEMBER_NOT_FOUND","OWNER_ROLE_LOCKED","SYSTEM_ROLE_LOCKED","INVALID_ROLE","INVALID_PERMISSION","REQUEST_TOO_LARGE","INVALID_JSON","LEGACY_SYNC_UNAVAILABLE","LEGACY_SYNC_FAILED","UNKNOWN_ACTION"];
  const status=["AUTH_REQUIRED","INVALID_TOKEN"].includes(code)?401:code==="SLOW_MODE"?429:code==="MESSAGE_TOO_LARGE"?413:known.includes(code)?400:500;
  if(status===500)console.error("castdoo-servers",e);
  return json({ok:false,error:known.includes(code)?code:"SERVER_ERROR"},status);
 }
});
