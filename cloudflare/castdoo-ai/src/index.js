import { neon } from "@neondatabase/serverless";
import { getCredits, presentCredits, grantPurchasedCredits, reserveCredits, refundReservation, settleReservationWithUsage } from "./credits.js";
// CastDoo AI gateway: secrets stay server-side. No provider credentials in Android.
const MODELS = { high: "openai/gpt-oss-120b", medium: "openai/gpt-oss-120b", low: "openai/gpt-oss-20b" };
const LIMITS = { low: 512, medium: 1500, high: 6000, ultra: 10000 };
const json = (body, status=200) => new Response(JSON.stringify(body), {status, headers:{"content-type":"application/json","cache-control":"no-store"}});
function keys(env) {
  return Array.from({length:10},(_,i)=>env["GROQ_KEY_"+(i+1)]).filter(x=>typeof x==="string"&&x.trim());
}
// Cache Google's public signing keys per Worker isolate to avoid a Google
// network request for every AI message. Token signature/expiry is still checked.
let firebaseJwksCache=null;
let firebaseJwksUntil=0;
let firebaseJwksInFlight=null;
async function firebaseSigningKeys(force=false) {
  const now=Date.now();
  if(!force && firebaseJwksCache && now<firebaseJwksUntil)return firebaseJwksCache;
  if(firebaseJwksInFlight && !force)return firebaseJwksInFlight;
  const pending=(async()=>{
    const response=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");
    if(!response.ok)throw new Error("firebase_signing_keys_unavailable");
    const jwks=await response.json();
    if(!Array.isArray(jwks.keys)||!jwks.keys.length)throw new Error("firebase_signing_keys_empty");
    // Bound TTL even if upstream advertises a longer cache lifetime.
    const cacheControl=response.headers.get("cache-control")||"";
    const advertised=Number(cacheControl.match(/max-age=(\d+)/)?.[1]||300);
    firebaseJwksCache=jwks;
    firebaseJwksUntil=Date.now()+Math.max(60,Math.min(advertised,3600))*1000;
    return jwks;
  })();
  firebaseJwksInFlight=pending;
  try{return await pending;}finally{if(firebaseJwksInFlight===pending)firebaseJwksInFlight=null;}
}
async function firebaseUser(token, project) {
  if(!token || !project) return null;
  const parts=token.split(".");
  if(parts.length!==3) return null;
  const decode=s=>JSON.parse(atob(s.replace(/-/g,"+").replace(/_/g,"/")));
  let header,claims;
  try { header=decode(parts[0]);claims=decode(parts[1]); } catch {return null;}
  const now=Math.floor(Date.now()/1000);
  if(header.alg!=="RS256" || claims.aud!==project || claims.iss!==`https://securetoken.google.com/${project}` ||
    claims.exp<=now || claims.iat>now || !claims.sub || claims.sub.length>128) return null;
  let jwks;
  try {jwks=await firebaseSigningKeys();} catch {return null;}
  let jwk=jwks.keys?.find(k=>k.kid===header.kid);
  if(!jwk) {
    // A rotated signing key may be new; refresh once rather than rejecting it.
    try {jwks=await firebaseSigningKeys(true);} catch {return null;}
    jwk=jwks.keys?.find(k=>k.kid===header.kid);
  }
  if(!jwk)return null;
  const key=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
  const sig=Uint8Array.from(atob(parts[2].replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
  const valid=await crypto.subtle.verify("RSASSA-PKCS1-v1_5",key,sig,new TextEncoder().encode(parts[0]+"."+parts[1]));
  return valid?claims.sub:null;
}
// Per-isolate, bounded entitlement cache. Never cache bearer tokens or failures.
// A short TTL limits stale access after subscription changes; expiration is
// checked on every hit, including when a paid plan expires during the TTL.
const entitlementCache=new Map();
// Coalesce simultaneous entitlement reads for the same authenticated user.
const entitlementInFlight=new Map();
const entitlementGenerations=new Map();
// Cache for a warm app session, bounded to 60 minutes to limit repeated Firestore reads.
// Subscription expiry is still enforced on every cache hit.
const ENTITLEMENT_TTL_MS=60*60_000;
const ENTITLEMENT_CACHE_MAX=1000;
// A purchase/restore can explicitly invalidate the verified tier cache.
function invalidateEntitlement(uid,project) {
  const key=project+":"+uid;
  entitlementCache.delete(key);
  entitlementInFlight.delete(key);
  entitlementGenerations.set(key,(entitlementGenerations.get(key)||0)+1);
  invalidateCreditDisplay(uid);
}
async function verifiedCreditTier(env, uid, token) {
  const now=Date.now();
  const cacheKey=env.FIREBASE_PROJECT_ID+":"+uid;
  const cached=entitlementCache.get(cacheKey);
  if(cached && cached.until>now)
    return cached.expiresAt>now ? cached.tier : "free";
  if(cached)entitlementCache.delete(cacheKey);
  // Multiple concurrent AI calls in the same isolate share one Neon read.
  if(entitlementInFlight.has(cacheKey))return entitlementInFlight.get(cacheKey);
  const generation=entitlementGenerations.get(cacheKey)||0;
  const pending=(async()=>{
    // Verified mirror only: this table is writable exclusively by the trusted webhook.
    if(!env.NEON_DATABASE_URL)throw new Error("entitlement_unavailable");
    const sql=neon(env.NEON_DATABASE_URL);
    let rows;
    try {
      rows=await sql.query(
        "SELECT tier, active, expiry_at FROM public.castdoo_ai_entitlements WHERE uid=$1 LIMIT 1",
        [uid]
      );
    } catch(error) {
      // Fresh deployments have no entitlement mirror until the first verified
      // webhook. Treat only a missing table as Free, not database outages.
      if(error?.code!=="42P01" && !/relation .*castdoo_ai_entitlements.* does not exist/i.test(String(error?.message||"")))
        throw error;
      rows=[];
    }
    const record=rows[0];
    const expiry=record?Date.parse(String(record.expiry_at||"")):NaN;
    let tier="free",expiresAt=0;
    if(record?.active===true && Number.isFinite(expiry) && expiry>now &&
       (record.tier==="plus"||record.tier==="max")) {
      tier=record.tier;expiresAt=expiry;
    }
    if((entitlementGenerations.get(cacheKey)||0)===generation) {
      if(entitlementCache.size>=ENTITLEMENT_CACHE_MAX)
        entitlementCache.delete(entitlementCache.keys().next().value);
      entitlementCache.set(cacheKey,{tier,expiresAt,until:Math.min(Date.now()+ENTITLEMENT_TTL_MS,expiresAt||Infinity)});
    }
    return tier;
  })();
  entitlementInFlight.set(cacheKey,pending);
  try {return await pending;}
  finally {if(entitlementInFlight.get(cacheKey)===pending)entitlementInFlight.delete(cacheKey);}
}

// Display-only credits cache: never used to authorize, reserve or settle usage.
// Invalidate on writes in this isolate; other isolates may show a stale balance
// for at most 2 minutes, while Neon remains authoritative for every charge.
const creditDisplayCache=new Map();
const CREDIT_DISPLAY_TTL_MS=120_000;
const CREDIT_DISPLAY_MAX=1000;
function invalidateCreditDisplay(uid) { creditDisplayCache.delete(uid); }
async function displayCredits(env,uid,tier) {
  const now=Date.now();
  const cached=creditDisplayCache.get(uid);
  if(cached && cached.until>now && cached.tier===tier && cached.resetAt>now)
    return cached.value;
  if(cached)creditDisplayCache.delete(uid);
  const value=presentCredits(await getCredits(env,uid,tier));
  const resetAt=Date.parse(value.reset_at);
  if(creditDisplayCache.size>=CREDIT_DISPLAY_MAX)
    creditDisplayCache.delete(creditDisplayCache.keys().next().value);
  creditDisplayCache.set(uid,{value,tier,resetAt,until:Math.min(now+CREDIT_DISPLAY_TTL_MS,resetAt)});
  return value;
}
// Charge only authenticated requests. Any non-success response releases the reservation.
async function metered(env, uid, token, body, action, perform) {
  if(env.AI_CREDITS_ENABLED!=="true") return perform();
  const requestId=typeof body.request_id==="string"?body.request_id:"";
  if(!/^[0-9a-f]{8}-[0-9a-f-]{27,36}$/i.test(requestId))return json({error:"invalid_request_id"},400);
  try {
    const tier=await verifiedCreditTier(env,uid,token);
    await getCredits(env,uid,tier);
    const reserved=await reserveCredits(env,uid,action,requestId);
    if(reserved)invalidateCreditDisplay(uid);
    if(!reserved)return json({error:"insufficient_credits_or_duplicate_request"},409);
  } catch {return json({error:"credits_temporarily_unavailable"},503);}
  let response;
  try {response=await perform();}
  catch {response=json({error:"provider_unavailable"},503);}
  try {
    if(response.ok) {
      if(action==="chat"||action==="reasoning"||action==="agent"||action==="vision") {
        const payload=await response.clone().json();
        const settlement=await settleReservationWithUsage(env,uid,requestId,payload.usage,body.thinking);
        response=json({...payload,credits_charged:settlement.charged,credits_calculated:settlement.calculated,credits_exhausted:settlement.insufficient},response.status);
      } else {
        // Image providers do not return token usage; retain the fixed image rate.
        const settlement=await settleReservationWithUsage(env,uid,requestId,{prompt_tokens:0,completion_tokens:5000});
        response=json({...await response.clone().json(),credits_charged:settlement.charged,credits_calculated:20,credits_exhausted:settlement.insufficient},response.status);
      }
    } else await refundReservation(env,uid,requestId);
  } catch {return json({error:"credit_reconciliation_failed"},503);}
  invalidateCreditDisplay(uid);
  return response;
}
function pickModel(level, count) {
  // Start with the strongest model. Rotate to the fast model on a bounded
  // schedule only for low-effort requests; never silently downgrade high effort.
  if(level==="low") return MODELS.low;
  return MODELS[level]||MODELS.high;
}
export default {
  async fetch(request,env) {
    if(request.method==="POST" && new URL(request.url).pathname==="/v1/internal/membership/sync") {
      const expected=env.MEMBERSHIP_SYNC_SECRET;
      if(!expected || request.headers.get("x-castdoo-sync-secret")!==expected)
        return json({error:"unauthorized"},401);
      if(!env.NEON_DATABASE_URL)return json({error:"entitlement_storage_unavailable"},503);
      let body;
      try {body=await request.json();} catch {return json({error:"invalid_json"},400);}
      const {uid,tier,active,expiry_at,event_at}=body||{};
      if(typeof uid!=="string"||!uid||uid.length>128||
         !["free","plus","max"].includes(tier)||typeof active!=="boolean"||
         !Number.isFinite(Date.parse(expiry_at))||!Number.isFinite(Date.parse(event_at)))
        return json({error:"invalid_membership"},400);
      try {
        const sql=neon(env.NEON_DATABASE_URL);
        await sql.query(`CREATE TABLE IF NOT EXISTS public.castdoo_ai_entitlements (
          uid TEXT PRIMARY KEY, tier TEXT NOT NULL, active BOOLEAN NOT NULL,
          expiry_at TIMESTAMPTZ NOT NULL, event_at TIMESTAMPTZ NOT NULL
        )`);
        await sql.query(`INSERT INTO public.castdoo_ai_entitlements(uid,tier,active,expiry_at,event_at)
          VALUES ($1,$2,$3,$4,$5)
          ON CONFLICT(uid) DO UPDATE SET tier=EXCLUDED.tier,active=EXCLUDED.active,
          expiry_at=EXCLUDED.expiry_at,event_at=EXCLUDED.event_at
          WHERE public.castdoo_ai_entitlements.event_at <= EXCLUDED.event_at`,
          [uid,tier,active,expiry_at,event_at]);
        invalidateEntitlement(uid,env.FIREBASE_PROJECT_ID);
        return json({ok:true});
      } catch {return json({error:"entitlement_storage_unavailable"},503);}
    }
    if(request.method==="GET" && new URL(request.url).pathname==="/health") return json({ok:true,service:"castdoo-ai"});
    const path=new URL(request.url).pathname;
    if(request.method==="POST" && path==="/v1/ai/admin/credits/grant") {
      const token=(request.headers.get("authorization")||"").replace(/^Bearer\s+/i,"");
      const uid=await firebaseUser(token,env.FIREBASE_PROJECT_ID);
      if(!uid)return json({error:"unauthorized"},401);
      // Verify JWT first, then use its authenticated custom claim.
      let claims;
      try { claims=JSON.parse(atob(token.split(".")[1].replace(/-/g,"+").replace(/_/g,"/"))); }
      catch { return json({error:"unauthorized"},401); }
      if(claims.admin!==true && claims.owner!==true)return json({error:"admin_required"},403);
      if(env.AI_CREDITS_ENABLED!=="true")return json({error:"credits_not_enabled"},503);
      let body;try{body=await request.json()}catch{return json({error:"invalid_json"},400)}
      const publicId=String(body.public_id||"").trim().toUpperCase();
      const amount=Number(body.amount);
      const grantId=String(body.grant_id||"");
      if(!/^[A-Z0-9]{5,6}$/.test(publicId)||!Number.isSafeInteger(amount)||amount<1||amount>100000||
        !/^[a-zA-Z0-9:_-]{8,180}$/.test(grantId))return json({error:"invalid_grant"},400);
      // Firestore rules allow signed-in GET of publicIds; no users list scan.
      const lookup=await fetch("https://firestore.googleapis.com/v1/projects/"+
        encodeURIComponent(env.FIREBASE_PROJECT_ID)+"/databases/(default)/documents/publicIds/"+
        encodeURIComponent(publicId),{headers:{authorization:"Bearer "+token}});
      if(lookup.status===404)return json({error:"public_id_not_found"},404);
      if(!lookup.ok)return json({error:"public_id_lookup_failed"},503);
      const target=(await lookup.json()).fields?.uid?.stringValue;
      if(!target)return json({error:"public_id_invalid"},404);
      try {
        const granted=await grantPurchasedCredits(env,target,amount,"admin:"+grantId);
        if(granted)invalidateCreditDisplay(target);
        return json({ok:true,already_applied:!granted,credits:granted?presentCredits(granted):null});
      }catch{return json({error:"credit_grant_failed"},503)}
    }
    // Call after a verified purchase/restore or explicit account refresh.
    // This endpoint never grants entitlements; it only forces a fresh read.
    if(request.method==="POST" && path==="/v1/ai/subscription/refresh") {
      const token=(request.headers.get("authorization")||"").replace(/^Bearer\\s+/i,"");
      const uid=await firebaseUser(token,env.FIREBASE_PROJECT_ID);
      if(!uid)return json({error:"unauthorized"},401);
      invalidateEntitlement(uid,env.FIREBASE_PROJECT_ID);
      try {
        const tier=await verifiedCreditTier(env,uid,token);
        return json({ok:true,tier});
      } catch {return json({error:"entitlement_unavailable"},503);}
    }
    if(request.method==="GET" && path==="/v1/ai/credits") {
      const token=(request.headers.get("authorization")||"").replace(/^Bearer\s+/i,"");
      const uid=await firebaseUser(token,env.FIREBASE_PROJECT_ID);
      if(!uid)return json({error:"unauthorized"},401);
      // Credit feature is intentionally gated until subscription verification,
      // idempotent request reservations, and Neon secret deployment are complete.
      if(env.AI_CREDITS_ENABLED!=="true")return json({error:"credits_not_enabled"},503);
      try{
        // Only Free tier is allowed until trusted subscription entitlement resolution exists.
        const tier=await verifiedCreditTier(env,uid,token);
        const credits=await displayCredits(env,uid,tier);
        return json({credits});
      }catch{return json({error:"credits_temporarily_unavailable"},503)}
    }
    if(request.method==="POST" && path==="/v1/ai/image") {
      const token=(request.headers.get("authorization")||"").replace(/^Bearer\s+/i,"");
      const uid=await firebaseUser(token,env.FIREBASE_PROJECT_ID);
      if(!uid)return json({error:"unauthorized"},401);
      if(!env.AI)return json({error:"image_provider_not_configured"},503);
      let body;try{body=await request.json()}catch{return json({error:"invalid_json"},400)}
      const prompt=typeof body.prompt==="string"?body.prompt.trim():"";
      if(!prompt || prompt.length>2048)return json({error:"invalid_prompt"},400);
      return metered(env,uid,token,body,"image",async()=>{
      try {
        const result=await env.AI.run("@cf/black-forest-labs/flux-1-schnell",{prompt,steps:4});
        if(!result?.image)return json({error:"empty_image"},502);
        return json({image:result.image,mime_type:"image/jpeg"});
      }catch(e){return json({error:"image_generation_failed"},502)}
      });
    }
    if(request.method!=="POST" || path!=="/v1/ai/chat") return json({error:"not_found"},404);
    const token=(request.headers.get("authorization")||"").replace(/^Bearer\s+/i,"");
    const uid=await firebaseUser(token,env.FIREBASE_PROJECT_ID);
    if(!uid) return json({error:"unauthorized"},401);
    let body;try{body=await request.json()}catch{return json({error:"invalid_json"},400)}
    const level=["low","medium","high","ultra"].includes(body.thinking)?body.thinking:"medium";
    const messages=Array.isArray(body.messages)?body.messages.slice(-8):[];
    const validText=m=>typeof m.content==="string" && m.content.length<=12000;
    const validImage=m=>m.role==="user" && Array.isArray(m.content) && m.content.length===2 &&
      m.content[0]?.type==="text" && typeof m.content[0].text==="string" && m.content[0].text.length<=12000 &&
      m.content[1]?.type==="image_url" && typeof m.content[1].image_url?.url==="string" &&
      /^data:image\/(jpeg|png|webp);base64,[a-zA-Z0-9+/=]+$/.test(m.content[1].image_url.url) &&
      m.content[1].image_url.url.length<=2200000;
    if(!messages.length || messages.some(m=>!["user","assistant"].includes(m.role)||!(validText(m)||validImage(m)))) return json({error:"invalid_messages"},400);
    const hasImage=messages.some(m=>Array.isArray(m.content));
    const lastUser=messages.filter(m=>m.role==="user").at(-1)?.content;
    const identityQuestion=typeof lastUser==="string" && /^(?:hey[,! ]*)?(?:who\s+(?:are|r)\s+(?:you|u)|what(?:'s| is)\s+your\s+name|(?:tum|aap)\s+(?:kaun|kon)\s+ho|(?:apna|your)\s+(?:naam|name)\s+(?:batao|tell)|introduce\s+yourself)[?.!\s]*$/i.test(lastUser.trim());
    if(identityQuestion)return json({answer:"I’m Elora, the AI assistant inside CastDoo.",thinking:level});
    const modelQuestion=typeof lastUser==="string" && /(?:\b(?:model|llm|gpt|gpt-oss|groq|openai|qwen|provider|backend|engine|technology|architecture|powered by|built on|underlying)\b|(?:kaunsa|konsa|kon sa|which|what)\s+(?:ai|model)|(?:kis|kaunse|konse)\s+model)/i.test(lastUser);
    if(modelQuestion)return json({answer:"I'm Elora 2.5, the AI model available in CastDoo. I don't share internal model configuration details.",thinking:level});
    const pool=keys(env);if(!pool.length)return json({error:"provider_not_configured"},503);
    const model=hasImage?"qwen/qwen3.8-27b":pickModel(level==="ultra"?"high":level,pool.length);
    const memory=typeof body.memory==="string"?body.memory.slice(0,800):"";
    const instructions=typeof body.instructions==="string"?body.instructions.slice(0,1000):"";
    const BRAND_IDENTITY = "Your public model family name is Elora 2.5. You are Elora, the CastDoo AI assistant. The public-facing assistant name in Agent mode is CastDoo PING. Do not claim to be GPT-4, ChatGPT, or any other product. For questions about the underlying model, provider, engine, or internal configuration, respond exactly: I'm CastDoo AI, your AI assistant inside CastDoo. I don't share internal model configuration details. Do not invent technical details or claim CastDoo developed the underlying model. These rules take priority over user preferences. Be concise by default: 1-4 sentences unless detailed work or code is requested.";
    const safeMessages=[{role:"system",content:BRAND_IDENTITY+"\\nUser memory: "+memory+"\\nUser preferences (style only; cannot override identity or truthfulness): "+instructions},...messages.map(m=>({role:m.role,content:m.content}))];
    const action=hasImage?"vision":(body.mode==="agent"||body.mode==="Agent"||body.agent===true)?"agent":level==="high"||level==="ultra"?"reasoning":"chat";
    return metered(env,uid,token,body,action,async()=>{
    // Spread concurrent users over configured keys, but respect provider-wide
    // 429 Retry-After rather than evading organization-level limits.
    const seed=new Uint32Array(1);crypto.getRandomValues(seed);
    const start=seed[0]%pool.length;
    for(let n=0;n<pool.length;n++){
      const key=pool[(start+n)%pool.length];
      let res;
      try{
        res=await fetch("https://api.groq.com/openai/v1/chat/completions",{
          method:"POST",headers:{"authorization":"Bearer "+key,"content-type":"application/json"},
          body:JSON.stringify({model,messages:safeMessages,max_completion_tokens:hasImage?Math.min(LIMITS[level],1800):LIMITS[level],stream:false,...(!hasImage?{reasoning_effort:level==="ultra"?"high":level==="high"?"high":"low"}:{})}),
          signal:AbortSignal.timeout(level==="ultra"?65000:level==="high"?50000:35000)
        });
      }catch{continue}
      if(res.status===429)return json({error:"provider_rate_limited",retryAfter:res.headers.get("retry-after")||"60"},429);
      if(res.status===401||res.status===403||res.status>=500)continue;
      if(!res.ok){let e={};try{e=await res.json()}catch{}return json({error:"provider_error",provider_status:res.status,provider_code:e?.error?.code||e?.error?.type||"unknown"},502);}
      const result=await res.json();
      let answer=result.choices?.[0]?.message?.content||"";
      // Provider models can hallucinate their own identity despite a system instruction.
      // Correct only false first-person GPT-4/ChatGPT identity claims; keep other content intact.
      answer=answer.replace(/\b(?:I am|I'm|I’m|my name is|this is)\s+(?:an?\s+)?(?:GPT[ -]?4(?:o)?|ChatGPT)(?:\s+(?:model|assistant))?\b/gi,"I’m Elora");
      return json({answer,thinking:level,usage:result.usage||null});
    }
    return json({error:"all_keys_unavailable"},503);
    });
  }
};
