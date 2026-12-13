import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";

const SUPABASE_URL=Deno.env.get("SUPABASE_URL")!, SERVICE=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin=createClient(SUPABASE_URL,SERVICE,{auth:{persistSession:false,autoRefreshToken:false}});
const FIREBASE_PROJECTS=new Set(["castdoo","play-hub-688e8"]);
const jwks=createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const headers={"Access-Control-Allow-Origin":"*","Access-Control-Allow-Headers":"authorization, apikey, content-type","Access-Control-Allow-Methods":"POST, OPTIONS","Content-Type":"application/json","Cache-Control":"no-store"};
const json=(v:unknown,s=200)=>new Response(JSON.stringify(v),{status:s,headers});
const clean=(v:unknown,n=80)=>typeof v==="string"?v.trim().slice(0,n):"";
async function identity(req:Request){
 const token=(req.headers.get("authorization")??"").replace(/^Bearer\s+/i,"").trim();if(!token)throw new Error("AUTH_REQUIRED");
 let claims:any;try{claims=decodeJwt(token)}catch{throw new Error("INVALID_TOKEN")}
 const firebaseProject=typeof claims.iss==="string"&&claims.iss.startsWith("https://securetoken.google.com/")?claims.iss.slice("https://securetoken.google.com/".length):"";
 if(FIREBASE_PROJECTS.has(firebaseProject)){
  const verified=await jwtVerify(token,jwks,{issuer:claims.iss,audience:firebaseProject,algorithms:["RS256"]});
  if(!verified.payload.sub)throw new Error("INVALID_TOKEN");
  return {provider:"firebase",subject:String(verified.payload.sub),email:clean(verified.payload.email,254),display_name:clean(verified.payload.name,80),avatar_url:clean(verified.payload.picture,500)};
 }
 const {data,error}=await admin.auth.getUser(token);if(error||!data.user)throw new Error("INVALID_TOKEN");
 return {provider:"supabase",subject:data.user.id,email:data.user.email??"",display_name:clean(data.user.user_metadata?.display_name??data.user.user_metadata?.full_name,80),avatar_url:clean(data.user.user_metadata?.avatar_url,500)};
}
async function resolveProfile(who:any){
 const column=who.provider==="firebase"?"firebase_uid":"auth_user_id";
 const {data,error}=await admin.from("profiles").select("id,public_id,display_name,username,avatar_url").eq(column,who.subject).maybeSingle();
 if(error)throw error;if(data)return data;
 if(who.provider!=="firebase")throw new Error("PROFILE_NOT_READY");
 const fallback=(who.email||"").split("@")[0].replace(/[^a-zA-Z0-9_.]/g,"").slice(0,24);
 const record={auth_provider:"firebase",firebase_uid:who.subject,public_id:crypto.randomUUID().replace(/-/g,"").slice(0,10).toUpperCase(),display_name:who.display_name||fallback||"CastDoo User",avatar_url:who.avatar_url||null};
 const created=await admin.from("profiles").insert(record).select("id,public_id,display_name,username,avatar_url").single();
 if(!created.error&&created.data)return created.data;
 const retry=await admin.from("profiles").select("id,public_id,display_name,username,avatar_url").eq(column,who.subject).maybeSingle();
 if(retry.error)throw retry.error;if(retry.data)return retry.data;throw created.error;
}
async function serverContext(serverId:string,profileId:string){
 if(!/^[0-9a-f-]{36}$/i.test(serverId))throw new Error("INVALID_SERVER_ID");
 const [serverResult,memberResult,banResult,countResult]=await Promise.all([
  admin.from("castdoo_servers").select("id,owner_profile_id,visibility,deleted_at").eq("id",serverId).is("deleted_at",null).maybeSingle(),
  admin.from("castdoo_server_members").select("profile_id,role_id,castdoo_server_roles(name,permissions)").eq("server_id",serverId).eq("profile_id",profileId).maybeSingle(),
  admin.from("castdoo_server_bans").select("profile_id").eq("server_id",serverId).eq("profile_id",profileId).or("expires_at.is.null,expires_at.gt."+new Date().toISOString()).maybeSingle(),
  admin.from("castdoo_server_members").select("profile_id",{count:"exact",head:true}).eq("server_id",serverId)
 ]);
 for(const r of [serverResult,memberResult,banResult,countResult])if(r.error)throw r.error;
 if(!serverResult.data)throw new Error("SERVER_NOT_FOUND");
 const role=(memberResult.data as any)?.castdoo_server_roles;
 return {server_id:serverId,is_owner:serverResult.data.owner_profile_id===profileId,is_member:!!memberResult.data,role_id:memberResult.data?.role_id??null,role_name:role?.name??"Member",permissions:Array.isArray(role?.permissions)?role.permissions:["View channels","Send messages"],is_banned:!!banResult.data,member_count:countResult.count??0};
}
async function legacyServerData(serverId:string,profileId:string,offset=0){
 const context=await serverContext(serverId,profileId);
 const {data:server,error:serverError}=await admin.from("castdoo_servers").select("owner_profile_id").eq("id",serverId).is("deleted_at",null).maybeSingle();
 if(serverError)throw serverError;
 if(!server||(!context.is_member&&server.owner_profile_id!==profileId))throw new Error("PERMISSION_DENIED");
 const [members,roles,bans]=await Promise.all([
  admin.from("castdoo_server_members").select("profile_id,role_id,nickname,joined_at").eq("server_id",serverId).order("joined_at").order("profile_id").range(offset,offset+999),
  admin.from("castdoo_server_roles").select("id,name,color,position,permissions,is_system").eq("server_id",serverId).order("position"),
  admin.from("castdoo_server_bans").select("profile_id,actor_profile_id,reason,expires_at").eq("server_id",serverId).order("profile_id").range(offset,offset+999)
 ]);
 for(const result of [members,roles,bans])if(result.error)throw result.error;
 const nextOffset=(members.data?.length===1000||bans.data?.length===1000)?offset+1000:null;
 return {server_id:serverId,members:members.data??[],roles:roles.data??[],bans:bans.data??[],next_offset:nextOffset};
}
Deno.serve(async req=>{
 if(req.method==="OPTIONS")return new Response(null,{status:204,headers});
 if(req.method!=="POST")return json({ok:false,error:"METHOD_NOT_ALLOWED"},405);
 try{
  const declared=Number(req.headers.get("content-length")||0);
  if(declared>8192)return json({ok:false,error:"REQUEST_TOO_LARGE"},413);
  const raw=await req.text();
  if(new TextEncoder().encode(raw).byteLength>8192)return json({ok:false,error:"REQUEST_TOO_LARGE"},413);
  let body:any={};try{body=raw?JSON.parse(raw):{}}catch{return json({ok:false,error:"INVALID_JSON"},400)}
  const who=await identity(req),profile=await resolveProfile(who);
  const serverId=clean(body.server_id,64);
  const membership=serverId?await serverContext(serverId,profile.id):null;
  if(body.action==="list_legacy_members"){
   if(!serverId)throw new Error("INVALID_SERVER_ID");
   const offset=Math.max(0,Math.floor(Number(body.offset)||0));
   const legacy=await legacyServerData(serverId,profile.id,offset);
   return json({ok:true,profile,provider:who.provider,membership,...legacy});
  }
  return json({ok:true,profile,provider:who.provider,membership});
 }catch(e){
  const code=e instanceof Error?e.message:"IDENTITY_LOOKUP_FAILED";
  const known=["AUTH_REQUIRED","INVALID_TOKEN","PROFILE_NOT_READY","INVALID_SERVER_ID","SERVER_NOT_FOUND","PERMISSION_DENIED"];
  return json({ok:false,error:known.includes(code)?code:"IDENTITY_LOOKUP_FAILED"},known.includes(code)?401:500);
 }
});
