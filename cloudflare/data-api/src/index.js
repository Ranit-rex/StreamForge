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
const FIREBASE_PROJECT_ID="castdoo",PLAY_PACKAGE_NAME="com.castdoo.app",PLAY_PRODUCT_ID="castdoo_plus";
const PLAY_BASE_PLANS=new Set(["monthly","quarterly","half-yearly","yearly"]),FIREBASE_ISSUER="https://securetoken.google.com/"+FIREBASE_PROJECT_ID;
let firebaseJwksCache=null;
async function decodeBase64Url(v){const p=v.replace(/-/g,"+").replace(/_/g,"/")+"=".repeat((4-v.length%4)%4),b=atob(p);return Uint8Array.from(b,c=>c.charCodeAt(0));}
function base64UrlBytes(a){let b="";for(const x of a)b+=String.fromCharCode(x);return btoa(b).replace(/=/g,"").replace(/\+/g,"-").replace(/\//g,"_");}
function base64UrlText(v){return base64UrlBytes(new TextEncoder().encode(v));}
async function verifyFirebaseIdToken(token){
 const p=token.split(".");if(p.length!==3)throw new Error("INVALID_FIREBASE_TOKEN");
 const h=JSON.parse(new TextDecoder().decode(await decodeBase64Url(p[0]))),c=JSON.parse(new TextDecoder().decode(await decodeBase64Url(p[1]))),now=Math.floor(Date.now()/1000);
 if(h.alg!=="RS256"||!h.kid||c.aud!==FIREBASE_PROJECT_ID||c.iss!==FIREBASE_ISSUER||typeof c.sub!=="string"||!c.sub||c.sub.length>128||!Number.isFinite(c.exp)||c.exp<=now||!Number.isFinite(c.iat)||c.iat>now+300)throw new Error("INVALID_FIREBASE_TOKEN");
 if(!firebaseJwksCache||firebaseJwksCache.until<now){const r=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");if(!r.ok)throw new Error("FIREBASE_CERTS_UNAVAILABLE");const d=await r.json();firebaseJwksCache={keys:d.keys||[],until:now+1800};}
 const jwk=firebaseJwksCache.keys.find(x=>x.kid===h.kid);if(!jwk){firebaseJwksCache=null;throw new Error("FIREBASE_SIGNING_KEY_UNKNOWN");}
 const key=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
 if(!await crypto.subtle.verify("RSASSA-PKCS1-v1_5",key,await decodeBase64Url(p[2]),new TextEncoder().encode(p[0]+"."+p[1])))throw new Error("INVALID_FIREBASE_TOKEN");return c;
}
async function googleAccessToken(env,scope){
 if(!env.FIREBASE_SERVICE_ACCOUNT_JSON)throw new Error("SERVICE_ACCOUNT_SECRET_MISSING");
 const sa=JSON.parse(env.FIREBASE_SERVICE_ACCOUNT_JSON);if(!sa.client_email||!sa.private_key)throw new Error("SERVICE_ACCOUNT_SECRET_INVALID");
 console.log(JSON.stringify({event:"firebase_service_account_identity",service_account_project_id:String(sa.project_id||"missing"),service_account_client_email:String(sa.client_email||"missing"),target_firebase_project_id:FIREBASE_PROJECT_ID,scope}));
 const now=Math.floor(Date.now()/1000),h=base64UrlText(JSON.stringify({alg:"RS256",typ:"JWT"})),c=base64UrlText(JSON.stringify({iss:sa.client_email,scope,aud:"https://oauth2.googleapis.com/token",iat:now,exp:now+3600})),u=h+"."+c;
 const pem=sa.private_key.replace(/-----BEGIN PRIVATE KEY-----|-----END PRIVATE KEY-----|\s/g,""),der=Uint8Array.from(atob(pem),x=>x.charCodeAt(0));
 const key=await crypto.subtle.importKey("pkcs8",der,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["sign"]),sig=await crypto.subtle.sign("RSASSA-PKCS1-v1_5",key,new TextEncoder().encode(u));
 const r=await fetch("https://oauth2.googleapis.com/token",{method:"POST",headers:{"content-type":"application/x-www-form-urlencoded"},body:new URLSearchParams({grant_type:"urn:ietf:params:oauth:grant-type:jwt-bearer",assertion:u+"."+base64UrlBytes(new Uint8Array(sig))})}),d=await r.json().catch(()=>({}));
 if(!r.ok||!d.access_token)throw new Error("GOOGLE_OAUTH_FAILED");return d.access_token;
}
async function firestoreGet(a,col,id){const r=await fetch("https://firestore.googleapis.com/v1/projects/"+FIREBASE_PROJECT_ID+"/databases/(default)/documents/"+col+"/"+encodeURIComponent(id),{headers:{authorization:"Bearer "+a}});if(r.status===404)return null;if(!r.ok){let status="UNKNOWN";try{const body=await r.json();status=String(body?.error?.status||body?.error?.code||"UNKNOWN").replace(/[^A-Z0-9_]/gi,"").slice(0,40)||"UNKNOWN";}catch{}throw new Error("FIRESTORE_READ_FAILED_"+r.status+"_"+status);}return r.json();}
const fsString=v=>({stringValue:String(v??"")}),fsBool=v=>({booleanValue:!!v}),fsTimestamp=v=>({timestampValue:new Date(v).toISOString()});
function fsReadString(d,k){return d?.fields?.[k]?.stringValue??"";}
function fsReadTime(d,k){const v=d?.fields?.[k]?.timestampValue,n=v?Date.parse(v):0;return Number.isFinite(n)?n:0;}
function fsWrite(col,id,fields,old){return{update:{name:"projects/"+FIREBASE_PROJECT_ID+"/databases/(default)/documents/"+col+"/"+id,fields},currentDocument:old?.updateTime?{updateTime:old.updateTime}:{exists:false}};}
async function firestoreCommit(a,writes){const r=await fetch("https://firestore.googleapis.com/v1/projects/"+FIREBASE_PROJECT_ID+"/databases/(default)/documents:commit",{method:"POST",headers:{authorization:"Bearer "+a,"content-type":"application/json"},body:JSON.stringify({writes})});if(!r.ok)throw new Error("FIRESTORE_WRITE_FAILED");return r.json();}

function bearer(request){const value=request.headers.get("authorization")||"";const match=value.match(/^Bearer\s+(.+)$/i);return match?match[1].trim():"";}
const RC_PRODUCTS=new Set(["castdoo_plus:monthly","castdoo_plus:quarterly","castdoo_plus:half-yearly","castdoo_plus:yearly"]);
function fsReadBool(d,k){return d?.fields?.[k]?.booleanValue===true;}
function fsReadInt(d,k){const v=d?.fields?.[k]?.integerValue;const n=Number(v);return Number.isFinite(n)?n:0;}
function fsNullableTimestamp(ms){return Number.isFinite(ms)&&ms>0?{timestampValue:new Date(ms).toISOString()}:{nullValue:null};}
async function constantTimeTextEqual(a,b){
 const enc=new TextEncoder();
 const [ha,hb]=await Promise.all([crypto.subtle.digest("SHA-256",enc.encode(a)),crypto.subtle.digest("SHA-256",enc.encode(b))]);
 const aa=new Uint8Array(ha),bb=new Uint8Array(hb);let diff=0;for(let i=0;i<aa.length;i++)diff|=aa[i]^bb[i];return diff===0;
}
async function handleRevenueCatWebhook(request,env){
 if(request.method!=="POST")return json({error:"METHOD_NOT_ALLOWED"},405);
 const expected=env.REVENUECAT_WEBHOOK_AUTHORIZATION;
 if(!expected)return json({error:"WEBHOOK_NOT_CONFIGURED"},503);
 const provided=request.headers.get("authorization")||"";
 if(!provided||!await constantTimeTextEqual(provided,expected))return json({error:"UNAUTHORIZED"},401);
 const raw=await request.text();if(new TextEncoder().encode(raw).byteLength>65536)return json({error:"PAYLOAD_TOO_LARGE"},413);
 let payload;try{payload=JSON.parse(raw);}catch{return json({error:"INVALID_JSON"},400);}
 const event=payload?.event||payload;
 const eventId=String(event?.id||"").trim(),type=String(event?.type||"").toLowerCase();
 const uid=String(event?.app_user_id||"").trim(),productId=String(event?.product_id||"").trim();
 const appId=String(event?.app_id||payload?.app_id||"").trim();
 const timestampMs=Number(event?.event_timestamp_ms);
 const purchaseMs=event?.purchased_at_ms==null?timestampMs:Number(event.purchased_at_ms);
 const expiryMs=event?.expiration_at_ms==null?0:Number(event.expiration_at_ms);
 const entitlementIds=Array.isArray(event?.entitlement_ids)?event.entitlement_ids.map(String):[];
 if(!eventId||eventId.length>256||!Number.isFinite(timestampMs)||timestampMs<=0)return json({error:"INVALID_EVENT"},400);
 if(appId!=="app2270aa97b4")return json({ok:true,ignored:"APP_MISMATCH"});
 if(!uid||uid.length>128||uid.startsWith("$RCAnonymousID")||uid.includes(":"))return json({ok:true,ignored:"NON_FIREBASE_APP_USER"});
 if(!RC_PRODUCTS.has(productId)||!entitlementIds.includes("castdoo_plus"))return json({ok:true,ignored:"UNRELATED_PRODUCT_OR_ENTITLEMENT"});
 const accepted=new Set(["initial_purchase","renewal","product_change","cancellation","billing_issue","non_renewing_purchase","uncancellation","subscription_paused","expiration","subscription_extended","refund_reversed","purchase_redeemed"]);
 if(!accepted.has(type))return json({ok:true,ignored:"UNSUPPORTED_EVENT_TYPE"});
 const eventHash=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(eventId)))).map(x=>x.toString(16).padStart(2,"0")).join("");
 const archiveKey="revenuecat-retry/"+eventHash+".json";
 const now=new Date().toISOString();
 try{
  // Keep a private copy so failed deliveries can be replayed without another purchase.
  await env.ARCHIVES.put(archiveKey,raw,{httpMetadata:{contentType:"application/json",cacheControl:"private, no-store"},customMetadata:{kind:"revenuecat-webhook-retry",event_hash:eventHash,received_at:now}});

  const access=await googleAccessToken(env,"https://www.googleapis.com/auth/datastore");
  const [seen,old]=await Promise.all([firestoreGet(access,"revenuecatWebhookEvents",eventHash),firestoreGet(access,"userSubscriptions",uid)]);
  if(seen)return json({ok:true,duplicate:true});
  const previousTimestamp=fsReadInt(old,"revenueCatEventTimestampMs");
  const writes=[fsWrite("revenuecatWebhookEvents",eventHash,{eventId:fsString(eventId),eventType:fsString(type),uid:fsString(uid),eventTimestampMs:{integerValue:String(Math.trunc(timestampMs))},processedAt:fsTimestamp(now)},null)];
  if(timestampMs>=previousTimestamp){
   const expiryValid=Number.isFinite(expiryMs)&&expiryMs>Date.now();
   const active=expiryValid&&!["expiration","subscription_paused"].includes(type);
   let autoRenew=fsReadBool(old,"autoRenewEnabled");
   if(["initial_purchase","renewal","product_change","uncancellation","subscription_extended","refund_reversed","purchase_redeemed"].includes(type))autoRenew=true;
   if(type==="cancellation"||type==="expiration"||type==="subscription_paused")autoRenew=false;
   const basePlanId=productId.split(":")[1]||"";
   const fields={
    tier:fsString(active?"plus":"free"),
    active:fsBool(active),
    productId:fsString(productId),
    basePlanId:fsString(basePlanId),
    subscriptionState:fsString(type.toUpperCase()),
    provider:fsString("revenuecat"),
    source:fsString("revenuecat"),
    purchaseDate:fsNullableTimestamp(purchaseMs),
    expiryTime:fsNullableTimestamp(expiryMs),
    autoRenewEnabled:fsBool(autoRenew),
    revenueCatEventId:fsString(eventId),
    revenueCatEventTimestampMs:{integerValue:String(Math.trunc(timestampMs))},
    verifiedAt:fsTimestamp(now)
   };
   const update={name:"projects/"+FIREBASE_PROJECT_ID+"/databases/(default)/documents/userSubscriptions/"+uid,fields};
   const subscriptionWrite={update,updateMask:{fieldPaths:Object.keys(fields)},...(old?.updateTime?{currentDocument:{updateTime:old.updateTime}}:{currentDocument:{exists:false}})};
   writes.push(subscriptionWrite);
  }
  await firestoreCommit(access,writes);
  return json({ok:true,processed:true,stale:timestampMs<previousTimestamp});
 }catch(error){
  const code=error instanceof Error?error.message:"REVENUECAT_WEBHOOK_FAILED";
  if(code==="FIRESTORE_WRITE_FAILED"){
   try{const access=await googleAccessToken(env,"https://www.googleapis.com/auth/datastore");if(await firestoreGet(access,"revenuecatWebhookEvents",eventHash))return json({ok:true,duplicate:true});}catch{}
  }
  console.error(JSON.stringify({event:"revenuecat_webhook_failed",event_id_hash:eventHash,error:code}));
  return json({error:"WEBHOOK_PROCESSING_FAILED"},500);
 }
}

async function handleSubscriptionVerify(request,env){
 if(request.method!=="POST")return json({error:"METHOD_NOT_ALLOWED"},405);const auth=bearer(request);if(!auth)return json({error:"AUTH_REQUIRED"},401);
 let body;try{body=await request.json();}catch{return json({error:"INVALID_JSON"},400);}
 const purchaseToken=typeof body.purchaseToken==="string"?body.purchaseToken:"",productId=typeof body.productId==="string"?body.productId:"";
 if(purchaseToken.length<20||purchaseToken.length>4096||productId!==PLAY_PRODUCT_ID)return json({error:"INVALID_PURCHASE_REQUEST"},400);
 try{
  const id=await verifyFirebaseIdToken(auth),uid=id.sub;
  const [playAccess,dbAccess]=await Promise.all([googleAccessToken(env,"https://www.googleapis.com/auth/androidpublisher"),googleAccessToken(env,"https://www.googleapis.com/auth/datastore")]);
  const url="https://androidpublisher.googleapis.com/androidpublisher/v3/applications/"+PLAY_PACKAGE_NAME+"/purchases/subscriptionsv2/tokens/"+encodeURIComponent(purchaseToken),pr=await fetch(url,{headers:{authorization:"Bearer "+playAccess}}),purchase=await pr.json().catch(()=>({}));
  if(!pr.ok)return json({error:pr.status===403?"PLAY_API_PERMISSION_REQUIRED":"PLAY_PURCHASE_NOT_VERIFIED"},pr.status===404?404:pr.status===403?502:400);
  const line=(purchase.lineItems||[]).find(x=>x.productId===PLAY_PRODUCT_ID),basePlanId=line?.offerDetails?.basePlanId||"";
  if(!line||!PLAY_BASE_PLANS.has(basePlanId))return json({error:"PRODUCT_OR_BASE_PLAN_MISMATCH"},400);
  const state=String(purchase.subscriptionState||""),expiryTime=line.expiryTime||"",expiry=Date.parse(expiryTime);
  const active=new Set(["SUBSCRIPTION_STATE_ACTIVE","SUBSCRIPTION_STATE_IN_GRACE_PERIOD","SUBSCRIPTION_STATE_CANCELED","ACTIVE","IN_GRACE_PERIOD","CANCELED"]).has(state)&&Number.isFinite(expiry)&&expiry>Date.now();
  const uidHash=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(uid)))).map(x=>x.toString(16).padStart(2,"0")).join("");
  const external=purchase.externalAccountIdentifiers?.obfuscatedExternalAccountId||"";if(external&&external!==uidHash)return json({error:"ACCOUNT_BINDING_MISMATCH"},403);
  const tokenHash=Array.from(new Uint8Array(await crypto.subtle.digest("SHA-256",new TextEncoder().encode(purchaseToken)))).map(x=>x.toString(16).padStart(2,"0")).join("");
  const [tokenDoc,entitlementDoc]=await Promise.all([firestoreGet(dbAccess,"playSubscriptionPurchases",tokenHash),firestoreGet(dbAccess,"userSubscriptions",uid)]);
  const oldUid=fsReadString(tokenDoc,"uid");if(oldUid&&oldUid!==uid)return json({error:"PURCHASE_ALREADY_LINKED"},403);
  const now=new Date().toISOString(),purchaseDate=purchase.startTime||now,autoRenew=line.autoRenewingPlan?.autoRenewEnabled===true,order=purchase.latestOrderId||"",ackState=purchase.acknowledgementState||"";
  const writes=[fsWrite("playSubscriptionPurchases",tokenHash,{uid:fsString(uid),productId:fsString(PLAY_PRODUCT_ID),basePlanId:fsString(basePlanId),subscriptionState:fsString(state),purchaseDate:fsTimestamp(purchaseDate),expiryTime:fsTimestamp(expiryTime),autoRenewEnabled:fsBool(autoRenew),latestSuccessfulOrderId:fsString(order),acknowledgementState:fsString(ackState),updatedAt:fsTimestamp(now)},tokenDoc)];
  if(fsReadTime(entitlementDoc,"expiryTime")<=expiry||fsReadString(entitlementDoc,"purchaseTokenHash")===tokenHash)writes.push(fsWrite("userSubscriptions",uid,{tier:fsString(active?"plus":"free"),active:fsBool(active),productId:fsString(PLAY_PRODUCT_ID),basePlanId:fsString(basePlanId),subscriptionState:fsString(state),purchaseDate:fsTimestamp(purchaseDate),expiryTime:fsTimestamp(expiryTime),autoRenewEnabled:fsBool(autoRenew),latestSuccessfulOrderId:fsString(order),purchaseTokenHash:fsString(tokenHash),verifiedAt:fsTimestamp(now)},entitlementDoc));
  await firestoreCommit(dbAccess,writes);
  let acknowledgementPending=ackState==="ACKNOWLEDGEMENT_STATE_PENDING";
  if(acknowledgementPending){const ackUrl="https://androidpublisher.googleapis.com/androidpublisher/v3/applications/"+PLAY_PACKAGE_NAME+"/purchases/subscriptions/"+PLAY_PRODUCT_ID+"/tokens/"+encodeURIComponent(purchaseToken)+":acknowledge",ack=await fetch(ackUrl,{method:"POST",headers:{authorization:"Bearer "+playAccess,"content-type":"application/json"},body:"{}"});acknowledgementPending=!ack.ok;}
  return json({verified:true,active,tier:active?"plus":"free",basePlanId,purchaseDate,expiryTime,autoRenewEnabled:autoRenew,subscriptionState:state,acknowledgementPending});
 }catch(e){const code=e instanceof Error?e.message:"SUBSCRIPTION_VERIFICATION_FAILED",status=code==="INVALID_FIREBASE_TOKEN"||code==="FIREBASE_SIGNING_KEY_UNKNOWN"?401:code==="SERVICE_ACCOUNT_SECRET_MISSING"||code==="SERVICE_ACCOUNT_SECRET_INVALID"?503:code==="GOOGLE_OAUTH_FAILED"||code==="FIRESTORE_READ_FAILED"||code==="FIRESTORE_WRITE_FAILED"?502:500;console.error(JSON.stringify({event:"subscription_verification_failed",code}));return json({error:code},status);}
}

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (url.pathname === "/v1/revenuecat/webhook") return handleRevenueCatWebhook(request, env);
    const replayMatch=url.pathname.match(/^\\/internal\\/revenuecat\\/replay\\/([a-f0-9]{64})$/);
    if(replayMatch){
      if(request.method!=="POST")return json({error:"METHOD_NOT_ALLOWED"},405);
      const expected=env.REVENUECAT_WEBHOOK_AUTHORIZATION,provided=request.headers.get("authorization")||"";
      if(!expected||!provided||!await constantTimeTextEqual(provided,expected))return json({error:"UNAUTHORIZED"},401);
      const key="revenuecat-retry/"+replayMatch[1]+".json",stored=await env.ARCHIVES.get(key);
      if(!stored)return json({error:"RETRY_EVENT_NOT_FOUND",hint:"This event was not archived; retrieve it from RevenueCat delivery history."},404);
      const raw=await stored.text();
      return handleRevenueCatWebhook(new Request("https://internal/v1/revenuecat/webhook",{method:"POST",headers:{authorization:provided,"content-type":"application/json"},body:raw}),env);
    }
    if (url.pathname === "/v1/subscriptions/verify") return handleSubscriptionVerify(request, env);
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
