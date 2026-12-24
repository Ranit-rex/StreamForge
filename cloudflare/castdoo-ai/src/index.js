// CastDoo AI gateway: secrets stay server-side. No provider credentials in Android.
const MODELS = { high: "openai/gpt-oss-120b", medium: "openai/gpt-oss-120b", low: "openai/gpt-oss-20b" };
const LIMITS = { low: 512, medium: 1536, high: 3072 };
const json = (body, status=200) => new Response(JSON.stringify(body), {status, headers:{"content-type":"application/json","cache-control":"no-store"}});
function keys(env) {
  return Array.from({length:10},(_,i)=>env["GROQ_KEY_"+(i+1)]).filter(x=>typeof x==="string"&&x.trim());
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
  const response=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");
  if(!response.ok) return null;
  const jwks=await response.json();
  const jwk=jwks.keys?.find(k=>k.kid===header.kid);
  if(!jwk) return null;
  const key=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
  const sig=Uint8Array.from(atob(parts[2].replace(/-/g,"+").replace(/_/g,"/")),c=>c.charCodeAt(0));
  const valid=await crypto.subtle.verify("RSASSA-PKCS1-v1_5",key,sig,new TextEncoder().encode(parts[0]+"."+parts[1]));
  return valid?claims.sub:null;
}
function pickModel(level, count) {
  // Start with the strongest model. Rotate to the fast model on a bounded
  // schedule only for low-effort requests; never silently downgrade high effort.
  if(level==="low" && Math.floor(Date.now()/600000)%3===2 && count>0) return MODELS.low;
  return MODELS[level]||MODELS.high;
}
export default {
  async fetch(request,env) {
    if(request.method==="GET" && new URL(request.url).pathname==="/health") return json({ok:true,service:"castdoo-ai"});
    if(request.method!=="POST" || new URL(request.url).pathname!=="/v1/ai/chat") return json({error:"not_found"},404);
    const uid=await firebaseUser((request.headers.get("authorization")||"").replace(/^Bearer\s+/i,""),env.FIREBASE_PROJECT_ID);
    if(!uid) return json({error:"unauthorized"},401);
    let body;try{body=await request.json()}catch{return json({error:"invalid_json"},400)}
    const level=["low","medium","high"].includes(body.thinking)?body.thinking:"medium";
    const messages=Array.isArray(body.messages)?body.messages.slice(-20):[];
    const validText=m=>typeof m.content==="string" && m.content.length<=12000;
    const validImage=m=>m.role==="user" && Array.isArray(m.content) && m.content.length===2 &&
      m.content[0]?.type==="text" && typeof m.content[0].text==="string" && m.content[0].text.length<=12000 &&
      m.content[1]?.type==="image_url" && typeof m.content[1].image_url?.url==="string" &&
      /^data:image\/(jpeg|png|webp);base64,[a-zA-Z0-9+/=]+$/.test(m.content[1].image_url.url) &&
      m.content[1].image_url.url.length<=2200000;
    if(!messages.length || messages.some(m=>!["user","assistant"].includes(m.role)||!(validText(m)||validImage(m)))) return json({error:"invalid_messages"},400);
    const hasImage=messages.some(m=>Array.isArray(m.content));
    const pool=keys(env);if(!pool.length)return json({error:"provider_not_configured"},503);
    const model=hasImage?"meta-llama/llama-4-scout-17b-16e-instruct":pickModel(level,pool.length);
    const safeMessages=[{role:"system",content:"You are CastDoo AI. Answer clearly and accurately. Never claim to have performed actions on the device unless a trusted tool confirms it."},...messages.map(m=>({role:m.role,content:m.content}))];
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
          body:JSON.stringify({model,messages:safeMessages,max_completion_tokens:LIMITS[level],stream:false}),
          signal:AbortSignal.timeout(35000)
        });
      }catch{continue}
      if(res.status===429)return json({error:"provider_rate_limited",retryAfter:res.headers.get("retry-after")||"60"},429);
      if(res.status===401||res.status===403||res.status>=500)continue;
      if(!res.ok)return json({error:"provider_error",status:res.status},502);
      const result=await res.json();
      return json({answer:result.choices?.[0]?.message?.content||"",model,thinking:level,usage:result.usage||null});
    }
    return json({error:"all_keys_unavailable"},503);
  }
};
