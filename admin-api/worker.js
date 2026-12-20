const H={"content-type":"application/json; charset=utf-8","cache-control":"no-store","access-control-allow-origin":"*","access-control-allow-headers":"content-type,authorization,x-admin-key","access-control-allow-methods":"GET,POST,PUT,PATCH,DELETE,OPTIONS"};
const DAY=86400000; let keys={items:[],until:0};
const out=(data,status=200)=>new Response(JSON.stringify(data),{status,headers:H});
const decode=s=>Uint8Array.from(atob(s.replace(/-/g,"+").replace(/_/g,"/").padEnd(Math.ceil(s.length/4)*4,"=")),c=>c.charCodeAt(0));
async function admin(req,env){
 try{
  const token=(req.headers.get("authorization")||"").match(/^Bearer\s+(.+)$/i)?.[1]; if(!token)return false;
  const [a,b,c]=token.split("."); if(!c)return false;
  const h=JSON.parse(new TextDecoder().decode(decode(a))), p=JSON.parse(new TextDecoder().decode(decode(b))), now=Date.now()/1000;
  const project=String(env.FIREBASE_PROJECT_ID||"castdoo");\n  if(h.alg!=="RS256"||p.aud!==project||p.iss!=="https://securetoken.google.com/"+project||typeof p.sub!=="string"||!p.sub||p.sub.length>128||!Number.isFinite(p.iat)||!Number.isFinite(p.auth_time)||!Number.isFinite(p.exp)||p.iat>now+60||p.auth_time>now+60||p.exp<=now||p.auth_time>p.exp||p.admin!==true)return false;
  if(keys.until<Date.now()){const r=await fetch("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com");if(!r.ok)return false;keys={items:(await r.json()).keys||[],until:Date.now()+3600000};}
  const jwk=keys.items.find(x=>x.kid===h.kid);if(!jwk)return false;
  const k=await crypto.subtle.importKey("jwk",jwk,{name:"RSASSA-PKCS1-v1_5",hash:"SHA-256"},false,["verify"]);
  return crypto.subtle.verify("RSASSA-PKCS1-v1_5",k,decode(c),new TextEncoder().encode(a+"."+b));
 }catch{return false;}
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
 if(u.pathname==="/health"){
  const last=await env.DB.prepare("SELECT MAX(checked_at) AS checked_at FROM infra_status_current").first();
  if(!last?.checked_at||Date.now()-Number(last.checked_at)>60000)await collect(env.DB);
  const [x,s]=await Promise.all([env.DB.prepare("SELECT COUNT(*) n FROM infra_servers").first(),env.DB.prepare("SELECT COUNT(*) n FROM infra_status_current").first()]);
  return out({ok:true,service:"castdoo-admin-api",runtime:"cloudflare-workers",containers:false,d1Configured:true,configuredServers:x.n,liveStatuses:s.n,region:"APAC"});
 }
 if(!u.pathname.startsWith("/api/admin/infrastructure/"))return out({error:"Route not found"},404);
 if(!await admin(req,env))return out({error:"Admin access required"},401);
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
 if(req.method==="GET"&&u.pathname==="/api/admin/infrastructure/export"){
  const day=u.searchParams.get("date")||new Date().toISOString().slice(0,10);if(!/^\d{4}-\d{2}-\d{2}$/.test(day)||!Number.isFinite(Date.parse(day+"T00:00:00Z")))return out({error:"Invalid date"},400);
  const r=await env.DB.prepare("SELECT * FROM infra_status_history WHERE checked_at>=? AND checked_at<? ORDER BY checked_at ASC LIMIT 10000").bind(Date.parse(day+"T00:00:00Z"),Date.parse(day+"T00:00:00Z")+DAY).all(),sid=u.searchParams.get("serverId")||"",rows=(r.results||[]).filter(x=>!sid||x.server_id===sid),cols=["server_id","health","http_status","latency_ms","error","timestamp"],cell=x=>'"'+String(x??"").replace(/"/g,'""')+'"',csv=[cols.join(","),...rows.map(x=>[x.server_id,x.health,x.http_status,x.latency_ms,x.error,new Date(x.checked_at).toISOString()].map(cell).join(","))].join("\r\n");
  return new Response("\uFEFF"+csv+"\r\n",{headers:{...H,"content-type":"text/csv; charset=utf-8","content-disposition":'attachment; filename="castdoo-status-'+day+'.csv"'}});
 }
 return out({error:"Route not found"},404);
}
export default {
 async fetch(req,env){try{return await route(req,env);}catch(e){console.error("castdoo_admin_worker_error",e?.message||e);return out({error:"Admin API request failed"},500);}},
 async scheduled(_event,env,ctx){ctx.waitUntil((async()=>{await collect(env.DB);await cleanup(env.DB);})());}
};
