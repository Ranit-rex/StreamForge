import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";
import { neon as neonHttp } from "npm:@neondatabase/serverless@1.2.2";

const AUTH_URL = Deno.env.get("AUTH_SUPABASE_URL") ?? "";
const AUTH_ANON_KEY = Deno.env.get("AUTH_SUPABASE_ANON_KEY") ?? "";
const NEON_DATABASE_URL = Deno.env.get("NEON_DATABASE_URL") ?? "";
const FIREBASE_PROJECT_ID = Deno.env.get("FIREBASE_PROJECT_ID") ?? "castdoo";
const authClient = AUTH_URL && AUTH_ANON_KEY
  ? createClient(AUTH_URL, AUTH_ANON_KEY, { auth: { persistSession: false, autoRefreshToken: false } })
  : null;
const db = NEON_DATABASE_URL ? neonHttp(NEON_DATABASE_URL) : null;
const firebaseJwks = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const clean = (v: unknown, max = 120) => typeof v === "string" ? v.trim().slice(0, max) : "";
function database() { if (!db) throw new Error("NEON_NOT_CONFIGURED"); return db; }

async function verifyCaller(req: Request) {
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\\s+/i, "").trim();
  if (!token) throw new Error("AUTH_REQUIRED");
  let claims: Record<string, unknown>;
  try { claims = decodeJwt(token) as Record<string, unknown>; } catch { throw new Error("INVALID_TOKEN"); }
  if (claims.iss === `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`) {
    const verified = await jwtVerify(token, firebaseJwks, {
      issuer: `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`,
      audience: FIREBASE_PROJECT_ID,
      algorithms: ["RS256"],
    });
    const subject = String(verified.payload.sub ?? "");
    if (!subject) throw new Error("INVALID_TOKEN");
    return {
      provider: "firebase" as const, subject,
      email: clean(verified.payload.email, 254).toLowerCase(),
      emailVerified: verified.payload.email_verified === true,
      isAdmin: verified.payload.admin === true,
    };
  }
  if (!authClient) throw new Error("AUTH_PROVIDER_NOT_CONFIGURED");
  const { data, error } = await authClient.auth.getUser(token);
  if (error || !data.user) throw new Error("INVALID_TOKEN");
  return {
    provider: "supabase" as const, subject: data.user.id,
    email: clean(data.user.email, 254).toLowerCase(),
    emailVerified: Boolean(data.user.email_confirmed_at),
    isAdmin: false,
  };
}

async function profileFor(caller: Awaited<ReturnType<typeof verifyCaller>>) {
  const column = caller.provider === "firebase" ? "firebase_uid" : "auth_user_id";
  const rows = await database().query(
    `select id,auth_provider,public_id,username,display_name,avatar_url,bio,banner_id,avatar_id,
      followers_count,following_count,dm_enabled,created_at
     from public.profiles where ${column} = $1 limit 1`,
    [caller.subject],
  );
  if (!rows.length) throw new Error("PROFILE_NOT_READY");
  return rows[0];
}

async function runAction(action: string, input: Record<string, unknown>, req: Request) {
  if (action === "health") return { ok: true, service: "castdoo-api", database: Boolean(db), auth_configured: Boolean(authClient) };
  if (action === "creator_profile") {
    const publicId = clean(input.public_id, 7).toUpperCase();
    if (!/^[A-Z0-9]{5,7}$/.test(publicId)) throw new Error("INVALID_CREATOR_ID");
    const rows = await database().query(
      `select id,public_id,username,display_name,avatar_url,bio,banner_id,avatar_id,
        followers_count,following_count,dm_enabled,created_at
       from public.profiles where public_id = $1 limit 1`, [publicId]);
    if (!rows.length) throw new Error("CREATOR_NOT_FOUND");
    const profile = rows[0];
    if (!req.headers.get("authorization")) return { profile };
    const viewer = await profileFor(await verifyCaller(req));
    if (viewer.id === profile.id) return { profile: { ...profile, is_following: false, follows_you: false, can_message: false } };
    const [outgoing, incoming, blocked] = await Promise.all([
      database().query("select 1 from public.profile_follows where follower_profile_id=$1 and followed_profile_id=$2 limit 1", [viewer.id, profile.id]),
      database().query("select 1 from public.profile_follows where follower_profile_id=$1 and followed_profile_id=$2 limit 1", [profile.id, viewer.id]),
      database().query("select 1 from public.profile_blocks where (blocker_profile_id=$1 and blocked_profile_id=$2) or (blocker_profile_id=$2 and blocked_profile_id=$1) limit 1", [viewer.id, profile.id]),
    ]);
    const isFollowing = outgoing.length > 0, followsYou = incoming.length > 0, isBlocked = blocked.length > 0;
    return { profile: { ...profile, is_following: isFollowing, follows_you: followsYou, can_message: Boolean(profile.dm_enabled && !isBlocked && (isFollowing || followsYou)) } };
  }

  const caller = await verifyCaller(req);
  const me = await profileFor(caller);
  if (action === "me") return { profile: me };

  if (action === "update_profile") {
    const displayName = Object.prototype.hasOwnProperty.call(input, "display_name") ? clean(input.display_name, 60) : null;
    const username = Object.prototype.hasOwnProperty.call(input, "username") ? clean(input.username, 24).toLowerCase() : null;
    const bio = Object.prototype.hasOwnProperty.call(input, "bio") ? clean(input.bio, 120) : null;
    const rows = await database().query(
      "select public.castdoo_update_profile($1::uuid,$2::text,$3::text,$4::text) as profile",
      [me.id, displayName, username, bio],
    );
    return { profile: rows[0]?.profile ?? null };
  }

  if (action === "search_profiles") {
    const q = clean(input.query, 40);
    if (q.length < 2) throw new Error("SEARCH_TOO_SHORT");
    const rows = await database().query(
      `select id,public_id,username,display_name,avatar_url,bio
       from public.profiles
       where lower(public_id) like lower($1) or lower(coalesce(username,'')) like lower($1)
          or lower(display_name) like lower($1)
       order by case when lower(public_id)=lower($2) then 0 else 1 end, display_name
       limit 25`, [`%${q}%`, q]);
    return { profiles: rows };
  }

  if (action === "follow" || action === "unfollow") {
    const target = clean(input.target_profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const blocked = await database().query(
      "select 1 from public.profile_blocks where (blocker_profile_id=$1 and blocked_profile_id=$2) or (blocker_profile_id=$2 and blocked_profile_id=$1) limit 1",
      [me.id, target]);
    if (blocked.length) throw new Error("USER_BLOCKED");
    if (action === "follow") {
      await database().query("insert into public.profile_follows(follower_profile_id,followed_profile_id) values($1,$2) on conflict do nothing", [me.id,target]);
    } else {
      await database().query("delete from public.profile_follows where follower_profile_id=$1 and followed_profile_id=$2", [me.id,target]);
    }
    await database().query(
      `update public.profiles p set
         followers_count=(select count(*)::int from public.profile_follows f where f.followed_profile_id=p.id),
         following_count=(select count(*)::int from public.profile_follows f where f.follower_profile_id=p.id)
       where p.id in ($1::uuid,$2::uuid)`, [me.id,target]);
    const counts = await database().query("select followers_count,following_count from public.profiles where id=$1", [me.id]);
    return { following: action === "follow", ...(counts[0] ?? {}) };
  }

  if (action === "block" || action === "unblock" || action === "is_blocked") {
    const target = clean(input.profile_id ?? input.target_profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    if (action === "is_blocked") {
      const rows = await database().query("select 1 from public.profile_blocks where blocker_profile_id=$1 and blocked_profile_id=$2 limit 1", [me.id,target]);
      return { blocked: rows.length > 0 };
    }
    if (action === "block") {
      await database().query("insert into public.profile_blocks(blocker_profile_id,blocked_profile_id) values($1,$2) on conflict do nothing", [me.id,target]);
      await database().query("delete from public.profile_follows where (follower_profile_id=$1 and followed_profile_id=$2) or (follower_profile_id=$2 and followed_profile_id=$1)", [me.id,target]);
      return { blocked: true, followsRemoved: true };
    }
    await database().query("delete from public.profile_blocks where blocker_profile_id=$1 and blocked_profile_id=$2", [me.id,target]);
    return { unblocked: true };
  }

  if (action === "set_dm_enabled") {
    const enabled = input.enabled === true;
    const rows = await database().query("update public.profiles set dm_enabled=$2,updated_at=now() where id=$1 returning dm_enabled", [me.id,enabled]);
    return { dm_enabled: rows[0]?.dm_enabled ?? false };
  }

  if (action === "presence") {
    const status = ["online","away","offline"].includes(String(input.status)) ? String(input.status) : "online";
    const rows = await database().query(
      `update public.profiles set is_online=$2,last_seen_at=now(),updated_at=now()
       where id=$1 returning id as profile_id,
       case when is_online then 'online' else 'offline' end as status,last_seen_at`,
      [me.id,status !== "offline"]);
    return { presence: rows[0] };
  }

  if (action === "message_access") {
    const target = clean(input.target_profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const [recipient, blocked, relation] = await Promise.all([
      database().query("select dm_enabled from public.profiles where id=$1", [target]),
      database().query("select 1 from public.profile_blocks where (blocker_profile_id=$1 and blocked_profile_id=$2) or (blocker_profile_id=$2 and blocked_profile_id=$1) limit 1", [me.id,target]),
      database().query("select 1 from public.profile_follows where (follower_profile_id=$1 and followed_profile_id=$2) or (follower_profile_id=$2 and followed_profile_id=$1) limit 1", [me.id,target]),
    ]);
    if (!recipient.length) throw new Error("INVALID_TARGET");
    if (blocked.length) return { allowed: false, reason: "USER_BLOCKED" };
    if (!recipient[0].dm_enabled) return { allowed: false, reason: "DM_DISABLED" };
    return { allowed: relation.length > 0, reason: relation.length ? "" : "FOLLOW_REQUIRED" };
  }

  if (action === "report") {
    const target = clean(input.target_profile_id, 36);
    const reason = clean(input.reason, 80);
    const details = clean(input.details, 1000);
    if (!target || target === me.id || !reason) throw new Error("INVALID_REPORT");
    const exists = await database().query("select 1 from public.profiles where id=$1", [target]);
    if (!exists.length) throw new Error("INVALID_TARGET");
    const rows = await database().query(
      `insert into public.user_reports(id,reporter_profile_id,target_profile_id,target_name,source,reason,details,status)
       values(gen_random_uuid(),$1,$2,$3,$4,$5,$6,'open') returning id,status,created_at`,
      [me.id, target, clean(input.target_name,80), clean(input.source,40), reason, details]);
    return { report: rows[0], message: "Report submitted." };
  }

  if (action === "social_connection_check") {
    const targets = Array.isArray(input.target_ids) ? [...new Set(input.target_ids.map(v=>clean(v,36)).filter(v=>v && v!==me.id))].slice(0,100) : [];
    if (!targets.length) return { allowed_ids: [] };
    const rows = await database().query(
      "select followed_profile_id as id from public.profile_follows where follower_profile_id=$1 and followed_profile_id = any($2::uuid[]) union select follower_profile_id as id from public.profile_follows where followed_profile_id=$1 and follower_profile_id = any($2::uuid[])",
      [me.id, targets]);
    const allowed = new Set(rows.map((r:any)=>r.id));
    return { allowed_ids: targets.filter(id=>allowed.has(id)) };
  }

  throw new Error("UNKNOWN_ACTION");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method === "GET") return json({ ok: true, service: "castdoo-api", database: Boolean(db), auth_configured: Boolean(authClient) });
  if (req.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  try {
    const input = await req.json() as Record<string, unknown>;
    const action = clean(input.action, 40);
    const result = await runAction(action, input, req);
    return json(result);
  } catch (error) {
    const code = error instanceof Error ? error.message : "INTERNAL_ERROR";
    const known: Record<string, [number,string]> = {
      AUTH_REQUIRED:[401,"Sign in required"], INVALID_TOKEN:[401,"Invalid session"],
      AUTH_PROVIDER_NOT_CONFIGURED:[503,"Old Supabase Auth connection is not configured"],
      NEON_NOT_CONFIGURED:[503,"Neon database is not configured"],
      PROFILE_NOT_READY:[409,"Profile is not ready"], INVALID_CREATOR_ID:[400,"Invalid CastDoo ID"],
      CREATOR_NOT_FOUND:[404,"Creator not found"], INVALID_TARGET:[400,"Invalid user"],
      USER_BLOCKED:[403,"This interaction is unavailable"], SEARCH_TOO_SHORT:[400,"Enter at least two characters"],
      INVALID_REPORT:[400,"Select a valid user and report reason"], UNKNOWN_ACTION:[400,"Unknown action"],
      PROFILE_NOT_FOUND:[404,"Profile not found"], INVALID_DISPLAY_NAME:[400,"Display name must be 1–60 characters"],
      INVALID_USERNAME:[400,"Username must be 3–24 letters, numbers, dots or underscores"],
      USERNAME_TAKEN:[409,"Username is already taken"], BIO_TOO_LONG:[400,"Bio must be 120 characters or fewer"],
      NAME_CHANGE_LIMIT:[429,"Name or username can only be changed twice per month"],
      BIO_CHANGE_LIMIT:[429,"Bio can only be changed five times per month"],
    };
    const [status,message] = known[code] ?? [500,"Request failed"];
    console.error("castdoo-api", code);
    return json({ error: code, message }, status);
  }
});
