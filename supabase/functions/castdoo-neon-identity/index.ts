import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";

const URL=Deno.env.get("SUPABASE_URL")!, SERVICE=Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const admin=createClient(URL,SERVICE,{auth:{persistSession:false,autoRefreshToken:false}});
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
  return {provider:"firebase",subject:String(verified.payload.sub)};
 }
 const {data,error}=await admin.auth.getUser(token);if(error||!data.user)throw new Error("INVALID_TOKEN");
 return {provider:"supabase",subject:data.user.id};
}
Deno.serve(async req=>{
 if(req.method==="OPTIONS")return new Response(null,{status:204,headers});
 if(req.method!=="POST")return json({ok:false,error:"METHOD_NOT_ALLOWED"},405);
 try{
  const who=await identity(req),column=who.provider==="firebase"?"firebase_uid":"auth_user_id";
  const {data,error}=await admin.from("profiles").select("id,public_id,display_name,username,avatar_url").eq(column,who.subject).maybeSingle();
  if(error)throw error;if(!data)throw new Error("PROFILE_NOT_READY");
  return json({ok:true,profile:data,provider:who.provider});
 }catch(e){
  const code=e instanceof Error?e.message:"IDENTITY_LOOKUP_FAILED";
  const known=["AUTH_REQUIRED","INVALID_TOKEN","PROFILE_NOT_READY"];
  return json({ok:false,error:known.includes(code)?code:"IDENTITY_LOOKUP_FAILED"},known.includes(code)?401:500);
 }
});
