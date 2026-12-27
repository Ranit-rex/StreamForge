import { MongoClient } from "mongodb";
import { neon } from "@neondatabase/serverless";
const H={"content-type":"application/json; charset=utf-8","cache-control":"no-store","access-control-allow-origin":"*","access-control-allow-headers":"content-type,authorization,x-admin-key","access-control-allow-methods":"GET,POST,PUT,PATCH,DELETE,OPTIONS"};
const DAY=86400000; let keys={items:[],until:0};
const out=(data,status=200)=>new Response(JSON.stringify(data),{status,headers:H});
const decode=s=>Uint8Array.from(atob(s.replace(/-/g,"+").replace(/_/g,"/").padEnd(Math.ceil(s.length/4)*4,"=")),c=>c.charCodeAt(0));
async function firebaseClaims(req,env){
 try{
  const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]; if(!token)return null;
  const [a,b,c]=token.split("."); if(!c)return null;
  const h=JSON.parse(new TextDecoder().decode(decode(a))), p=JSON.parse(new TextDecoder().decode(decode(b))), now=Date.now()/1000;
  const project=String(env.FIREBASE_PROJECT_ID||"castdoo");
  if(h.alg!=="RS256"||p.aud!==project||p.iss!=="https://securetoken.google.com/"+project||typeof p.sub!=="string"||!p.sub||p.sub.length>128||!Number.isFinite(p.iat)||!Number.isFinite(p.auth_time)||!Number.isFinite(p.exp)||p.iat>now+60||p.auth_time>now+60||p.exp<=now||p.auth_time>p.exp)return null;
  if(keys.until<Date.now()){const r=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");if(!r.ok)return null;keys={items:(await r.json()).keys||[],until:Date.now()+3600000};}
  const jwk=keys.items.find(x=>x.kid===h.kid);if(!jwk)return null;
  const k=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
  if(!await crypto.subtle.verify("RSASSA-PKCS1-v1_5",k,decode(c),new TextEncoder().encode(a+"."+b)))return null;
  return p;
 }catch{return null;}
}
async function sha256Hex(value){
 const digest=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(String(value)));
 return Array.from(new Uint8Array(digest),b=>b.toString(16).padStart(2,"0")).join("");
}
function secureEqual(a,b){
 const x=new TextEncoder().encode(String(a)),y=new TextEncoder().encode(String(b));
 if(x.length!==y.length)return false;
 let diff=0;for(let i=0;i<x.length;i++)diff|=x[i]^y[i];
 return diff===0;
}
function newAdminToken(){
 const bytes=new Uint8Array(32);crypto.getRandomValues(bytes);
 return Array.from(bytes,b=>b.toString(16).padStart(2,"0")).join("");
}
const ROLE_PERMISSIONS=["dashboard.read","analytics.read","users.read","users.manage","reports.read","reports.manage","push.read","push.send","announcements.read","announcements.manage","settings.read","settings.manage","audit.read","support.read","support.manage","support.calls","community.read","infrastructure.read","infrastructure.manage","operations.read","operations.manage","ai.manage","roles.read","roles.manage"];
const DEFAULT_ROLES=[
 {name:"viewer",permissions:["dashboard.read","analytics.read","users.read","reports.read","push.read","announcements.read","settings.read","audit.read"]},
 {name:"support",permissions:["dashboard.read","reports.read","reports.manage","support.read","support.manage","support.calls"]},
 {name:"moderator",permissions:["dashboard.read","users.read","users.manage","reports.read","reports.manage","support.read"]},
 {name:"operations",permissions:["dashboard.read","infrastructure.read","infrastructure.manage","operations.read","operations.manage","community.read"]},
 {name:"developer",permissions:["dashboard.read","analytics.read","ai.manage","settings.read","settings.manage","infrastructure.read"]}
];
function requiredPermission(req){
 const p=new URL(req.url).pathname,m=req.method;
 if(p.startsWith("/api/admin/discovery"))return "settings.manage";
 if(p.startsWith("/api/admin/membership-permissions"))return m==="GET"?"roles.read":"roles.manage";
 if(p.startsWith("/api/admin/max-memberships"))return m==="GET"?"users.read":"users.manage";
 if(p.startsWith("/api/admin/users"))return m==="GET"?"users.read":"users.manage";
 if(p.startsWith("/api/admin/subscriptions"))return m==="GET"?"users.read":"users.manage";
 if(p.startsWith("/api/admin/reports"))return m==="GET"?"reports.read":"reports.manage";
 if(p.startsWith("/api/admin/support"))return m==="GET"?"support.read":(p.includes("/calls")?"support.calls":"support.manage");
 if(p.startsWith("/api/admin/community"))return "community.read";
 if(p.startsWith("/api/admin/infrastructure"))return m==="GET"?"infrastructure.read":"infrastructure.manage";
 if(p.startsWith("/api/admin/operations"))return m==="GET"?"operations.read":"operations.manage";
 if(p.startsWith("/api/admin/roles"))return m==="GET"?"roles.read":"roles.manage";
 if(p.startsWith("/api/analytics"))return "analytics.read";
 if(p==="/api/push/status"||p==="/api/admin/devices"||p==="/api/admin/campaigns")return "push.read";
 if(p==="/api/push/send")return "push.send";
 if(p.includes("announcements"))return m==="GET"?"announcements.read":"announcements.manage";
 if(p==="/api/config"||p.startsWith("/api/releases/"))return m==="GET"?"settings.read":"settings.manage";
 if(p.startsWith("/api/ai/"))return "ai.manage";
 if(p==="/api/admin/audit")return "audit.read";
 return "dashboard.read";
}
async function admin(req,env,mongoDb){
 const claims=await firebaseClaims(req,env);
 const path=new URL(req.url).pathname;
 const ownerEmails=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean);
 const permissionForPath=()=>{
  if(path.startsWith("/api/admin/users"))return req.method==="GET"?"usersRead":"usersWrite";
  if(path.startsWith("/api/admin/subscriptions"))return req.method==="GET"?"membershipRead":"plusWrite";
  if(path==="/api/admin/ai-credits/grant")return "plusWrite";
  if(path.startsWith("/api/admin/max-memberships"))return req.method==="GET"?"membershipRead":"maxWrite";
  return "";
 };
 if(claims?.admin===true){
  if(ownerEmails.includes(String(claims.email||"").toLowerCase()))return true;
  if(path.startsWith("/api/admin/membership-permissions"))return false;
  const required=permissionForPath();
  if(required){
   try{
    const access=await firestoreGetAdminPermission(env,String(claims.sub||""));
    return access[required]===true;
   }catch(e){
    console.warn("admin_claim_permission_check_failed",e.status||0,String(e.message||"").slice(0,160));
    return false;
   }
  }
  return true;
 }
 const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1];
 if(!token||token.length<40||token.length>256||!mongoDb)return false;
 const hash=await sha256Hex(token),now=Date.now();
 const row=await mongoDb.collection("admin_devices").findOne({tokenHash:hash,revokedAt:null,authMethod:"firebase_email"});
 if(!row)return false;
 await mongoDb.collection("admin_devices").updateOne({_id:row._id},{$set:{lastSeenAt:new Date(now)}});
 if(row.role==="owner"||ownerEmails.includes(String(row.email||"").toLowerCase()))return true;
 if(path.startsWith("/api/admin/membership-permissions"))return false;
 const firestorePermission=permissionForPath();
 if(firestorePermission){
  const uid=String(row.firebaseUid||"").trim();
  if(!uid)return false;
  try{
   const access=await firestoreGetAdminPermission(env,uid);
   return access[firestorePermission]===true;
  }catch(e){
   console.warn("admin_firestore_permission_check_failed",e.status||0,String(e.message||"").slice(0,160));
   return false;
  }
 }
 const role=await mongoDb.collection("admin_roles").findOne({name:row.role}),roleDef=role||DEFAULT_ROLES.find(x=>x.name===row.role),perms=new Set(Array.isArray(roleDef?.permissions)?roleDef.permissions:[]);
 return perms.has("*")||perms.has(requiredPermission(req));
}
async function unpairAdminDevice(req,env,mongoDb){
 const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1];
 if(!token)return out({error:"Admin device session required"},401);
 const hash=await sha256Hex(token),now=Date.now();
 let changed=0;
 if(mongoDb){const result=await mongoDb.collection("admin_devices").updateOne({tokenHash:hash,revokedAt:null},{$set:{revokedAt:new Date(now),lastSeenAt:new Date(now)}});changed=result.modifiedCount;}
 if(!changed){const legacy=await env.DB.prepare("UPDATE admin_devices SET revoked_at=? WHERE token_hash=? AND revoked_at IS NULL").bind(now,hash).run();changed=Number(legacy.meta?.changes||0);}
 if(!changed)return out({error:"Admin device session is not active"},401);
 return out({unpaired:true});
}
async function appIdentity(req,env){const claims=await firebaseClaims(req,env);return claims?.sub?{id:claims.sub,provider:"firebase",email:String(claims.email||"").trim().toLowerCase()}:null;}
let firebaseAdminToken={value:"",expiresAt:0};
function base64UrlBytes(bytes){let s="";for(const b of bytes)s+=String.fromCharCode(b);return btoa(s).replaceAll("=","").replaceAll("+","-").replaceAll("/","_");}
function base64UrlText(value){return base64UrlBytes(new TextEncoder().encode(value));}
function pemBytes(pem){const raw=String(pem||"").replace("-----BEGIN PRIVATE KEY-----","").replace("-----END PRIVATE KEY-----","").split("\n").join("").split("\r").join("").replaceAll(" ","");return Uint8Array.from(atob(raw),c=>c.charCodeAt(0));}
async function firebaseAdminAccessToken(env){
 if(firebaseAdminToken.value&&firebaseAdminToken.expiresAt>Date.now()+60000)return firebaseAdminToken.value;
 let sa;try{sa=JSON.parse(String(env.FIREBASE_SERVICE_ACCOUNT_CASTDOO||""));}catch{throw Object.assign(new Error("Firebase Admin service-account secret is missing or invalid."),{status:503});}
 if(!sa?.client_email||!sa?.private_key)throw Object.assign(new Error("Firebase Admin service account must belong to the CastDoo project."),{status:503});
 if(sa.project_id&&String(sa.project_id)!==String(env.FIREBASE_PROJECT_ID||"castdoo"))throw Object.assign(new Error("Firebase service-account project mismatch: "+sa.project_id),{status:503});
 console.info("firebase_admin_identity_check",{clientEmail:sa.client_email,serviceAccountProject:sa.project_id||null,targetProject:String(env.FIREBASE_PROJECT_ID||"castdoo")});
 const now=Math.floor(Date.now()/1000),header=base64UrlText(JSON.stringify({alg:"RS256",typ:"JWT"})),claim=base64UrlText(JSON.stringify({iss:sa.client_email,scope:"https://www.googleapis.com/auth/identitytoolkit https://www.googleapis.com/auth/firebase https://www.googleapis.com/auth/cloud-platform",aud:"https://oauth2.googleapis.com/token",iat:now,exp:now+3600})),unsigned=header+"."+claim;
 const key=await crypto.subtle.importKey("pkcs8",pemBytes(sa.private_key),{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]);
 const signature=await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,new TextEncoder().encode(unsigned)),assertion=unsigned+"."+base64UrlBytes(new Uint8Array(signature));
 const response=await fetch("https://oauth2.googleapis.com/token",{method:"POST",headers:{"content-type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion})});
 const payload=await response.json().catch(()=>({}));if(!response.ok||!payload.access_token)throw Object.assign(new Error("Could not obtain Firebase Admin API access token."),{status:503});
 firebaseAdminToken={value:payload.access_token,expiresAt:Date.now()+Number(payload.expires_in||3600)*1000};return firebaseAdminToken.value;
}
async function firebaseAdminRequest(env,method,endpoint,payload){
 const token=await firebaseAdminAccessToken(env),url="https://identitytoolkit.googleapis.com/v1/projects/"+encodeURIComponent(String(env.FIREBASE_PROJECT_ID||"castdoo"))+"/"+endpoint;
 const response=await fetch(url,{method,headers:{authorization:"Bearer "+token,"content-type":"application/json",accept:"application/json"},...(payload?{body:JSON.stringify(payload)}:{})});
 const data=await response.json().catch(()=>({}));if(!response.ok){console.error("firebase_auth_admin_api_error",{httpStatus:response.status,errorStatus:data.error?.status||null,errorMessage:data.error?.message||null,errorDetails:data.error?.details||[]});throw Object.assign(new Error(data.error?.message||"Firebase Auth Admin API returned HTTP "+response.status),{status:response.status});}return data;
}
function fsDecodeValue(v){
 if(!v||typeof v!=="object")return null;
 if("stringValue"in v)return v.stringValue;
 if("booleanValue"in v)return v.booleanValue;
 if("integerValue"in v)return Number(v.integerValue);
 if("doubleValue"in v)return Number(v.doubleValue);
 if("timestampValue"in v)return v.timestampValue;
 if("nullValue"in v)return null;
 if("mapValue"in v)return fsDecodeFields(v.mapValue.fields||{});
 if("arrayValue"in v)return (v.arrayValue.values||[]).map(fsDecodeValue);
 return null;
}
function fsDecodeFields(fields){const result={};for(const [key,value] of Object.entries(fields||{}))result[key]=fsDecodeValue(value);return result;}
function fsDecodeMaxValue(v){
 if(!v||typeof v!=="object")return null;
 if("timestampValue"in v)return {__timestamp:v.timestampValue};
 if("mapValue"in v)return fsDecodeMaxFields(v.mapValue.fields||{});
 if("arrayValue"in v)return (v.arrayValue.values||[]).map(fsDecodeMaxValue);
 return fsDecodeValue(v);
}
function fsDecodeMaxFields(fields){
 const result={};for(const [key,value] of Object.entries(fields||{}))result[key]=fsDecodeMaxValue(value);return result;
}
async function firestoreListMaxCollection(env){
 const rows=[];let pageToken="";
 do{
  const query=new URLSearchParams({pageSize:"1000"});if(pageToken)query.set("pageToken",pageToken);
  const page=await firestoreRequest(env,"GET","creator_entitlements?"+query.toString());
  for(const doc of page.documents||[]){
   const id=String(doc.name||"").split("/").pop();
   rows.push({id,fields:fsDecodeMaxFields(doc.fields||{})});
  }
  pageToken=page.nextPageToken||"";
 }while(pageToken&&rows.length<10000);
 return rows;
}
function fsEncodeValue(v){
 if(v===null||v===undefined)return {nullValue:null};
 if(v&&typeof v==="object"&&!Array.isArray(v)&&typeof v.__timestamp==="string")return {timestampValue:v.__timestamp};
 if(v instanceof Date)return {timestampValue:v.toISOString()};
 if(typeof v==="string")return {stringValue:v};
 if(typeof v==="boolean")return {booleanValue:v};
 if(typeof v==="number")return Number.isInteger(v)?{integerValue:String(v)}:{doubleValue:v};
 if(Array.isArray(v))return {arrayValue:{values:v.map(fsEncodeValue)}};
 if(typeof v==="object"){const fields={};for(const [k,x] of Object.entries(v))fields[k]=fsEncodeValue(x);return {mapValue:{fields}};}
 return {stringValue:String(v)};
}
function fsDate(v){const n=Date.parse(String(v||""));return Number.isFinite(n)&&n>0?new Date(n):null;}
async function firestoreRequest(env,method,path,payload){
 const access=await firebaseAdminAccessToken(env),project=encodeURIComponent(String(env.FIREBASE_PROJECT_ID||"castdoo"));
 const url="https://firestore.googleapis.com/v1/projects/"+project+"/databases/(default)/documents/"+path;
 const response=await fetch(url,{method,headers:{authorization:"Bearer "+access,"content-type":"application/json",accept:"application/json"},...(payload?{body:JSON.stringify(payload)}:{})});
 const data=await response.json().catch(()=>({}));
 if(!response.ok){console.error("firebase_firestore_api_error",{httpStatus:response.status,errorStatus:data.error?.status||null,errorMessage:data.error?.message||null,errorDetails:data.error?.details||[]});throw Object.assign(new Error(data.error?.message||"Firestore returned HTTP "+response.status),{status:response.status});}
 return data;
}
async function firestoreGetSubscription(env,uid){
 try{const doc=await firestoreRequest(env,"GET","userSubscriptions/"+encodeURIComponent(uid));return fsDecodeFields(doc.fields||{});}
 catch(e){if(e.status===404)return null;throw e;}
}
async function firestoreListCollection(env,collection){
 const rows=[];let pageToken="";
 do{
  const query=new URLSearchParams({pageSize:"1000"});if(pageToken)query.set("pageToken",pageToken);
  const page=await firestoreRequest(env,"GET",collection+"?"+query.toString());
  for(const doc of page.documents||[]){const id=String(doc.name||"").split("/").pop();rows.push({...fsDecodeFields(doc.fields||{}),id,_documentId:id});}
  pageToken=page.nextPageToken||"";
 }while(pageToken&&rows.length<10000);
 return rows;
}
async function firestoreGetAdminPermission(env,uid){
 try{
  const doc=await firestoreRequest(env,"GET","adminPermissions/"+encodeURIComponent(uid));
  return fsDecodeFields(doc.fields||{});
 }catch(e){
  if(e.status===404)return {};
  throw e;
 }
}
async function firestoreSetAdminPermission(env,uid,permissions){
 const allowed=["usersRead","usersWrite","membershipRead","plusWrite","maxWrite"];
 const fields={};
 for(const key of allowed)fields[key]=fsEncodeValue(permissions[key]===true);
 let exists=false;
 try{await firestoreRequest(env,"GET","adminPermissions/"+encodeURIComponent(uid));exists=true;}
 catch(e){if(e.status!==404)throw e;}
 const query=new URLSearchParams();
 for(const key of allowed)query.append("updateMask.fieldPaths",key);
 if(exists)return firestoreRequest(env,"PATCH","adminPermissions/"+encodeURIComponent(uid)+"?"+query.toString(),{fields});
 return firestoreRequest(env,"POST","adminPermissions?documentId="+encodeURIComponent(uid),{fields});
}
async function firestoreSetDocument(env,collection,uid,values){
 const fields={};for(const [key,value] of Object.entries(values||{}))fields[key]=fsEncodeValue(value);
 const query=new URLSearchParams();for(const key of Object.keys(fields))query.append("updateMask.fieldPaths",key);
 let exists=false;
 try{await firestoreRequest(env,"GET",collection+"/"+encodeURIComponent(uid));exists=true;}
 catch(e){if(e.status!==404)throw e;}
 if(exists)return firestoreRequest(env,"PATCH",collection+"/"+encodeURIComponent(uid)+"?"+query.toString(),{fields});
 return firestoreRequest(env,"POST",collection+"?documentId="+encodeURIComponent(uid),{fields});
}
async function firestorePatchSubscription(env,uid,fields){
 const encoded={};for(const [key,value] of Object.entries(fields))encoded[key]=fsEncodeValue(value);
 const query=new URLSearchParams();for(const key of Object.keys(fields))query.append("updateMask.fieldPaths",key);
 return firestoreRequest(env,"PATCH","userSubscriptions/"+encodeURIComponent(uid)+"?"+query.toString(),{fields:encoded});
}
async function firebaseProfileMap(env,ids){
 const unique=[...new Set(ids.map(x=>String(x||"").trim()).filter(x=>x&&x.length<=128))].slice(0,1000);if(!unique.length)return new Map();
 try{const data=await firebaseAdminRequest(env,"POST","accounts:lookup",{localId:unique});return new Map((data.users||[]).map(user=>[String(user.localId),{id:String(user.localId),displayName:String(user.displayName||user.email||"CastDoo user"),username:"",avatarUrl:String(user.photoUrl||""),email:String(user.email||"")} ]));}catch{return new Map();}
}
async function servers(db){const r=await db.prepare("SELECT * FROM infra_servers ORDER BY provider,id").all();return r.results||[];}
async function probe(s){
 const at=Date.now();if(!s.enabled)return {id:s.id,health:"disabled",at};
 let u;try{u=new URL(s.endpoint)}catch{return {id:s.id,health:"unknown",error:"Invalid endpoint",at};}
 if(u.protocol!=="https:"||u.username||u.password)return {id:s.id,health:"unknown",error:"HTTPS endpoint required",at};
 const path=s.health_path||"/health";if(!path.startsWith("/")||path.startsWith("//"))return {id:s.id,health:"unknown",error:"Invalid health path",at};
 const start=Date.now();
 try{
  const r=await fetch(new URL(path,u.origin),{headers:{accept:"application/json"},signal:AbortSignal.timeout(5000),redirect:"manual"});
  const p=await r.json().catch(()=>({})),bad=s.id==="firebase-party-s4"&&p.partyS4Configured===false;
  const health=r.status===404?"unknown":(r.ok&&p.ok!==false&&!bad?"healthy":"unhealthy");
  return {id:s.id,health,http:r.status,latency:Date.now()-start,error:bad?"Party S4 credentials are not configured":(r.status===404?"Health endpoint path not found (404)":(!r.ok?"HTTP "+r.status:(p.ok===false?"Health check not OK":null))),at,payload:{ok:p.ok??null,service:p.service??null}};
 }catch(e){return {id:s.id,health:"unhealthy",http:null,latency:Date.now()-start,error:(e.name==="TimeoutError"?"Health probe timed out":String(e.message||"Probe failed")).slice(0,160),at,payload:{}};}
}
async function collect(db){
 const rows=await Promise.all((await servers(db)).map(probe)), batch=[];
 for(const x of rows){
  batch.push(db.prepare("INSERT INTO infra_status_current(server_id,health,http_status,latency_ms,error,checked_at,payload_json) VALUES(?,?,?,?,?,?,?) ON CONFLICT(server_id) DO UPDATE SET health=excluded.health,http_status=excluded.http_status,latency_ms=excluded.latency_ms,error=excluded.error,checked_at=excluded.checked_at,payload_json=excluded.payload_json").bind(x.id,x.health,x.http??null,x.latency??null,x.error??null,x.at,JSON.stringify(x.payload||{})));
  if(x.health!=="disabled"){
   batch.push(db.prepare("INSERT INTO infra_status_history(server_id,health,http_status,latency_ms,error,checked_at,expires_at) VALUES(?,?,?,?,?,?,?)").bind(x.id,x.health,x.http??null,x.latency??null,x.error??null,x.at,x.at+7*DAY));
   const day=new Date(x.at).toISOString().slice(0,10);
   batch.push(db.prepare("INSERT INTO infra_status_daily(server_id,day,checks,healthy_checks,unhealthy_checks,avg_latency_ms,max_latency_ms,updated_at,expires_at) VALUES(?,?,1,?,?,?,?,?,?) ON CONFLICT(server_id,day) DO UPDATE SET checks=infra_status_daily.checks+1,healthy_checks=infra_status_daily.healthy_checks+excluded.healthy_checks,unhealthy_checks=infra_status_daily.unhealthy_checks+excluded.unhealthy_checks,avg_latency_ms=CASE WHEN excluded.avg_latency_ms IS NULL THEN infra_status_daily.avg_latency_ms WHEN infra_status_daily.avg_latency_ms IS NULL THEN excluded.avg_latency_ms ELSE (infra_status_daily.avg_latency_ms*infra_status_daily.checks+excluded.avg_latency_ms)/(infra_status_daily.checks+1) END,max_latency_ms=MAX(COALESCE(infra_status_daily.max_latency_ms,0),COALESCE(excluded.max_latency_ms,0)),updated_at=excluded.updated_at,expires_at=excluded.expires_at").bind(x.id,day,x.health==="healthy"?1:0,x.health==="unhealthy"?1:0,x.latency??null,x.latency??null,x.at,x.at+30*DAY));
  }
 }
 if(batch.length)await db.batch(batch);return rows;
}
async function cleanup(db){const n=Date.now();return db.batch([db.prepare("DELETE FROM infra_status_history WHERE expires_at<=?").bind(n),db.prepare("DELETE FROM infra_status_daily WHERE expires_at<=?").bind(n)]);}
async function route(req,env){
 const u=new URL(req.url);if(req.method==="OPTIONS")return new Response(null,{status:204,headers:H});
 const publicApi=(req.method==="GET"&&["/api/home-posters","/api/releases/stable","/api/releases/beta","/api/releases/admin","/api/releases/builds/stable","/api/releases/builds/beta"].includes(u.pathname))||(req.method==="POST"&&["/api/admin/email-login","/api/infra/telemetry"].includes(u.pathname));
 if(u.pathname.startsWith("/api/")&&!publicApi&&!req.headers.get("authorization"))return out({error:"Admin access required"},401);
 let mongoClient=null,mongoDb=null;
 const needsMongo=(u.pathname==="/health/mongodb"||u.pathname==="/api/admin/unpair"||(u.pathname.startsWith("/api/")&&!u.pathname.startsWith("/api/infra/telemetry")));
 try{
 if(needsMongo&&env.MONGODB_URI){mongoClient=new MongoClient(env.MONGODB_URI,{serverSelectionTimeoutMS:8000,maxPoolSize:5,minPoolSize:0});await mongoClient.connect();mongoDb=mongoClient.db(env.MONGODB_DATABASE||"streamforge");}
 if(u.pathname==="/health/mongodb"){
  if(!mongoDb)return out({ok:false,mongodb:false,error:"MongoDB connection is not configured"},503);
  await mongoDb.command({ping:1});
  return out({ok:true,mongodb:true,service:"castdoo-admin-api",database:"streamforge"});
 }
 if(req.method==="POST"&&u.pathname==="/api/admin/unpair")return await unpairAdminDevice(req,env,mongoDb);
 if(u.pathname==="/health"){
  const last=await env.DB.prepare("SELECT MAX(checked_at) AS checked_at FROM infra_status_current").first();
  if(!last?.checked_at||Date.now()-Number(last.checked_at)>60000)await collect(env.DB);
  const [x,s]=await Promise.all([env.DB.prepare("SELECT COUNT(*) n FROM infra_servers").first(),env.DB.prepare("SELECT COUNT(*) n FROM infra_status_current").first()]);
  return out({ok:true,service:"castdoo-admin-api",runtime:"cloudflare-workers",containers:false,d1Configured:true,configuredServers:x.n,liveStatuses:s.n,region:"APAC"});
 }
 const buildRelease=/^\/api\/releases\/builds\/(stable|beta)$/.exec(u.pathname);
 if(req.method==="GET"&&buildRelease){
  const track=buildRelease[1],dbBuild=mongoDb?await mongoDb.collection("app_release_builds").findOne({_id:track}).catch(()=>null):null;
  try{
   const headers={"Accept":"application/vnd.github+json","User-Agent":"CastDoo-Admin"};
   const response=await fetch("https://api.github.com/repos/Ranit-rex/StreamForge/actions/workflows/castdoo-main.yml/runs?status=success&per_page=30",{headers});
   if(!response.ok)throw new Error("GitHub build lookup HTTP "+response.status);
   const runs=(await response.json()).workflow_runs||[];
   for(const run of runs){
    const artifactsResponse=await fetch("https://api.github.com/repos/Ranit-rex/StreamForge/actions/runs/"+run.id+"/artifacts?per_page=100",{headers});
    if(!artifactsResponse.ok)continue;
    const artifacts=(await artifactsResponse.json()).artifacts||[];
    const found=artifacts.map(x=>({asset:x,match:String(x.name||"").match(/^CastDoo-(stable|beta)-APK-v(.+)-(\\d+)$/i)})).filter(x=>x.match&&x.match[1].toLowerCase()===track&&!x.asset.expired).sort((x,y)=>Number(y.match[3])-Number(x.match[3]))[0];
    if(!found)continue;
    const result={track,versionName:found.match[2],versionCode:Number(found.match[3]),minimumVersionCode:1,updateType:"mini",forceUpdate:false,updateUrl:"",releaseNotes:"",artifactName:found.asset.name,runUrl:run.html_url,artifactId:found.asset.id,source:"github-actions",publishedAt:run.updated_at};
    if(mongoDb)await mongoDb.collection("app_release_builds").updateOne({_id:track},{$set:{...result,updatedAt:new Date()}},{upsert:true}).catch(e=>console.warn("release_build_cache_failed",String(e.message||e)));
    return out(result);
   }
   if(dbBuild)return out({...dbBuild,_id:undefined,source:"mongodb-cache"});
   return out({error:"No successful "+track+" APK artifact found in recent GitHub Actions runs"},404);
  }catch(e){
   if(dbBuild)return out({...dbBuild,_id:undefined,source:"mongodb-cache"});
   return out({error:"Latest build lookup failed: "+String(e.message||e).slice(0,120)},502);
  }
 }
 const publicRelease=u.pathname.match(/^\/api\/releases\/(stable|beta|admin)$/);
 if(req.method==="GET"&&publicRelease){if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);const release=await mongoDb.collection("app_releases").findOne({_id:publicRelease[1]});return out(release||{track:publicRelease[1],versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,updateUrl:"",releaseNotes:""});}
 if(req.method==="POST"&&u.pathname==="/api/infra/telemetry"){
  const identity=await appIdentity(req,env);if(!identity)return out({error:"Sign in required"},401);
  let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
  const integer=(v,max=1000000000)=>Number.isSafeInteger(Number(v))&&Number(v)>=0&&Number(v)<=max?Number(v):null;
  const activeRooms=integer(input.activeRooms,1000000),roomPollCount=integer(input.roomPollCount,100000000),pollWindowSeconds=integer(input.pollWindowSeconds,3600),requestCount=integer(input.requestCount,100000000),errorCount=integer(input.errorCount,100000000),streamBytes=integer(input.streamBytes,Number.MAX_SAFE_INTEGER);
  if([activeRooms,roomPollCount,pollWindowSeconds,requestCount,errorCount,streamBytes].some(v=>v===null)||pollWindowSeconds<1||errorCount>requestCount)return out({error:"Invalid telemetry batch"},400);
  const latencyP50=input.latencyP50Ms==null?null:integer(input.latencyP50Ms,600000),latencyP95=input.latencyP95Ms==null?null:integer(input.latencyP95Ms,600000);
  if((input.latencyP50Ms!=null&&latencyP50===null)||(input.latencyP95Ms!=null&&latencyP95===null))return out({error:"Invalid latency values"},400);
  try{await env.DB.prepare("INSERT INTO infra_telemetry_batches(source,actor_id,app_version,provider,server_id,active_rooms,room_poll_count,poll_window_seconds,request_count,error_count,latency_p50_ms,latency_p95_ms,stream_bytes,metadata_json,created_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)").bind("android",identity.id,String(input.appVersion||"").slice(0,40)||null,String(input.provider||"").slice(0,40)||null,String(input.serverId||"").slice(0,120)||null,activeRooms,roomPollCount,pollWindowSeconds,requestCount,errorCount,latencyP50,latencyP95,streamBytes,JSON.stringify(input.metadata&&typeof input.metadata==="object"&&!Array.isArray(input.metadata)?input.metadata:{}),Date.now()).run();return out({accepted:true},202);}catch(e){return out({error:"Infrastructure telemetry storage failed"},500);}
 }
 if(u.pathname.startsWith("/api/admin/discovery")){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);
  const settings=mongoDb.collection("discovery_settings"),allow=mongoDb.collection("discovery_allowed_emails");
  try{
   if(req.method==="GET"&&u.pathname==="/api/admin/discovery"){const row=await settings.findOne({_id:"global"}),emails=await allow.find({}).sort({addedAt:-1}).limit(500).toArray();return out({access_mode:row?.accessMode||"private",emails:emails.map(({_id,...x})=>x)});}
   if(req.method==="PUT"&&u.pathname==="/api/admin/discovery/settings"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const mode=String(input.access_mode||"");if(!["private","public"].includes(mode))return out({error:"Access mode must be private or public."},400);await settings.updateOne({_id:"global"},{$set:{accessMode:mode,updatedAt:new Date()}},{upsert:true});await mongoDb.collection("admin_audit_logs").insertOne({action:"discovery.access_mode.updated",targetId:"discovery",details:{access_mode:mode},createdAt:new Date()});return out({access_mode:mode});}
   if(req.method==="POST"&&u.pathname==="/api/admin/discovery/allowlist"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const email=String(input.email||"").trim().toLowerCase();if(!/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(email))return out({error:"Enter a valid email address."},400);await allow.updateOne({email},{$setOnInsert:{email,addedAt:new Date(),addedBy:"admin"}},{upsert:true});await mongoDb.collection("admin_audit_logs").insertOne({action:"discovery.email.added",targetId:email,createdAt:new Date()});return out({email});}
   if(req.method==="DELETE"&&u.pathname.startsWith("/api/admin/discovery/allowlist/")){const email=decodeURIComponent(u.pathname.slice("/api/admin/discovery/allowlist/".length)).trim().toLowerCase();if(!email||email.length>254)return out({error:"Invalid email address."},400);const result=await allow.deleteOne({email});await mongoDb.collection("admin_audit_logs").insertOne({action:"discovery.email.removed",targetId:email,createdAt:new Date()});return out({removed:!!result.deletedCount,email});}
  }catch(e){return out({error:"Could not process Discovery access request"},500);}
  return out({error:"Route not found"},404);
 }
 if(u.pathname==="/api/admin/operations/rooms"&&req.method==="GET"){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  const eligible=(await servers(env.DB)).filter(s=>s.enabled&&["party-signaling","chat-api","party-rooms"].includes(String(s.role||"")));
  if(!env.CASTDOO_ADMIN_CONTROL_TOKEN){const unavailable=eligible.map(s=>({serverId:s.id,serverName:s.name,provider:s.provider,available:false,error:"Admin API control token is not configured.",rooms:[]}));return out({rooms:[],servers:unavailable,availableServers:0,unavailableServers:unavailable.length,canManage:false});}
  const results=await Promise.all(eligible.map(async s=>{try{const r=await fetch(String(s.endpoint||"").replace(/\/+$/,"")+"/api/voice/admin/rooms",{headers:{authorization:"Bearer "+env.CASTDOO_ADMIN_CONTROL_TOKEN,accept:"application/json"},signal:AbortSignal.timeout(8000)}),data=await r.json().catch(()=>({}));if(!r.ok)return {serverId:s.id,serverName:s.name,provider:s.provider,available:false,status:r.status,error:r.status===404?"Room control endpoint is not deployed on this server.":r.status===401?"Admin control token is missing or mismatched.":"Server returned HTTP "+r.status,rooms:[]};return {serverId:s.id,serverName:s.name,provider:s.provider,available:true,rooms:Array.isArray(data.rooms)?data.rooms:[]};}catch(e){return {serverId:s.id,serverName:s.name,provider:s.provider,available:false,error:String(e.message||"Server unavailable").slice(0,120),rooms:[]};}}));
  const rooms=results.flatMap(s=>s.rooms.map(room=>({...room,serverId:s.serverId,serverName:s.serverName,provider:s.provider})));return out({rooms,servers:results,availableServers:results.filter(s=>s.available).length,unavailableServers:results.filter(s=>!s.available).length,canManage:true});
 }
 const opMatch=u.pathname.match(/^\/api\/admin\/operations\/rooms\/([a-zA-Z0-9_-]+)\/([0-9]{5,6})\/(stop|delete)$/);
 if(req.method==="POST"&&opMatch){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!env.CASTDOO_ADMIN_CONTROL_TOKEN)return out({error:"Admin API control token is not configured."},503);
  const [,serverId,roomId,action]=opMatch,server=await env.DB.prepare("SELECT id,name,provider,endpoint FROM infra_servers WHERE id=?").bind(serverId).first();if(!server)return out({error:"Party server not found."},404);
  try{const r=await fetch(String(server.endpoint||"").replace(/\/+$/,"")+"/api/voice/admin/rooms/"+encodeURIComponent(roomId)+"/"+action,{method:"POST",headers:{authorization:"Bearer "+env.CASTDOO_ADMIN_CONTROL_TOKEN,accept:"application/json"},signal:AbortSignal.timeout(10000)}),data=await r.json().catch(()=>({}));if(!r.ok)return out({error:data.error||"Room control action failed."},r.status);if(mongoDb)await mongoDb.collection("admin_audit_logs").insertOne({action:"party_room."+action,serverId,roomId,provider:server.provider,createdAt:new Date()});return out({ok:true,serverId,roomId,action,...data});}catch(e){return out({error:"Room control action failed."},502);}
 }
  const adminSubscriptionsPath=u.pathname==="/api/admin/subscriptions"||u.pathname.startsWith("/api/admin/subscriptions/");
 if(adminSubscriptionsPath){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);
  try{
   if(req.method==="GET"&&u.pathname==="/api/admin/subscriptions"){
    const [docs,purchases,maxDocs]=await Promise.all([
     firestoreListCollection(env,"userSubscriptions"),
     firestoreListCollection(env,"playSubscriptionPurchases"),
     firestoreListCollection(env,"creator_entitlements").catch(e=>{if(e.status===404)return [];throw e;})
    ]);
    const now=Date.now(),uids=[...new Set([...docs.map(x=>x.id),...maxDocs.map(x=>x.id)])],profiles=await firebaseProfileMap(env,uids);
    const purchaseCounts=new Map();for(const p of purchases){const uid=String(p.uid||"");if(uid)purchaseCounts.set(uid,(purchaseCounts.get(uid)||0)+1);}
    const subscriptions=docs.map(doc=>{
     const profile=profiles.get(doc.id)||{},expiry=Date.parse(String(doc.expiryTime||""))||0,start=Date.parse(String(doc.source==="admin"?(doc.grantedAt||doc.purchaseDate):(doc.purchaseDate||doc.verifiedAt||""))||"")||0;
     const active=doc.active===true&&expiry>Date.now(),usedMs=start>0?Math.max(0,now-start):0,remainingMs=expiry>0?Math.max(0,expiry-now):0;
     return {uid:doc.id,email:profile.email||"",displayName:profile.displayName||"CastDoo user",tier:String(doc.tier||"free"),active,source:String(doc.source||doc.provider||"google_play"),productId:String(doc.productId||""),basePlanId:String(doc.basePlanId||""),subscriptionState:String(doc.subscriptionState||""),purchaseDate:doc.purchaseDate||null,grantedAt:doc.grantedAt||null,grantDurationDays:Number(doc.grantDurationDays||0),expiryTime:doc.expiryTime||null,usedMs,remainingMs,autoRenewEnabled:doc.autoRenewEnabled===true,adminGrantActive:doc.adminGrantActive===true,purchaseCount:purchaseCounts.get(doc.id)||0,latestSuccessfulOrderId:String(doc.latestSuccessfulOrderId||""),provider:String(doc.provider||""),statusSource:String(doc.statusSource||""),verifiedAt:doc.verifiedAt||null,revenueCatEventId:String(doc.revenueCatEventId||""),revenueCatEventAt:doc.revenueCatEventAt||null,grantNote:String(doc.grantNote||"")};
    }).sort((a,b)=>Number(b.active)-Number(a.active)||String(a.email).localeCompare(String(b.email)));
    const maxMemberships=maxDocs.map(doc=>{
     const profile=profiles.get(doc.id)||{};
     const {id,_documentId,...entitlement}=doc;
     return {uid:doc.id,email:profile.email||"",displayName:profile.displayName||"CastDoo user",entitlement};
    });
    const active=subscriptions.filter(x=>x.active).length,expired=subscriptions.filter(x=>!x.active&&x.expiryTime).length;
    return out({subscriptions,maxMemberships,counts:{total:subscriptions.length,active,expired,purchases:purchases.length,uniqueBuyers:purchaseCounts.size,max:maxMemberships.length},generatedAt:new Date(now).toISOString()});
   }
   const parts=u.pathname.slice("/api/admin/subscriptions/".length).split("/"),uid=decodeURIComponent(parts[0]||""),action=parts[1]||"";
   if(!uid||uid.length<6||uid.length>128||parts.length>2||!["","revoke"].includes(action))return out({error:"Invalid subscription route"},404);
   if(action==="revoke"&&req.method!=="POST")return out({error:"Method not allowed"},405);
   if(action===""&&req.method!=="POST")return out({error:"Method not allowed"},405);
   const account=await firebaseAdminRequest(env,"POST","accounts:lookup",{localId:[uid]});
   if(!account.users?.length)return out({error:"Firebase account not found"},404);
   const existing=await firestoreGetSubscription(env,uid)||{},now=new Date();
   if(action==="revoke"){
    if(existing.adminGrantActive!==true)return out({error:"This user has no active Admin grant to revoke."},409);
    const previous=existing.adminGrantPrevious&&typeof existing.adminGrantPrevious==="object"?existing.adminGrantPrevious:{};
    const restoredExpiry=fsDate(previous.expiryTime),restoredPurchase=fsDate(previous.purchaseDate),restoredActive=previous.active===true&&restoredExpiry&&restoredExpiry.getTime()>Date.now();
    const fields={tier:restoredActive?String(previous.tier||"plus"):"free",active:!!restoredActive,productId:previous.productId||"castdoo_plus",basePlanId:previous.basePlanId||"",subscriptionState:previous.subscriptionState||"ADMIN_GRANT_REVOKED",purchaseDate:restoredPurchase,expiryTime:restoredExpiry,autoRenewEnabled:previous.autoRenewEnabled===true,latestSuccessfulOrderId:previous.latestSuccessfulOrderId||"",purchaseTokenHash:previous.purchaseTokenHash||"",source:previous.source||"admin_revoked",adminGrantActive:false,adminGrantRevokedAt:now,adminGrantRevokedBy:"admin",adminGrantPrevious:null};
    await firestorePatchSubscription(env,uid,fields);
    await mongoDb.collection("admin_audit_logs").insertOne({action:"subscription.admin_grant_revoked",targetUid:uid,createdAt:now});
    return out({revoked:true,uid,active:!!restoredActive,expiryTime:restoredExpiry?.toISOString()||null});
   }
   let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
   const packId=String(input.packId||"castdoo_plus"),basePlanId=String(input.basePlanId||"custom"),mode=String(input.mode||"extend"),durationDays=Number(input.durationDays),lifetime=input.lifetime===true;
   if(packId!=="castdoo_plus")return out({error:"Unknown subscription pack. Only CastDoo Plus is currently configured."},400);
   if(!["monthly","quarterly","half-yearly","yearly","custom","lifetime"].includes(basePlanId))return out({error:"Select a valid Plus plan."},400);
   if(!["extend","replace"].includes(mode))return out({error:"Grant mode must be extend or replace."},400);
   if(!lifetime&&(!Number.isFinite(durationDays)||!Number.isInteger(durationDays)||durationDays<1||durationDays>36500))return out({error:"Duration must be between 1 and 36500 days."},400);
   const oldExpiry=Date.parse(String(existing.expiryTime||""))||0,anchor=mode==="extend"?Math.max(Date.now(),oldExpiry):Date.now(),expiry=lifetime?new Date("9999-12-31T23:59:59.999Z"):new Date(anchor+durationDays*DAY);
   const previous=existing.adminGrantActive===true&&existing.adminGrantPrevious?existing.adminGrantPrevious:{
    tier:existing.tier||"free",active:existing.active===true,productId:existing.productId||"",basePlanId:existing.basePlanId||"",subscriptionState:existing.subscriptionState||"",purchaseDate:existing.purchaseDate||null,expiryTime:existing.expiryTime||null,autoRenewEnabled:existing.autoRenewEnabled===true,latestSuccessfulOrderId:existing.latestSuccessfulOrderId||"",purchaseTokenHash:existing.purchaseTokenHash||"",source:existing.source||"google_play"
   };
   const fields={tier:"plus",active:true,productId:packId,basePlanId:basePlanId==="custom"?"admin_custom":basePlanId==="lifetime"?"admin_lifetime":basePlanId,subscriptionState:"ADMIN_GRANTED",purchaseDate:fsDate(existing.purchaseDate)||now,expiryTime:expiry,autoRenewEnabled:false,source:"admin",adminGrantActive:true,adminGrantPrevious:previous,grantedAt:now,grantedBy:"admin",grantDurationDays:lifetime?0:durationDays,grantMode:mode,grantNote:String(input.note||"").trim().slice(0,300),updatedAt:now};
   await firestoreSetDocument(env,"userSubscriptions",uid,fields);
   await mongoDb.collection("admin_audit_logs").insertOne({action:existing.adminGrantActive===true?"subscription.admin_grant_extended":"subscription.admin_granted",targetUid:uid,packId,basePlanId,mode,durationDays:lifetime?0:durationDays,expiryTime:expiry,createdAt:now});
   return out({granted:true,uid,packId,basePlanId,expiryTime:expiry.toISOString(),lifetime,mode});
  }catch(e){console.error("admin_subscription_management_failed",e.message);return out({error:e.status?e.message:"Could not load or update subscription records"},e.status||502);}
 }
// Member directory source of truth: Firebase Authentication + Firestore.
const adminUsersPath=u.pathname==="/api/admin/users"||(u.pathname.startsWith("/api/admin/users/")&&req.method==="PATCH");
 if(adminUsersPath){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  try{
   if(req.method==="GET"&&u.pathname==="/api/admin/users"){
    const firebaseByUid=new Map();let firebaseAvailable=false,firebaseError="";
    try{
     let pageToken=null;
     do{
      const endpoint="accounts:batchGet?maxResults=1000"+(pageToken?"&nextPageToken="+encodeURIComponent(pageToken):"");
      const page=await firebaseAdminRequest(env,"GET",endpoint,null);
      for(const user of page.users||[])firebaseByUid.set(String(user.localId),user);
      pageToken=page.nextPageToken||null;
     }while(pageToken&&firebaseByUid.size<10000);
     firebaseAvailable=true;
    }catch(e){firebaseError=String(e.message||"Firebase Auth lookup failed").slice(0,180);console.warn("admin_members_firebase_lookup_failed",e.status||0,firebaseError);}
    let firestoreUsers=[],firestoreError="";
    try{firestoreUsers=await firestoreListCollection(env,"users");}
    catch(e){firestoreError=String(e.message||"Firestore profile directory lookup failed").slice(0,180);console.warn("admin_members_firestore_lookup_failed",e.status||0,firestoreError);}
    // Firestore profile documents are authoritative for CastDoo profile fields.
    // Resolve their UID from the document ID as well as legacy field aliases, then
    // hydrate any profile UID missing from the Auth batch response in small chunks.
    const profileUid = profile => String(profile.uid||profile.firebaseUid||profile.firebase_uid||profile._documentId||profile.id||"").trim();
    const missingProfileUids=[...new Set(firestoreUsers.map(profileUid).filter(uid=>uid&&!firebaseByUid.has(uid)))];
    for(let offset=0;offset<missingProfileUids.length;offset+=100){
     try{
      const lookup=await firebaseAdminRequest(env,"POST","accounts:lookup",{localId:missingProfileUids.slice(offset,offset+100)});
      for(const user of lookup.users||[])firebaseByUid.set(String(user.localId),user);
     }catch(e){console.warn("admin_members_profile_auth_hydration_failed",e.status||0,String(e.message||"").slice(0,140));}
    }
    const usersByIdentity=new Map();
    for(const user of firebaseByUid.values()){
     usersByIdentity.set("f:"+user.localId,{uid:String(user.localId),firebaseUid:String(user.localId),supabaseId:"",supabaseAuthUid:"",profileId:"",authProvider:"firebase",email:String(user.email||""),displayName:String(user.displayName||user.email?.split("@")[0]||"CastDoo user"),username:"",avatarUrl:String(user.photoUrl||""),online:false,disabled:user.disabled===true,accountStatus:"active",createdAt:user.createdAt||"",lastSignInAt:user.lastLoginAt||"",lastSeenAt:""});
    }
    for(const profile of firestoreUsers){
     const uid=profileUid(profile);if(!uid)continue;
     const authUser=firebaseByUid.get(uid)||{};
     const email=String(authUser.email||profile.email||profile.emailAddress||"").trim();
     const profileName=String(profile.displayName||profile.display_name||profile.name||profile.fullName||profile.full_name||profile.username||"").trim();
     const key="f:"+uid,existing=usersByIdentity.get(key)||{};
     usersByIdentity.set(key,{...existing,uid,firebaseUid:uid,supabaseId:"",supabaseAuthUid:"",profileId:"",authProvider:String(profile.provider||authUser.providerId||existing.authProvider||"firebase").toLowerCase(),email:String(existing.email||email).trim(),displayName:String(profileName||authUser.displayName||existing.displayName||email.split("@")[0]||"CastDoo user"),username:String(profile.username||profile.userName||existing.username||""),avatarUrl:String(profile.photoUrl||profile.avatarUrl||profile.avatar_url||authUser.photoUrl||existing.avatarUrl||""),online:existing.online===true,disabled:existing.disabled===true||authUser.disabled===true||String(profile.accountStatus||"").toLowerCase()==="banned",accountStatus:String(profile.accountStatus||existing.accountStatus||"active"),createdAt:existing.createdAt||profile.createdAt||"",lastSignInAt:authUser.lastLoginAt||existing.lastSignInAt||"",lastSeenAt:existing.lastSeenAt||""});
    }
    if(!firebaseAvailable&&firestoreError)return out({error:"Both Firebase Auth and Firestore user directories are unavailable.",details:firebaseError||firestoreError,users:[],count:0,totalMembers:0,providers:{firebase:false,firestore:false},diagnostics:{firebaseError:firebaseError||null,firestoreError:firestoreError||null}},502);
    const q=String(u.searchParams.get("q")||"").trim().toLowerCase();
    const users=[...usersByIdentity.values()].map(user=>({...user,id:user.profileId||user.uid,publicId:user.supabaseId||"",authUserId:user.supabaseAuthUid||"",isOnline:user.online===true})).filter(user=>!q||[user.uid,user.email,user.displayName,user.username,user.device,user.publicId].some(value=>String(value||"").toLowerCase().includes(q))).slice(0,1000);
    return out({users,count:users.length,totalMembers:usersByIdentity.size,providers:{firebase:firebaseAvailable,firestore:!firestoreError},source:"firebase_auth_plus_firestore_profiles",diagnostics:{firebaseError:firebaseError||null,firestoreError:firestoreError||null,firebaseAuthUsers:firebaseByUid.size,firestoreProfilesLoaded:firestoreUsers.length}});
   }
   const uid=decodeURIComponent(u.pathname.slice("/api/admin/users/".length)).trim();if(req.method!=="PATCH"||!uid||uid.length>128)return out({error:"Invalid user route"},404);
   let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}if(typeof input.disabled!=="boolean")return out({error:"A disabled true or false value is required."},400);
   const account=await firebaseAdminRequest(env,"POST","accounts:lookup",{localId:[uid]});const target=account.users?.[0];if(!target)return out({error:"Firebase account not found"},404);
   const owners=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean);if(input.disabled&&owners.includes(String(target.email||"").toLowerCase()))return out({error:"Owner/admin accounts cannot be suspended from this panel."},403);
   const updated=await firebaseAdminRequest(env,"POST","accounts:update",{localId:uid,disableUser:input.disabled});
   try{
    const query=new URLSearchParams();query.append("updateMask.fieldPaths","accountStatus");query.append("updateMask.fieldPaths","updatedAt");
    await firestoreRequest(env,"PATCH","users/"+encodeURIComponent(uid)+"?"+query.toString(),{fields:{accountStatus:fsEncodeValue(input.disabled?"banned":"active"),updatedAt:fsEncodeValue(new Date())}});
   }catch(profileError){if(profileError.status!==404)console.warn("admin_user_profile_status_sync_failed",profileError.status||0,String(profileError.message||"").slice(0,140));}
   if(mongoDb)await mongoDb.collection("admin_audit_logs").insertOne({action:input.disabled?"user.suspended":"user.restored",targetUid:uid,provider:"firebase",createdAt:new Date()});return out({uid,disabled:updated.disabled===true,accountStatus:input.disabled?"banned":"active",provider:"firebase"});
  }catch(e){console.error("admin_users_list_failed",e.message);return out({error:e.status?e.message:"Could not load the unified CastDoo account directory"},e.status||502);}
 }
 async function aiEncryptionKey(env){
  const secret=String(env.AI_PROVIDER_ENCRYPTION_KEY||"");if(secret.length<32)throw Object.assign(new Error("AI_PROVIDER_ENCRYPTION_KEY must be configured as a Cloudflare secret (at least 32 characters)."),{status:503});
  const digest=await crypto.subtle.digest("SHA-256",new TextEncoder().encode(secret));return crypto.subtle.importKey("raw",digest,{name:"AES-GCM"},false,["encrypt","decrypt"]);
 }
 function bytesToB64(bytes){let s="";for(const b of bytes)s+=String.fromCharCode(b);return btoa(s);}
 function b64ToBytes(value){const raw=atob(String(value||""));return Uint8Array.from(raw,c=>c.charCodeAt(0));}
 async function encryptAiKey(env,value){const key=await aiEncryptionKey(env),iv=crypto.getRandomValues(new Uint8Array(12)),cipher=await crypto.subtle.encrypt({name:"AES-GCM",iv},key,new TextEncoder().encode(value));return {keyIv:bytesToB64(iv),keyCipher:bytesToB64(new Uint8Array(cipher))};}
 async function decryptAiKey(env,row){const key=await aiEncryptionKey(env),plain=await crypto.subtle.decrypt({name:"AES-GCM",iv:b64ToBytes(row.keyIv)},key,b64ToBytes(row.keyCipher));return new TextDecoder().decode(plain);}
 function aiHostAllowed(provider,hostname,env){
  const hosts={openai:["api.openai.com"],gemini:["generativelanguage.googleapis.com"],anthropic:["api.anthropic.com"],groq:["api.groq.com"],openrouter:["openrouter.ai"]};
  const allowed=provider==="custom"?String(env.AI_ALLOWED_HOSTS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean):(hosts[provider]||[]);
  return allowed.includes(hostname.toLowerCase());
 }
 async function callAiProvider(env,row,messages){
  const apiKey=await decryptAiKey(env,row),base=String(row.baseUrl||"").replace(/\/+$/,""),anthropic=row.provider==="anthropic";
  const endpoint=base+(anthropic?"/messages":"/chat/completions"),system=messages.filter(x=>x.role==="system").map(x=>x.content).join("\n");
  const chat=messages.filter(x=>x.role!=="system").slice(-16);
  const body=anthropic?{model:row.model,max_tokens:700,system,messages:chat.map(x=>({role:x.role,content:x.content}))}:{model:row.model,messages:[...(system?[{role:"system",content:system}]:[]),...chat],temperature:0.2,max_tokens:700};
  const headers={"content-type":"application/json",accept:"application/json"};if(anthropic){headers["x-api-key"]=apiKey;headers["anthropic-version"]="2023-06-01";}else headers.authorization="Bearer "+apiKey;
  const response=await fetch(endpoint,{method:"POST",headers,body:JSON.stringify(body),signal:AbortSignal.timeout(25000)});
  const data=await response.json().catch(()=>({}));if(!response.ok)throw Object.assign(new Error(String(data.error?.message||data.message||"Provider returned HTTP "+response.status).slice(0,240)),{status:502,providerStatus:response.status});
  const answer=anthropic?(data.content||[]).filter(x=>x.type==="text").map(x=>x.text).join("\n"):String(data.choices?.[0]?.message?.content||"");
  if(!answer)throw Object.assign(new Error("AI provider returned an empty response."),{status:502});return {answer,status:response.status,usage:data.usage||null};
 }
 if(u.pathname.startsWith("/api/ai/")){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);
  const configs=mongoDb.collection("ai_provider_configs");
  try{
   if(req.method==="GET"&&u.pathname==="/api/ai/providers"){const rows=await configs.find({}).sort({provider:1}).toArray();return out({providers:rows.map(x=>({provider:x.provider,baseUrl:x.baseUrl,model:x.model,configured:Boolean(x.keyCipher),updatedAt:x.updatedAt||null}))});}
   if(req.method==="POST"&&u.pathname==="/api/ai/providers"){
    let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
    const provider=String(input.provider||"").toLowerCase(),baseUrl=String(input.baseUrl||"").trim(),model=String(input.model||"").trim(),apiKey=String(input.apiKey||"").trim();
    if(!["openai","gemini","anthropic","groq","openrouter","custom"].includes(provider))return out({error:"Unsupported AI provider."},400);
    let parsed;try{parsed=new URL(baseUrl);}catch{return out({error:"Enter a valid provider HTTPS URL."},400);}
    if(parsed.protocol!=="https:"||parsed.username||parsed.password||parsed.port&&parsed.port!=="443"||!aiHostAllowed(provider,parsed.hostname,env))return out({error:"Provider host is not on the approved HTTPS allowlist."},400);
    if(!model||model.length>160)return out({error:"A valid model ID is required."},400);
    const existing=await configs.findOne({_id:provider});if(!apiKey&&!(input.keepExistingKey&&existing?.keyCipher))return out({error:"Enter an API key or keep the existing saved key."},400);
    let encrypted={};if(apiKey){if(apiKey.length>4096)return out({error:"API key is too long."},400);encrypted=await encryptAiKey(env,apiKey);}
    const row={_id:provider,provider,baseUrl:parsed.toString().replace(/\/+$/,""),model,...(apiKey?encrypted:{}),updatedAt:new Date()};
    await configs.updateOne({_id:provider},{$set:row},{upsert:true});await mongoDb.collection("admin_audit_logs").insertOne({action:"ai.provider.saved",targetId:provider,createdAt:new Date()});
    return out({provider,baseUrl:row.baseUrl,model,configured:true});
   }
   if(req.method==="POST"&&u.pathname==="/api/ai/test"){
    let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const provider=String(input.provider||"").toLowerCase(),row=await configs.findOne({_id:provider});if(!row?.keyCipher)return out({error:"Configure this provider first."},404);
    const result=await callAiProvider(env,row,[{role:"user",content:"Reply with exactly: CastDoo AI connection OK"}]);return out({ok:true,status:result.status,answer:result.answer,usage:result.usage});
   }
   if(req.method==="POST"&&u.pathname==="/api/ai/chat"){
    let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const provider=String(input.provider||"").toLowerCase(),row=await configs.findOne({_id:provider}),message=String(input.message||"").trim();if(!row?.keyCipher)return out({error:"Configure this provider first."},404);if(!message||message.length>6000)return out({error:"Message is required and must be under 6000 characters."},400);
    const history=Array.isArray(input.history)?input.history.slice(-14).filter(x=>["user","assistant"].includes(x?.role)&&typeof x?.content==="string").map(x=>({role:x.role,content:x.content.slice(0,3000)})):[],result=await callAiProvider(env,row,[{role:"system",content:"You are the CastDoo Admin operations assistant. Provide concise, evidence-based operational guidance. Do not claim to perform actions."},...history,{role:"user",content:message}]);return out({answer:result.answer,usage:result.usage});
   }
   return out({error:"Route not found"},404);
  }catch(e){return out({error:e.status?e.message:"AI provider request failed"},e.status||502);}
 }
 if(req.method==="POST"&&u.pathname==="/api/push/send"){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);
  let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
  const title=String(input.title||"").trim().slice(0,100),message=String(input.message||input.body||"").trim().slice(0,2000);if(!title||!message)return out({error:"Title and message are required"},400);
  if(!env.FIREBASE_SERVICE_ACCOUNT_CASTDOO)return out({error:"Firebase Admin service account is not configured for FCM delivery."},503);
  const targetUids=Array.isArray(input.targetUids)?[...new Set(input.targetUids.map(x=>String(x).trim()).filter(Boolean))].slice(0,500):[];if(input.audience==="selected"&&!targetUids.length)return out({error:"Select at least one valid user UID"},400);
  const filter={enabled:true,transport:"fcm",token:{$type:"string"},...(input.audience==="selected"?{uid:{$in:targetUids}}:{})},rows=await mongoDb.collection("push_devices").find(filter).toArray(),campaignId=crypto.randomUUID(),now=new Date();
  await mongoDb.collection("notification_campaigns").insertOne({campaignId,title,message,audience:input.audience==="selected"?"selected":"all",targetUids,createdAt:now,deviceCount:rows.length,status:"sending",sent:0,failed:0});
  const accessToken=await firebaseAdminAccessToken(env);let sent=0,failed=0;
  for(const device of rows){
   const payload={message:{token:device.token,notification:{title,body:message.slice(0,700)},data:{title,body:message.slice(0,700),campaignId,actionUrl:String(input.actionUrl||"").startsWith("https://")?String(input.actionUrl).slice(0,400):"",priority:input.priority==="important"?"high":"normal"},android:{priority:input.priority==="important"?"HIGH":"NORMAL",notification:{channelId:"castdoo_updates"}}}};
   try{const response=await fetch("https://fcm.googleapis.com/v1/projects/"+encodeURIComponent(String(env.FIREBASE_PROJECT_ID||"castdoo"))+"/messages:send",{method:"POST",headers:{authorization:"Bearer "+accessToken,"content-type":"application/json"},body:JSON.stringify(payload)}),data=await response.json().catch(()=>({}));if(!response.ok){failed++;const detail=JSON.stringify(data);if(response.status===404||detail.includes("UNREGISTERED"))await mongoDb.collection("push_devices").updateOne({_id:device._id},{$set:{enabled:false,disabledAt:new Date()}});if(device.uid)await mongoDb.collection("notifications").insertOne({uid:device.uid,campaignId,title,body:message,read:false,createdAt:new Date(),deliveryStatus:"failed",deliveryError:String(data.error?.message||"FCM delivery failed").slice(0,300)});}else{sent++;if(device.uid)await mongoDb.collection("notifications").insertOne({uid:device.uid,campaignId,title,body:message,read:false,createdAt:new Date(),deliveryStatus:"sent"});}}
   catch(e){failed++;}
  }
  await mongoDb.collection("notification_campaigns").updateOne({campaignId},{$set:{status:"completed",sent,failed,completedAt:new Date()}});await mongoDb.collection("admin_audit_logs").insertOne({action:"push.sent",campaignId,sent,failed,createdAt:new Date()});return out({configured:true,transport:"Firebase Cloud Messaging",sent,failed,devices:rows.length,campaignId});
 }
 if(u.pathname.startsWith("/api/admin/community/servers")&&req.method==="GET"){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!env.NEON_DATABASE_URL)return out({error:"Community registry database is not configured on this Worker."},503);
  try{
   const sql=neon(env.NEON_DATABASE_URL),cursorRaw=u.searchParams.get("cursor");let cursor=null;
   if(cursorRaw){try{cursor=JSON.parse(new TextDecoder().decode(decode(cursorRaw)));}catch{cursor=null;}}
   const limit=Math.min(100,Math.max(1,Number(u.searchParams.get("limit"))||50));
   const memberMatch=u.pathname.match(/^\/api\/admin\/community\/servers\/([0-9a-f-]{36})\/members$/i);
   const detailMatch=u.pathname.match(/^\/api\/admin\/community\/servers\/([0-9a-f-]{36})$/i);
   if(u.pathname==="/api/admin/community/servers"){
    const cursorDate=cursor?.createdAt&&!Number.isNaN(Date.parse(cursor.createdAt))?new Date(cursor.createdAt).toISOString():null,cursorId=cursorDate&&/^[0-9a-f-]{36}$/i.test(String(cursor.id||""))?String(cursor.id):null;
    const rows=await sql.query("SELECT s.id::text AS id,s.slug,s.name,s.description,s.owner_profile_id::text AS owner_profile_id,s.visibility,s.discoverable,s.default_channel_id::text AS default_channel_id,s.member_count,s.created_at,s.updated_at,(SELECT count(*)::int FROM public.castdoo_registry_members m WHERE m.server_id=s.id) AS actual_member_count,(SELECT count(*)::int FROM public.castdoo_registry_categories c WHERE c.server_id=s.id) AS category_count,(SELECT count(*)::int FROM public.castdoo_registry_channels c WHERE c.server_id=s.id) AS channel_count,(SELECT count(*)::int FROM public.castdoo_registry_roles r WHERE r.server_id=s.id) AS role_count FROM public.castdoo_registry_servers s WHERE s.deleted_at IS NULL AND ($1::timestamptz IS NULL OR (s.created_at,s.id)<($1::timestamptz,$2::uuid)) ORDER BY s.created_at DESC,s.id DESC LIMIT $3",[cursorDate,cursorId,limit+1]);
    const hasMore=rows.length>limit,page=rows.slice(0,limit),owners=await firebaseProfileMap(env,page.map(row=>row.owner_profile_id)),serversPage=page.map(row=>({...row,member_count:Number(row.actual_member_count??row.member_count??0),owner:owners.get(String(row.owner_profile_id))||null})),last=page[page.length-1];
    const nextCursor=hasMore&&last?base64UrlBytes(new TextEncoder().encode(JSON.stringify({createdAt:last.created_at,id:last.id}))):null;
    return out({servers:serversPage,nextCursor,pageSize:limit});
   }
   if(memberMatch){
    const serverId=memberMatch[1],cursorDate=cursor?.joinedAt&&!Number.isNaN(Date.parse(cursor.joinedAt))?new Date(cursor.joinedAt).toISOString():null,cursorId=cursorDate?String(cursor.profileId||""):null;
    const rows=await sql.query("SELECT m.profile_id::text AS profile_id,m.nickname,m.joined_at,NULL::timestamptz AS last_seen_at,NULL::timestamptz AS timed_out_until,m.role_id::text AS role_id,COALESCE(r.name,'Member') AS role_name,COALESCE(r.color,'#A7B0C0') AS role_color,COALESCE(r.permissions,'[]'::jsonb) AS permissions FROM public.castdoo_registry_members m LEFT JOIN public.castdoo_registry_roles r ON r.server_id=m.server_id AND r.id=m.role_id WHERE m.server_id=$1::uuid AND ($2::timestamptz IS NULL OR (m.joined_at,m.profile_id)<($2::timestamptz,$3::text)) ORDER BY m.joined_at DESC,m.profile_id DESC LIMIT $4",[serverId,cursorDate,cursorId,limit+1]);
    const hasMore=rows.length>limit,page=rows.slice(0,limit),last=page[page.length-1],countRows=await sql.query("SELECT count(*)::int AS total FROM public.castdoo_registry_members WHERE server_id=$1::uuid",[serverId]),profiles=await firebaseProfileMap(env,page.map(row=>row.profile_id)),members=page.map(row=>({...row,profile:profiles.get(String(row.profile_id))||null}));
    const nextCursor=hasMore&&last?base64UrlBytes(new TextEncoder().encode(JSON.stringify({joinedAt:last.joined_at,profileId:last.profile_id}))):null;
    return out({serverId,total:Number(countRows[0]?.total||0),members,nextCursor,pageSize:limit});
   }
   if(detailMatch){
    const serverId=detailMatch[1],rows=await sql.query("SELECT s.id::text AS id,s.slug,s.name,s.description,s.owner_profile_id::text AS owner_profile_id,s.visibility,s.discoverable,s.default_channel_id::text AS default_channel_id,s.member_count,s.settings,s.created_at,s.updated_at,(SELECT count(*)::int FROM public.castdoo_registry_members m WHERE m.server_id=s.id) AS actual_member_count FROM public.castdoo_registry_servers s WHERE s.id=$1::uuid AND s.deleted_at IS NULL LIMIT 1",[serverId]);
    if(!rows.length)return out({error:"Community server not found"},404);
    const [categories,channels,roles]=await Promise.all([
     sql.query("SELECT id::text AS id,name,position,created_at FROM public.castdoo_registry_categories WHERE server_id=$1::uuid ORDER BY position,name",[serverId]),
     sql.query("SELECT id::text AS id,category_id::text AS category_id,name,topic,channel_type,position,read_only,slow_mode_seconds,created_at FROM public.castdoo_registry_channels WHERE server_id=$1::uuid ORDER BY position,name",[serverId]),
     sql.query("SELECT id::text AS id,name,color,position,permissions,is_system,created_at FROM public.castdoo_registry_roles WHERE server_id=$1::uuid ORDER BY position DESC,name",[serverId])
    ]);
    const owners=await firebaseProfileMap(env,[rows[0].owner_profile_id]);return out({server:{...rows[0],member_count:Number(rows[0].actual_member_count??rows[0].member_count??0),owner:owners.get(String(rows[0].owner_profile_id))||null,categories,channels,roles}});
   }
   return out({error:"Community route not found"},404);
  }catch(e){return out({error:"Could not load CastDoo community directory"},502);}
 }
 const localMongoAdminRoute=(req.method==="GET"&&["/api/admin/reports","/api/admin/campaigns","/api/admin/audit","/api/admin/devices","/api/overview","/api/announcements","/api/config"].includes(u.pathname))||(req.method==="POST"&&["/api/announcements"].includes(u.pathname))||(req.method==="PATCH"&&u.pathname==="/api/config")||(req.method==="DELETE"&&/^\/api\/announcements\/[a-f0-9]{24}$/i.test(u.pathname))||(req.method==="POST"&&/^\/api\/releases\/(stable|beta|admin)$/.test(u.pathname));
 if(localMongoAdminRoute){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!mongoDb)return out({error:"MongoDB connection is not configured on Cloudflare."},503);
  const d=mongoDb,now=new Date();
  if(req.method==="GET"&&u.pathname==="/api/admin/reports"){const reports=await d.collection("support_reports").find({}).sort({createdAt:-1}).limit(100).toArray();return out({reports:reports.map(({_id,...x})=>x)});}
  if(req.method==="GET"&&u.pathname==="/api/admin/campaigns"){const campaigns=await d.collection("notification_campaigns").find({}).sort({createdAt:-1}).limit(50).toArray();return out({campaigns:campaigns.map(({_id,...x})=>x)});}
  if(req.method==="GET"&&u.pathname==="/api/admin/audit"){const entries=await d.collection("admin_audit_logs").find({}).sort({createdAt:-1}).limit(100).toArray();return out({entries:entries.map(({_id,...x})=>x)});}
  if(req.method==="GET"&&u.pathname==="/api/admin/devices"){const f={enabled:true,transport:"fcm",token:{$type:"string"}};const [rows,tokens,users,installs,legacy,disabled]=await Promise.all([d.collection("push_devices").find(f).sort({updatedAt:-1}).limit(200).toArray(),d.collection("push_devices").countDocuments(f),d.collection("push_devices").distinct("uid",{$and:[f,{uid:{$type:"string"}}]}),d.collection("push_devices").distinct("installationId",{$and:[f,{installationId:{$type:"string",$ne:""}}]}),d.collection("push_devices").countDocuments({$and:[f,{$or:[{installationId:{$exists:false}},{installationId:null},{installationId:""}]}]}),d.collection("push_devices").countDocuments({enabled:false})]);const seen=new Set(),devices=rows.filter(x=>{const k=x.installationId?"install:"+x.installationId:"token:"+String(x.token||x.endpoint||x._id);if(seen.has(k))return false;seen.add(k);return true;}).map(x=>({uid:x.uid,installationId:x.installationId||null,platform:x.platform||"android",transport:x.transport==="fcm"?"FCM":"UnifiedPush",enabled:true,createdAt:x.createdAt||null,updatedAt:x.updatedAt||null,lastSeenAt:x.lastSeenAt||null}));return out({devices,total:devices.length,knownInstallations:installs.length,registeredAccounts:users.length,activePushTokens:tokens,legacyActiveTokens:legacy,disabledTokens:disabled});}
  if(req.method==="GET"&&u.pathname==="/api/overview"){const [announcements,events,config]=await Promise.all([d.collection("admin_announcements").countDocuments(),d.collection("admin_events").countDocuments({createdAt:{$gte:new Date(Date.now()-86400000)}}),d.collection("app_config").findOne({_id:"global"})]);return out({announcements,events24h:events,config:config||{versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}}});}
  if(req.method==="GET"&&u.pathname==="/api/announcements")return out(await d.collection("admin_announcements").find({}).sort({createdAt:-1}).limit(100).toArray());
  if(req.method==="POST"&&u.pathname==="/api/announcements"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const title=String(input.title||"").trim(),message=String(input.message||"").trim();if(!title||!message)return out({error:"Title and message are required"},400);const doc={title:title.slice(0,100),message:message.slice(0,2000),audience:["all","android"].includes(input.audience)?input.audience:"all",active:input.active!==false,createdAt:now,updatedAt:now};const result=await d.collection("admin_announcements").insertOne(doc);await d.collection("admin_audit_logs").insertOne({action:"announcement.created",targetId:result.insertedId,createdAt:now});return out({...doc,_id:result.insertedId},201);}
  const announcement=u.pathname.match(/^\/api\/announcements\/([a-f0-9]{24})$/i);if(req.method==="DELETE"&&announcement){const {ObjectId}=await import("mongodb");const result=await d.collection("admin_announcements").deleteOne({_id:new ObjectId(announcement[1])});return out({deleted:!!result.deletedCount},result.deletedCount?200:404);}
  if(req.method==="GET"&&u.pathname==="/api/config")return out(await d.collection("app_config").findOne({_id:"global"})||{versionName:"1.0.0",versionCode:1,minimumVersionCode:1,forceUpdate:false,maintenanceMode:false,maintenanceMessage:"",features:{announcements:true}});
  if(req.method==="PATCH"&&u.pathname==="/api/config"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const allowed={versionName:String(input.versionName||"1.0.0").slice(0,30),versionCode:Math.max(1,Number(input.versionCode)||1),minimumVersionCode:Math.max(1,Number(input.minimumVersionCode)||1),forceUpdate:Boolean(input.forceUpdate),maintenanceMode:Boolean(input.maintenanceMode),maintenanceMessage:String(input.maintenanceMessage||"").slice(0,300),features:{announcements:input.features?.announcements!==false}};await d.collection("app_config").updateOne({_id:"global"},{$set:{...allowed,updatedAt:now}},{upsert:true});await d.collection("admin_audit_logs").insertOne({action:"config.updated",createdAt:now});return out({_id:"global",...allowed});}
  const release=u.pathname.match(/^\/api\/releases\/(stable|beta|admin)$/);if(req.method==="POST"&&release){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const track=release[1],versionCode=Math.max(1,Number(input.versionCode)||1),minimumVersionCode=Math.max(1,Number(input.minimumVersionCode)||1),updateUrl=String(input.updateUrl||"").trim();if(!/^https:\/\//i.test(updateUrl))return out({error:"A secure HTTPS update URL is required"},400);const updateType=String(input.updateType||(input.forceUpdate?"major":"mini")).toLowerCase()==="major"?"major":"mini",doc={track,versionName:String(input.versionName||"1.0.0").slice(0,40),versionCode,minimumVersionCode,updateType,forceUpdate:updateType==="major",updateUrl,releaseNotes:String(input.releaseNotes||"").slice(0,3000),updatedAt:now};await d.collection("app_releases").updateOne({_id:track},{$set:doc},{upsert:true});await d.collection("admin_audit_logs").insertOne({action:"release.published",track,versionCode,createdAt:now});return out(doc);}
 }
 const reportMatch=u.pathname.match(/^\/api\/admin\/reports\/([a-f0-9-]+)$/i);
 const supportConversationMatch=u.pathname.match(/^\/api\/admin\/support\/conversations\/([a-f0-9-]+)\/messages$/i);
 const supportCallMatch=u.pathname.match(/^\/api\/admin\/support\/calls\/([a-f0-9-]+)(?:\/(answer|candidates|end))?$/i);
 if(req.method==="GET"&&u.pathname==="/api/home-posters"){if(!mongoDb)return out({error:"MongoDB connection is not configured"},503);const rows=await mongoDb.collection("home_posters").find({active:true}).sort({priority:1,updatedAt:-1}).limit(30).toArray();return out({posters:rows.map(({_id,...x})=>({id:String(_id),...x}))});}
 const posterId=u.pathname.match(/^\/api\/admin\/home-posters\/([a-f0-9]{24})$/i);
 if(req.method==="POST"&&u.pathname==="/api/admin/ai-credits/grant"){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  if(!env.NEON_DATABASE_URL)return out({error:"AI credits database is not configured"},503);
  let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
  const publicId=String(input.public_id||"").trim().toUpperCase(),amount=Number(input.amount),grantId=String(input.grant_id||"");
  if(!/^[A-Z0-9]{5,6}$/.test(publicId)||!Number.isSafeInteger(amount)||amount<1||amount>100000||!/^[a-zA-Z0-9:_-]{8,180}$/.test(grantId))return out({error:"Invalid credit grant"},400);
  let target;
  try{
   const doc=await firestoreRequest(env,"GET","publicIds/"+encodeURIComponent(publicId));
   target=String(fsDecodeFields(doc.fields||{}).uid||"");
  }catch(e){return out({error:e.status===404?"CastDoo ID not found":"CastDoo ID lookup failed"},e.status===404?404:503);}
  if(!target)return out({error:"CastDoo ID has no linked user"},404);
  try{
   const sql=neon(env.NEON_DATABASE_URL);
   const weekSql="(timezone('Asia/Kolkata', now())::date - ((extract(isodow from timezone('Asia/Kolkata', now()))::int - 1) * interval '1 day'))::date";
   await sql.query(`INSERT INTO public.castdoo_ai_credit_balances(uid,tier,weekly_remaining,week_start)
     VALUES ($1,'free',150,${weekSql}) ON CONFLICT(uid) DO NOTHING`,[target]);
   const rows=await sql.query(`WITH accepted AS (
     INSERT INTO public.castdoo_ai_credit_grants(grant_id,uid,credits) VALUES ($1,$2,$3)
     ON CONFLICT(grant_id) DO NOTHING RETURNING uid,credits
   ), applied AS (
     UPDATE public.castdoo_ai_credit_balances b
     SET purchased_remaining=b.purchased_remaining+a.credits,updated_at=now()
     FROM accepted a WHERE b.uid=a.uid
     RETURNING b.weekly_remaining,b.purchased_remaining,b.weekly_used,b.lifetime_used,b.week_start,b.tier
   ) SELECT * FROM applied`,["admin:"+grantId,target,amount]);
   return out({ok:true,already_applied:rows.length===0,credits:rows[0]||null});
  }catch(e){console.error("admin_ai_credit_grant_failed",String(e.message||"").slice(0,200));return out({error:"AI credit grant database unavailable"},503);}
 }
 const extraRoute=(req.method==="GET"&&u.pathname==="/api/admin/home-posters")||(req.method==="POST"&&u.pathname==="/api/admin/home-posters")||(req.method==="PATCH"&&posterId)||(req.method==="POST"&&u.pathname==="/api/admin/email-login")||(["GET","POST"].includes(req.method)&&u.pathname==="/api/admin/membership-permissions")||(req.method==="DELETE"&&u.pathname.startsWith("/api/admin/membership-permissions/"))||(req.method==="GET"&&u.pathname==="/api/admin/max-memberships")||(["PUT","DELETE"].includes(req.method)&&u.pathname.startsWith("/api/admin/max-memberships/")&&/^[A-Za-z0-9_-]{6,128}$/.test(u.pathname.slice("/api/admin/max-memberships/".length)))||(req.method==="PATCH"&&reportMatch)||(req.method==="GET"&&u.pathname==="/api/push/status")||(req.method==="GET"&&u.pathname==="/api/analytics/summary")||(req.method==="GET"&&u.pathname==="/api/analytics/trends")||(req.method==="GET"&&u.pathname==="/api/admin/actions/summary")||(req.method==="GET"&&u.pathname==="/api/admin/support/conversations")||(supportConversationMatch&&["GET","POST"].includes(req.method))||(req.method==="GET"&&u.pathname==="/api/admin/support/calling")||(req.method==="POST"&&u.pathname==="/api/admin/support/calling")||(req.method==="GET"&&u.pathname==="/api/admin/support/calls")||(supportCallMatch&&["GET","POST"].includes(req.method))||(u.pathname==="/api/admin/announcements"&&["GET","POST"].includes(req.method))||(/^\/api\/admin\/announcements\/[a-f0-9]{24}$/i.test(u.pathname)&&req.method==="DELETE");
 if(extraRoute){
  if(!mongoDb)return out({error:"MongoDB connection is not configured on Cloudflare."},503);
  const d=mongoDb,now=new Date();
  if(req.method==="POST"&&u.pathname==="/api/admin/email-login"){
   const ipHash=await sha256Hex("email-login:"+(req.headers.get("cf-connecting-ip")||"unknown")),prior=await env.DB.prepare("SELECT attempt_count,window_started_at,blocked_until FROM admin_pair_attempts WHERE ip_hash=?").bind(ipHash).first(),window=15*60*1000,within=prior&&Date.now()-Number(prior.window_started_at||0)<window,count=within?Number(prior.attempt_count||0):0;
   if(Number(prior?.blocked_until||0)>Date.now()||count>=5)return out({error:"Too many sign-in attempts. Try again later."},429);
   let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
   const email=String(input.email||"").trim().toLowerCase(),password=String(input.password||"");if(!email||!password||password.length>256)return out({error:"Email and password are required."},400);
   if(!env.FIREBASE_WEB_API_KEY)return out({error:"Firebase email sign-in is not configured on Cloudflare."},503);
   const response=await fetch("https://identitytoolkit.googleapis.com/v1/accounts:signInWithPassword?key="+encodeURIComponent(env.FIREBASE_WEB_API_KEY),{method:"POST",headers:{"content-type":"application/json"},body:JSON.stringify({email,password,returnSecureToken:true})});
   const payload=await response.json().catch(()=>({}));if(!response.ok){const next=count+1;await env.DB.prepare("INSERT INTO admin_pair_attempts(ip_hash,attempt_count,window_started_at,blocked_until) VALUES(?,?,?,?) ON CONFLICT(ip_hash) DO UPDATE SET attempt_count=excluded.attempt_count,window_started_at=excluded.window_started_at,blocked_until=excluded.blocked_until").bind(ipHash,next,within?Number(prior.window_started_at):Date.now(),next>=5?Date.now()+window:0).run();return out({error:next>=5?"Too many sign-in attempts. Try again later.":"Invalid email or password."},401);}
   const owners=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean),isOwner=owners.includes(email),assignment=isOwner?null:await d.collection("admin_role_assignments").findOne({email,active:true}),role=isOwner?"owner":String(assignment?.role||"");if(!isOwner&&!assignment)return out({error:"This account does not have an assigned Admin role."},403);if(!isOwner&&!DEFAULT_ROLES.some(x=>x.name===role)&&!await d.collection("admin_roles").findOne({name:role}))return out({error:"The assigned Admin role is unavailable. Contact the Owner."},403);
   await env.DB.prepare("DELETE FROM admin_pair_attempts WHERE ip_hash=?").bind(ipHash).run();const token=newAdminToken(),tokenHash=await sha256Hex(token);await d.collection("admin_devices").insertOne({tokenHash,label:"CastDoo Admin · "+email,email,role,firebaseUid:String(payload.localId||""),authMethod:"firebase_email",createdAt:now,lastSeenAt:now,revokedAt:null,supportCallsEnabled:false});await d.collection("admin_audit_logs").insertOne({action:"admin.email_login",actor:email,role,createdAt:now});return out({token,role,email:payload.email||email,firebaseUid:String(payload.localId||"")});
  }
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  const membershipPermissionPath=u.pathname==="/api/admin/membership-permissions";
  if(membershipPermissionPath||u.pathname.startsWith("/api/admin/membership-permissions/")){
   const bearer=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]||"",hash=await sha256Hex(bearer);
   const device=await d.collection("admin_devices").findOne({tokenHash:hash,revokedAt:null});
   const ownerEmails=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean);
   if(!device||!(device.role==="owner"||ownerEmails.includes(String(device.email||"").toLowerCase())))return out({error:"Only the primary Owner can manage Firestore membership permissions."},403);
   if(req.method==="GET"&&membershipPermissionPath){
    const docs=await firestoreListCollection(env,"adminPermissions");
    return out({permissions:docs.map(({id,_documentId,...values})=>({uid:id,...values}))});
   }
   if(req.method==="POST"&&membershipPermissionPath){
    let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
    const uid=String(input.uid||"").trim(),source=input.permissions&&typeof input.permissions==="object"?input.permissions:{};
    if(!/^[A-Za-z0-9_-]{6,128}$/.test(uid))return out({error:"Enter a valid Firebase UID."},400);
    const allowed=["usersRead","usersWrite","membershipRead","plusWrite","maxWrite"];
    const permissions={};for(const key of allowed)permissions[key]=source[key]===true;
    await firestoreSetAdminPermission(env,uid,permissions);
    await d.collection("admin_audit_logs").insertOne({action:"admin.membership_permissions.updated",targetUid:uid,permissions,createdAt:now});
    return out({uid,permissions,saved:true});
   }
   const targetUid=decodeURIComponent(u.pathname.slice("/api/admin/membership-permissions/".length)).trim();
   if(req.method==="DELETE"&&targetUid&&/^[A-Za-z0-9_-]{6,128}$/.test(targetUid)){
    await firestoreRequest(env,"DELETE","adminPermissions/"+encodeURIComponent(targetUid));
    await d.collection("admin_audit_logs").insertOne({action:"admin.membership_permissions.revoked",targetUid,createdAt:now});
    return out({uid:targetUid,revoked:true});
   }
   return out({error:"Invalid membership permission route"},404);
  }
  if(req.method==="GET"&&u.pathname==="/api/admin/max-memberships"){
   const docs=await firestoreListMaxCollection(env),uids=docs.map(x=>x.id),profiles=await firebaseProfileMap(env,uids);
   const maxMemberships=docs.map(doc=>{const profile=profiles.get(doc.id)||{};return {uid:doc.id,email:profile.email||"",displayName:profile.displayName||"CastDoo user",fields:doc.fields};});
   return out({maxMemberships,count:maxMemberships.length,generatedAt:new Date().toISOString()});
  }
  const maxMembershipMatch=u.pathname.startsWith("/api/admin/max-memberships/")?u.pathname.slice("/api/admin/max-memberships/".length).match(/^([A-Za-z0-9_-]{6,128})$/):null;
  if(maxMembershipMatch&&req.method==="PUT"){
   let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}
   const uid=maxMembershipMatch[1],fields=input.fields;
   if(!fields||typeof fields!=="object"||Array.isArray(fields)||Object.keys(fields).length<1||Object.keys(fields).length>40||JSON.stringify(fields).length>32000)return out({error:"Provide a valid Max entitlement fields object (1–40 fields, up to 32 KB)."},400);
   if(Object.keys(fields).some(key=>! /^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(key)))return out({error:"One or more entitlement field names are invalid."},400);
   await firestoreSetDocument(env,"creator_entitlements",uid,fields);
   await d.collection("admin_audit_logs").insertOne({action:"membership.max.updated",targetUid:uid,fieldNames:Object.keys(fields),createdAt:now});
   return out({uid,saved:true});
  }
  if(maxMembershipMatch&&req.method==="DELETE"){
   await firestoreRequest(env,"DELETE","creator_entitlements/"+encodeURIComponent(maxMembershipMatch[1]));
   await d.collection("admin_audit_logs").insertOne({action:"membership.max.deleted",targetUid:maxMembershipMatch[1],createdAt:now});
   return out({uid:maxMembershipMatch[1],deleted:true});
  }
  if(req.method==="GET"&&u.pathname==="/api/admin/roles"){const custom=await d.collection("admin_roles").find({}).sort({name:1}).toArray(),roles=[...DEFAULT_ROLES.filter(x=>!custom.some(y=>y.name===x.name)),...custom.map(({_id,...x})=>x)],assignments=await d.collection("admin_role_assignments").find({active:true}).sort({email:1}).toArray(),owners=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase()).filter(Boolean).map(email=>({email,role:"owner",protected:true}));return out({roles,assignments:[...owners,...assignments.map(({_id,...x})=>({...x,protected:false}))],permissions:ROLE_PERMISSIONS,canManage:true});}
  if(req.method==="POST"&&u.pathname==="/api/admin/roles"){const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]||"",hash=await sha256Hex(token),device=await d.collection("admin_devices").findOne({tokenHash:hash,revokedAt:null});if(device?.role&&device.role!=="owner")return out({error:"Only the primary Owner can create roles."},403);let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const name=String(input.name||"").trim().toLowerCase().replace(/[^a-z0-9_-]/g,"-").slice(0,32),permissions=[...new Set((Array.isArray(input.permissions)?input.permissions:[]).map(String).filter(x=>ROLE_PERMISSIONS.includes(x)))];if(name.length<2||!permissions.length)return out({error:"Role name and at least one valid permission are required."},400);if([...DEFAULT_ROLES.map(x=>x.name)].includes(name)||await d.collection("admin_roles").findOne({name}))return out({error:"That role name already exists."},409);const role={name,permissions,createdAt:now,updatedAt:now};await d.collection("admin_roles").insertOne(role);await d.collection("admin_audit_logs").insertOne({action:"admin.role.created",targetId:name,createdAt:now});return out(role,201);}
  if(req.method==="POST"&&u.pathname==="/api/admin/roles/assignments"){const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]||"",hash=await sha256Hex(token),device=await d.collection("admin_devices").findOne({tokenHash:hash,revokedAt:null});if(device?.role&&device.role!=="owner")return out({error:"Only the primary Owner can assign Admin roles."},403);let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const email=String(input.email||"").trim().toLowerCase(),role=String(input.role||"").trim().toLowerCase(),owners=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase());if(!/^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$/.test(email))return out({error:"Enter a valid email address."},400);if(owners.includes(email))return out({error:"The primary Owner account is protected."},403);const exists=DEFAULT_ROLES.some(x=>x.name===role)||await d.collection("admin_roles").findOne({name:role});if(!exists)return out({error:"Choose an existing role."},400);await d.collection("admin_role_assignments").updateOne({email},{$set:{email,role,active:true,updatedAt:now},$setOnInsert:{createdAt:now}},{upsert:true});await d.collection("admin_audit_logs").insertOne({action:"admin.role.assigned",targetId:email,role,createdAt:now});return out({email,role,updated:true});}
  if(req.method==="DELETE"&&roleAssignmentDelete){const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]||"",hash=await sha256Hex(token),device=await d.collection("admin_devices").findOne({tokenHash:hash,revokedAt:null});if(device?.role&&device.role!=="owner")return out({error:"Only the primary Owner can revoke Admin roles."},403);const email=decodeURIComponent(roleAssignmentDelete[1]).trim().toLowerCase(),owners=String(env.ADMIN_OWNER_EMAILS||"").split(",").map(x=>x.trim().toLowerCase());if(owners.includes(email))return out({error:"The primary Owner account is protected."},403);const result=await d.collection("admin_role_assignments").deleteOne({email});await d.collection("admin_devices").updateMany({email,role:{$ne:"owner"},revokedAt:null},{$set:{revokedAt:now}});await d.collection("admin_audit_logs").insertOne({action:"admin.role.revoked",targetId:email,createdAt:now});return out({revoked:!!result.deletedCount},result.deletedCount?200:404);}
  if(req.method==="GET"&&u.pathname==="/api/home-posters"){const rows=await d.collection("home_posters").find({active:true}).sort({priority:1,updatedAt:-1}).limit(30).toArray();return out({posters:rows.map(({_id,...x})=>({id:String(_id),...x}))});}
  if(req.method==="GET"&&u.pathname==="/api/admin/home-posters"){const rows=await d.collection("home_posters").find({}).sort({priority:1,updatedAt:-1}).limit(30).toArray();return out({posters:rows.map(({_id,...x})=>({id:String(_id),...x}))});}
  if(req.method==="POST"&&u.pathname==="/api/admin/home-posters"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const title=String(input.title||"").trim().slice(0,90),subtitle=String(input.subtitle||"").trim().slice(0,160),targetTab=Number(input.targetTab);if(!title||!subtitle||![0,2,3,9,17,18,19].includes(targetTab))return out({error:"Title, subtitle and a valid destination are required."},400);const doc={title,subtitle,targetTab,artKey:String(input.artKey||"live").slice(0,24),active:input.active!==false,priority:Math.max(0,Math.min(1000,Number(input.priority)||100)),createdAt:now,updatedAt:now};const result=await d.collection("home_posters").insertOne(doc);await d.collection("admin_audit_logs").insertOne({action:"home_poster.created",targetId:String(result.insertedId),createdAt:now});return out({poster:{id:String(result.insertedId),...doc}},201);}
  if(req.method==="PATCH"&&posterId){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const {ObjectId}=await import("mongodb"),update={updatedAt:now};if(typeof input.active==="boolean")update.active=input.active;if(input.priority!=null)update.priority=Math.max(0,Math.min(1000,Number(input.priority)||0));const result=await d.collection("home_posters").updateOne({_id:new ObjectId(posterId[1])},{$set:update});return out({updated:!!result.matchedCount},result.matchedCount?200:404);}
  if(req.method==="PATCH"&&reportMatch){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const status=String(input.status||"");if(!["open","in_review","resolved","rejected"].includes(status))return out({error:"Invalid report status"},400);const result=await d.collection("support_reports").updateOne({reportId:reportMatch[1]},{$set:{status,updatedAt:now}});return out({updated:!!result.modifiedCount},result.matchedCount?200:404);}
  if(req.method==="GET"&&u.pathname==="/api/push/status"){const f={enabled:true,$or:[{transport:"fcm",token:{$type:"string"}},{transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"},"keys.auth":{$type:"string"}}]};const [stats,totalUsers,fcmDevices,unifiedPushDevices]=await Promise.all([Promise.all([d.collection("push_devices").countDocuments(f),d.collection("push_devices").distinct("uid",{$and:[f,{uid:{$type:"string"}}]}),d.collection("push_devices").distinct("installationId",{$and:[f,{installationId:{$type:"string",$ne:""}}]}),d.collection("push_devices").countDocuments({enabled:false})]),d.collection("app_users").countDocuments(),d.collection("push_devices").countDocuments({enabled:true,transport:"fcm",token:{$type:"string"}}),d.collection("push_devices").countDocuments({enabled:true,transport:"unifiedpush",endpoint:{$type:"string"},"keys.p256dh":{$type:"string"},"keys.auth":{$type:"string"}})]);return out({configured:Boolean(env.FIREBASE_SERVICE_ACCOUNT_CASTDOO),fcmConfigured:Boolean(env.FIREBASE_SERVICE_ACCOUNT_CASTDOO),fcmDevices,firebaseAdminConfigured:Boolean(env.FIREBASE_SERVICE_ACCOUNT_CASTDOO),firebaseProject:env.FIREBASE_PROJECT_ID||"castdoo",totalUsers,totalUsersSource:"firebase_auth_and_observed_sessions",registeredUsers:stats[1].length,registeredDevices:stats[2].length,registeredPushTokens:stats[0],legacyPushTokens:0,disabledPushTokens:stats[3],unifiedPushDevices:0,legacyUnifiedPushDevices:unifiedPushDevices,transport:"Firebase Cloud Messaging",deliveryAvailable:Boolean(env.FIREBASE_SERVICE_ACCOUNT_CASTDOO),message:env.FIREBASE_SERVICE_ACCOUNT_CASTDOO?"Firebase push delivery is configured.":"Firebase Admin service account is not configured on this Worker."});}
  if(req.method==="GET"&&u.pathname==="/api/analytics/summary"){const since=new Date(Date.now()-DAY);const [observedUsers,activeUsers24h,push,failed,reportsOpen,reports24h,hourly]=await Promise.all([d.collection("app_users").countDocuments(),d.collection("app_users").countDocuments({lastSeenAt:{$gte:since}}),d.collection("notification_campaigns").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:null,total:{$sum:{$ifNull:["$sent",0]}}}}]).toArray(),d.collection("notification_campaigns").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:null,total:{$sum:{$ifNull:["$failed",0]}}}}]).toArray(),d.collection("support_reports").countDocuments({status:"open"}),d.collection("support_reports").countDocuments({createdAt:{$gte:since}}),d.collection("admin_events").aggregate([{$match:{createdAt:{$gte:since}}},{$group:{_id:{$dateToString:{format:"%Y-%m-%dT%H:00:00.000Z",date:"$createdAt"}},events:{$sum:1}}},{$sort:{_id:1}}]).toArray()]);const map=new Map(hourly.map(x=>[x._id,x.events]));const hourlyEvents=Array.from({length:24},(_,i)=>{const t=new Date(Date.now()-(23-i)*3600000);t.setUTCMinutes(0,0,0);const key=t.toISOString().slice(0,13)+":00:00.000Z";return {hour:key,events:map.get(key)||0};});return out({totalUsers:observedUsers,totalUsersSource:"observed_app_sessions",observedUsers,activeUsers24h,pushSent24h:push[0]?.total||0,pushFailed24h:failed[0]?.total||0,reportsOpen,reports24h,hourlyEvents});}
  if(req.method==="GET"&&u.pathname==="/api/analytics/trends"){const requested=["7d","30d","90d"].includes(u.searchParams.get("range"))?u.searchParams.get("range"):"7d",days=requested==="30d"?30:requested==="90d"?90:7,start=new Date(Date.now()-days*DAY),now2=new Date();const [users,events,reports,push]=await Promise.all([d.collection("app_users").aggregate([{$match:{firstSeenAt:{$gte:start}}},{$group:{_id:{$dateToString:{format:"%Y-%m-%d",date:"$firstSeenAt",timezone:"Asia/Kolkata"}},count:{$sum:1}}}]).toArray(),d.collection("admin_events").aggregate([{$match:{createdAt:{$gte:start}}},{$group:{_id:{$dateToString:{format:"%Y-%m-%d",date:"$createdAt",timezone:"Asia/Kolkata"}},count:{$sum:1}}}]).toArray(),d.collection("support_reports").aggregate([{$match:{createdAt:{$gte:start}}},{$group:{_id:{$dateToString:{format:"%Y-%m-%d",date:"$createdAt",timezone:"Asia/Kolkata"}},count:{$sum:1}}}]).toArray(),d.collection("notification_campaigns").aggregate([{$match:{createdAt:{$gte:start}}},{$group:{_id:{$dateToString:{format:"%Y-%m-%d",date:"$createdAt",timezone:"Asia/Kolkata"}},sent:{$sum:{$ifNull:["$sent",0]}},failed:{$sum:{$ifNull:["$failed",0]}}}}]).toArray()]);const idx=a=>new Map(a.map(x=>[x._id,x]));const um=idx(users),em=idx(events),rm=idx(reports),pm=idx(push);const series=Array.from({length:days},(_,i)=>{const date=new Date(start.getTime()+i*DAY),key=new Intl.DateTimeFormat("en-CA",{timeZone:"Asia/Kolkata",year:"numeric",month:"2-digit",day:"2-digit"}).format(date);return {date,newUsers:um.get(key)?.count||0,activeUsers:0,appEvents:em.get(key)?.count||0,supportReports:rm.get(key)?.count||0,pushSent:pm.get(key)?.sent||0,pushFailed:pm.get(key)?.failed||0};});return out({range:requested,days,timezone:"Asia/Kolkata",generatedAt:now2.toISOString(),totals:{firstSeenUsers:series.reduce((a,x)=>a+x.newUsers,0),activeUsers:0,appEvents:series.reduce((a,x)=>a+x.appEvents,0),supportReports:series.reduce((a,x)=>a+x.supportReports,0),pushSent:series.reduce((a,x)=>a+x.pushSent,0),pushFailed:series.reduce((a,x)=>a+x.pushFailed,0)},series,eventTypes:[],definitions:{activeUsers:"Not available until event identity aggregation is migrated."}});}
  if(req.method==="GET"&&u.pathname==="/api/admin/actions/summary"){const [reports,conversations,calls,campaigns,events]=await Promise.all([d.collection("support_reports").countDocuments({status:"open"}),d.collection("support_conversations").countDocuments({status:{$in:["open","waiting"]}}),d.collection("support_call_requests").countDocuments({status:"pending",expiresAt:{$gt:now}}),d.collection("notification_campaigns").countDocuments({createdAt:{$gte:new Date(Date.now()-DAY)}}),d.collection("admin_events").countDocuments({createdAt:{$gte:new Date(Date.now()-DAY)}})]);return out({openReports:reports,openSupportConversations:conversations,pendingSupportCalls:calls,campaigns24h:campaigns,events24h:events,generatedAt:now});}
  if(req.method==="GET"&&u.pathname==="/api/admin/support/conversations"){const rows=await d.collection("support_conversations").find({}).sort({updatedAt:-1}).limit(60).toArray();return out({conversations:rows.map(({_id,conversationId,...c})=>({id:conversationId,...c}))});}
  if(supportConversationMatch){const id=supportConversationMatch[1],conversation=await d.collection("support_conversations").findOne({conversationId:id});if(!conversation)return out({error:"Support conversation not found"},404);if(req.method==="GET"){const messages=await d.collection("support_messages").find({conversationId:id}).sort({createdAt:1}).limit(300).toArray();return out({conversation:{id,uid:conversation.uid,email:conversation.email||"",displayName:conversation.displayName||"",identityProvider:conversation.identityProvider||"",status:conversation.status,createdAt:conversation.createdAt,updatedAt:conversation.updatedAt},messages:messages.map(({_id,conversationId,...m})=>({...m,id:String(_id)}))});}let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const message=String(input.message||"").trim().slice(0,4000);if(!message)return out({error:"Write a reply first"},400);if(!["open","waiting"].includes(conversation.status))return out({error:"This support conversation is closed or unavailable"},404);const doc={conversationId:id,uid:conversation.uid,sender:"admin",senderId:"admin",message,createdAt:now},result=await d.collection("support_messages").insertOne(doc);await d.collection("support_conversations").updateOne({_id:conversation._id},{$set:{updatedAt:now,lastMessageAt:now,lastMessagePreview:message.slice(0,140),lastSender:"admin"}});await d.collection("admin_audit_logs").insertOne({action:"support.chat_replied",targetId:id,createdAt:now});return out({message:{id:String(result.insertedId),sender:"admin",message,createdAt:now}},201);}
  const bearer=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]||"",tokenHash=await sha256Hex(bearer),device=await d.collection("admin_devices").findOne({tokenHash,revokedAt:null});
  if(u.pathname==="/api/admin/support/calling"&&req.method==="GET")return out({enabled:device?.supportCallsEnabled===true,label:device?.label||"Admin device"});
  if(u.pathname==="/api/admin/support/calling"&&req.method==="POST"){if(!device)return out({error:"Admin device session is invalid"},401);let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}if(typeof input.enabled!=="boolean")return out({error:"enabled must be true or false"},400);await d.collection("admin_devices").updateOne({_id:device._id},{$set:{supportCallsEnabled:input.enabled,lastSeenAt:now}});await d.collection("admin_audit_logs").insertOne({action:input.enabled?"support.calls_enabled":"support.calls_disabled",actor:device.label||"admin_device",createdAt:now});return out({updated:true,enabled:input.enabled});}
  if(req.method==="GET"&&u.pathname==="/api/admin/support/calls"){if(!device?.supportCallsEnabled)return out({calls:[],callingEnabled:false});const rows=await d.collection("support_call_requests").find({status:{$in:["pending","accepted"]},expiresAt:{$gt:now}}).sort({createdAt:1}).limit(10).toArray();return out({callingEnabled:true,calls:rows.map(({_id,callId,uid,identityProvider,email,device:dev,displayName,topic,createdAt,expiresAt,status,offerSdp})=>({id:callId,uid,identityProvider,email,device:dev,displayName,topic,createdAt,expiresAt,status,hasOffer:!!offerSdp}))});}
  if(supportCallMatch){if(!device?.supportCallsEnabled)return out({error:"Turn on support calling on this admin device first"},403);const id=supportCallMatch[1],action=supportCallMatch[2]||"";if(req.method==="GET"){const call=await d.collection("support_call_requests").findOne({callId:id,status:{$in:["pending","accepted","ended","declined"]}});if(!call)return out({error:"Support call is no longer available"},404);return out({id,uid:call.uid,displayName:call.displayName,offerSdp:call.offerSdp||"",status:call.status,iceServers:call.iceServers||[],userCandidates:call.userCandidates||[],adminCandidates:call.adminCandidates||[]});}if(action==="answer"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const status=input.accept===true?"accepted":"declined",answerSdp=String(input.answerSdp||"").slice(0,30000);if(status==="accepted"&&!answerSdp)return out({error:"A WebRTC answer is required"},400);const match={callId:id,status:"pending",expiresAt:{$gt:now}};if(status==="accepted")match.offerSdp={$type:"string"};const result=await d.collection("support_call_requests").updateOne(match,{$set:{status,answerSdp:status==="accepted"?answerSdp:"",answeredBy:device.label||"Admin device",answeredAt:now,...(status==="accepted"?{expiresAt:new Date(Date.now()+3*60*60*1000)}:{})}});return out({updated:!!result.matchedCount,status},result.matchedCount?200:404);}if(action==="end"){const result=await d.collection("support_call_requests").updateOne({callId:id,status:"accepted"},{$set:{status:"ended",endedAt:now}});return out({ended:!!result.matchedCount},result.matchedCount?200:404);}if(action==="candidates"){let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const candidate=String(input.candidate||"").slice(0,2048);if(!candidate)return out({error:"ICE candidate is missing"},400);const result=await d.collection("support_call_requests").updateOne({callId:id,status:{$in:["pending","accepted"]},expiresAt:{$gt:now}},{$push:{adminCandidates:{candidate,sdpMid:String(input.sdpMid||"").slice(0,128),sdpMLineIndex:Number(input.sdpMLineIndex)||0,createdAt:now}}});return out({updated:!!result.matchedCount},result.matchedCount?200:404);}}
  if(u.pathname==="/api/admin/announcements"){if(req.method==="GET")return out({announcements:await d.collection("admin_announcements").find({}).sort({createdAt:-1}).limit(100).toArray()});let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const title=String(input.title||"").trim(),message=String(input.message||"").trim();if(!title||!message)return out({error:"Title and message are required"},400);const doc={title:title.slice(0,100),message:message.slice(0,2000),audience:["all","android"].includes(input.audience)?input.audience:"all",active:true,createdAt:now,updatedAt:now};const result=await d.collection("admin_announcements").insertOne(doc);await d.collection("admin_audit_logs").insertOne({action:"announcement.created",targetId:String(result.insertedId),createdAt:now});return out({announcement:{...doc,id:String(result.insertedId)}},201);}
  const ann=u.pathname.match(/^\/api\/admin\/announcements\/([a-f0-9]{24})$/i);if(req.method==="DELETE"&&ann){const {ObjectId}=await import("mongodb");const result=await d.collection("admin_announcements").deleteOne({_id:new ObjectId(ann[1])});return out({deleted:!!result.deletedCount},result.deletedCount?200:404);}
 }
 if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
 if(req.method==="GET"&&u.pathname==="/api/admin/infrastructure/overview"){
  await collect(env.DB);
  const [ss,cs]=await Promise.all([servers(env.DB),env.DB.prepare("SELECT * FROM infra_status_current").all()]);
  const m=new Map((cs.results||[]).map(x=>[x.server_id,x])),now=Date.now();
  const hydrated=ss.map(s=>{const x=m.get(s.id),fresh=x&&now-x.checked_at<6*60000;return {...s,metadata:JSON.parse(s.metadata_json||"{}"),health:fresh?x.health:"unknown",healthSource:fresh?"live_probe":"stale",healthError:fresh?x.error:"No recent health check",healthCheckedAt:x?new Date(x.checked_at).toISOString():null,latencyMs:fresh?x.latency_ms:null,httpStatus:fresh?x.http_status:null,roomCount:-1,lastMetricAt:x?new Date(x.checked_at).toISOString():null};});
  const c=await env.DB.prepare("SELECT * FROM infra_routing_config WHERE id=1").first();
  return out({servers:hydrated,config:c?{render_weight:c.render_weight,cloudflare_1_weight:c.cloudflare_1_weight,cloudflare_2_weight:c.cloudflare_2_weight,creation_paused:!!c.creation_paused,auto_mode:!!c.auto_mode}:{render_weight:0,cloudflare_1_weight:30,cloudflare_2_weight:70,creation_paused:false,auto_mode:true},generatedAt:now,statusStorage:{provider:"Cloudflare D1",weeklyHistoryDays:7,monthlySummaryDays:30}});
 }
 if(req.method==="GET"&&u.pathname==="/api/admin/infrastructure/metrics"){
  await collect(env.DB);const mins=({"1h":60,"24h":1440,"7d":10080})[u.searchParams.get("range")]||1440,since=Date.now()-mins*60000;
  const [ss,rr,cc]=await Promise.all([servers(env.DB),env.DB.prepare("SELECT * FROM infra_status_history WHERE checked_at>=? ORDER BY checked_at ASC LIMIT 12000").bind(since).all(),env.DB.prepare("SELECT * FROM infra_status_current").all()]);
  const current=new Map((cc.results||[]).map(x=>[x.server_id,x])),groups=ss.map(s=>({id:s.id,provider:s.provider,account_slot:s.account_slot,series:(rr.results||[]).filter(x=>x.server_id===s.id).map(x=>({captured_at:new Date(x.checked_at).toISOString(),health:x.health,latency_p50_ms:x.latency_ms,http_status:x.http_status,error:x.error})),latest:current.get(s.id)||{},peaks:{}}));
  const all=groups.flatMap(g=>g.series),lat=all.map(x=>Number(x.latency_p50_ms)).filter(Number.isFinite);
  return out({status:"Live health probes stored in Cloudflare D1",generatedAt:Date.now(),sampleCount:all.length,metrics:{checkedServers:current.size,healthyServers:[...current.values()].filter(x=>x.health==="healthy").length,unhealthyServers:[...current.values()].filter(x=>x.health==="unhealthy").length,unknownServers:[...current.values()].filter(x=>x.health==="unknown").length,averageLatencyMs:lat.length?Math.round(lat.reduce((a,b)=>a+b,0)/lat.length):-1,maxLatencyMs:lat.length?Math.max(...lat):-1,healthyChecks:all.filter(x=>x.health==="healthy").length,unhealthyChecks:all.filter(x=>x.health==="unhealthy").length},serverMetrics:groups,retention:{rawHistoryDays:7,dailySummaryDays:30}});
 }
 if(req.method==="GET"&&u.pathname==="/api/admin/infrastructure/archives"){const r=await env.DB.prepare("SELECT day AS archive_date,updated_at AS generated_at,SUM(checks) AS metric_count,0 AS telemetry_count FROM infra_status_daily GROUP BY day ORDER BY day DESC LIMIT 60").all();return out({archives:r.results||[]});}
 if(req.method==="PATCH"&&u.pathname.startsWith("/api/admin/infrastructure/servers/")){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);
  const id=decodeURIComponent(u.pathname.slice("/api/admin/infrastructure/servers/".length));if(!id||id.length>120||id.includes("/"))return out({error:"Invalid server ID"},400);
  let input;try{input=await req.json();}catch{return out({error:"Invalid JSON body"},400);}const patch={};
  for(const key of ["enabled","paused","drain"])if(typeof input[key]==="boolean")patch[key]=input[key];
  if(input.weight!==undefined){const weight=Number(input.weight);if(!Number.isFinite(weight)||weight<0||weight>100)return out({error:"Server weight must be between 0 and 100"},400);patch.weight=weight;}
  const fields=Object.keys(patch);if(!fields.length)return out({error:"No supported server settings supplied"},400);
  const assignments=fields.map(k=>k+"=?").join(","),values=fields.map(k=>patch[k]===true?1:patch[k]===false?0:patch[k]);const result=await env.DB.prepare("UPDATE infra_servers SET "+assignments+",updated_at=? WHERE id=?").bind(...values,Date.now(),id).run();if(!Number(result.meta?.changes||0))return out({error:"Server not found"},404);
  const server=await env.DB.prepare("SELECT id,name,enabled,paused,drain,weight FROM infra_servers WHERE id=?").bind(id).first();if(mongoDb)await mongoDb.collection("admin_audit_logs").insertOne({action:"server.policy.updated",targetId:id,details:patch,createdAt:new Date()});return out({server,note:"Server policy saved. New rooms follow it from now on."});
 }
 const infraDeleteMatch=u.pathname.match(/^\/api\/admin\/infrastructure\/servers\/([^/]+)\/data$/);
 if(req.method==="DELETE"&&infraDeleteMatch){
  if(!await admin(req,env,mongoDb))return out({error:"Admin access required"},401);const id=decodeURIComponent(infraDeleteMatch[1]);const server=await env.DB.prepare("SELECT id FROM infra_servers WHERE id=?").bind(id).first();if(!server)return out({error:"Server not found"},404);
  await env.DB.batch([env.DB.prepare("DELETE FROM infra_status_history WHERE server_id=?").bind(id),env.DB.prepare("DELETE FROM infra_status_daily WHERE server_id=?").bind(id),env.DB.prepare("DELETE FROM infra_status_current WHERE server_id=?").bind(id)]);
  if(mongoDb)await mongoDb.collection("admin_audit_logs").insertOne({action:"infrastructure.server_data_cleared",targetId:id,createdAt:new Date()});return out({deleted:true,serverId:id});
 }
 if(req.method==="GET"&&u.pathname==="/api/admin/infrastructure/export"){
  const day=u.searchParams.get("date")||new Date().toISOString().slice(0,10);if(!/^\d{4}-\d{2}-\d{2}$/.test(day)||!Number.isFinite(Date.parse(day+"T00:00:00Z")))return out({error:"Invalid date"},400);
  const r=await env.DB.prepare("SELECT * FROM infra_status_history WHERE checked_at>=? AND checked_at<? ORDER BY checked_at ASC LIMIT 10000").bind(Date.parse(day+"T00:00:00Z"),Date.parse(day+"T00:00:00Z")+DAY).all(),sid=u.searchParams.get("serverId")||"",rows=(r.results||[]).filter(x=>!sid||x.server_id===sid),cols=["server_id","health","http_status","latency_ms","error","timestamp"],cell=x=>'"'+String(x??"").replace(/"/g,'""')+'"',csv=[cols.join(","),...rows.map(x=>[x.server_id,x.health,x.http_status,x.latency_ms,x.error,new Date(x.checked_at).toISOString()].map(cell).join(","))].join("\r\n");
  return new Response("\uFEFF"+csv+"\r\n",{headers:{...H,"content-type":"text/csv; charset=utf-8","content-disposition":'attachment; filename="castdoo-status-'+day+'.csv"'}});
 }
 if(u.pathname.startsWith("/api/"))return out({error:"This API route has not yet been migrated to the Cloudflare Worker.",route:u.pathname,method:req.method},501);
 return out({error:"Route not found"},404);
 }finally{if(mongoClient)await mongoClient.close().catch(()=>{});}
}
export default {
 async fetch(req,env){try{return await route(req,env);}catch(e){console.error("castdoo_admin_worker_error",e?.message||e);return out({error:"Admin API request failed"},500);}},
 async scheduled(_event,env,ctx){ctx.waitUntil((async()=>{await collect(env.DB);await cleanup(env.DB);})());}
};
