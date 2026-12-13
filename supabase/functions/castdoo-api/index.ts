import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";
import { neon as neonHttp } from "npm:@neondatabase/serverless@1.2.2";
import { S3Client, PutObjectCommand, GetObjectCommand, HeadObjectCommand, DeleteObjectCommand } from "npm:@aws-sdk/client-s3@3.750.0";
import { getSignedUrl } from "npm:@aws-sdk/s3-request-presigner@3.750.0";

const AUTH_URL = Deno.env.get("AUTH_SUPABASE_URL") ?? "https://gpqvxqtqqsqfheecermk.supabase.co";
const AUTH_ANON_KEY = Deno.env.get("AUTH_SUPABASE_ANON_KEY") ?? "sb_publishable_E0oh5JkKpt69FrB4_1V_AQ_9uXgOgVr";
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
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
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


const R2_ACCOUNT_ID = Deno.env.get("R2_ACCOUNT_ID") ?? "b5c1d2e842281d0dc79fa58e1bb6f78f";
const R2_BUCKET = Deno.env.get("R2_BUCKET_NAME") ?? "castdoo-media";
const R2_ACCESS_KEY_ID = Deno.env.get("R2_ACCESS_KEY_ID") ?? "";
const R2_SECRET_ACCESS_KEY = Deno.env.get("R2_SECRET_ACCESS_KEY") ?? "";
const r2 = R2_ACCESS_KEY_ID && R2_SECRET_ACCESS_KEY
  ? new S3Client({ region: "auto", endpoint: "https://" + R2_ACCOUNT_ID + ".r2.cloudflarestorage.com",
      forcePathStyle: true, requestChecksumCalculation: "WHEN_REQUIRED",
      credentials: { accessKeyId: R2_ACCESS_KEY_ID, secretAccessKey: R2_SECRET_ACCESS_KEY } })
  : null;
function discoveryDb() { return database(); }
function discoveryR2() { if (!r2) throw new Error("R2_NOT_CONFIGURED"); return r2; }
async function signDiscoveryMedia(key: string) {
  return await getSignedUrl(discoveryR2(), new GetObjectCommand({ Bucket: R2_BUCKET, Key: key }), { expiresIn: 3600 });
}
async function requireDiscoveryAccess(caller: Awaited<ReturnType<typeof verifyCaller>>) {
  if (!caller.email || !caller.emailVerified) throw new Error("DISCOVERY_EMAIL_UNVERIFIED");
  const db = discoveryDb();
  const settings = await db.query("select access_mode from public.discovery_settings where id=true limit 1");
  if ((settings[0]?.access_mode ?? "private") === "public") return;
  const allowed = await db.query("select 1 from public.discovery_allowed_emails where lower(email)=$1 limit 1", [caller.email]);
  if (!allowed.length) throw new Error("DISCOVERY_ACCESS_DENIED");
}
async function hydrateDiscoveryRows(rows: any[]) {
  if (!rows.length) return [];
  const ids = [...new Set(rows.map(x => x.author_profile_id).filter(Boolean))];
  const profiles = ids.length ? await database().query(
    "select id,public_id,username,display_name,avatar_url,banner_id,avatar_id from public.profiles where id=any($1::uuid[])", [ids]) : [];
  const map = new Map(profiles.map((p:any) => [p.id,p]));
  return await Promise.all(rows.map(async (row:any) => ({
    ...row, author: map.get(row.author_profile_id) ?? null,
    media_url: row.media_object_key ? await signDiscoveryMedia(row.media_object_key) : null,
    thumbnail_url: row.thumbnail_object_key ? await signDiscoveryMedia(row.thumbnail_object_key) : null,
    like_count: Number(row.like_count ?? 0), reply_count: Number(row.reply_count ?? 0),
    liked_by_me: Boolean(row.liked_by_me)
  })));
}
async function runDiscovery(action: string, input: Record<string, unknown>, caller: Awaited<ReturnType<typeof verifyCaller>>, me: any) {
  const db = discoveryDb();
  if (action === "discovery_my_profile") return { profile: {
    id: me.id, public_id: me.public_id, username: me.username, display_name: me.display_name,
    avatar_url: me.avatar_url, avatar_id: me.avatar_id, banner_id: me.banner_id
  }};
  if (action === "discovery_media_access") return { allowed: true, profile_id: me.id };
  if (action === "discovery_feed" || action === "discovery_profile_posts") {
    const page = Math.max(0, Math.min(10000, Number(input.page) || 0));
    const limit = action === "discovery_feed" ? 10 : 10;
    const profileId = clean(input.profile_id, 36);
    const query = clean(input.query, 100).replace(/[%_,()]/g, "").trim();
    const mode = clean(input.mode, 20).toLowerCase() === "latest" ? "latest" : "for_you";
    const cursor = typeof input.cursor === "string" ? (()=>{try{return JSON.parse(input.cursor as string)}catch{throw new Error("INVALID_FEED_CURSOR")}})() : (input.cursor && typeof input.cursor==="object" ? input.cursor as any : {});
    const offset = action === "discovery_profile_posts" ? page * limit : Math.max(0, Math.min(10000, Number(cursor.offset)||0));
    const rows = await db.query(
      `with blocked as (
         select case when blocker_profile_id=$1::uuid then blocked_profile_id else blocker_profile_id end as id
         from public.profile_blocks where blocker_profile_id=$1::uuid or blocked_profile_id=$1::uuid
       ), base as (
         select p.id,p.author_profile_id,p.parent_post_id,p.repost_of,p.body,p.media_url,p.media_object_key,p.media_type,
           p.media_mime_type,p.media_size_bytes,p.thumbnail_object_key,p.created_at,p.edited_at,
           (select count(*) from public.discovery_post_likes l where l.post_id=p.id)::bigint as like_count,
           (select count(*) from public.discovery_posts r where r.parent_post_id=p.id and r.deleted_at is null)::bigint as reply_count,
           exists(select 1 from public.discovery_post_likes l where l.post_id=p.id and l.profile_id=$1::uuid) as liked_by_me
         from public.discovery_posts p
         where p.deleted_at is null and p.parent_post_id is null
           and ($2::uuid is null or p.author_profile_id=$2::uuid)
           and ($3::text='' or position(lower($3::text) in lower(p.body))>0)
           and not exists(select 1 from blocked b where b.id=p.author_profile_id)
       )
       select * from base
       order by case when $4::text='latest' then created_at end desc nulls last,
         case when $4::text<>'latest' then (like_count + reply_count*2) end desc nulls last,
         created_at desc,id desc limit $5::int offset $6::int`,
      [me.id, profileId || null, query, mode, limit+1, offset]);
    const hasMore = rows.length > limit;
    const posts = await hydrateDiscoveryRows(rows.slice(0,limit));
    return action === "discovery_profile_posts"
      ? { posts, has_more: hasMore }
      : { posts, has_more: hasMore, next_cursor: hasMore ? JSON.stringify({offset:offset+limit}) : null, mode, query };
  }
  if (action === "discovery_create_post" || action === "discovery_reply") {
    const body = clean(input.body, 2000);
    const parent = action === "discovery_reply" ? clean(input.post_id,36) : "";
    const mediaUrl = action === "discovery_create_post" ? clean(input.media_url,1000) : "";
    if ((!body && !mediaUrl) || (action === "discovery_reply" && (!body || !parent))) throw new Error("INVALID_POST");
    let objectKey: string|null=null, mediaType:string|null=null, mime:string|null=null, size:number|null=null;
    if (mediaUrl) {
      if (!mediaUrl.startsWith("r2://")) throw new Error("INVALID_POST");
      objectKey = mediaUrl.slice(5);
      if (!new RegExp("^discovery/"+me.id+"/[0-9a-f-]{36}\\.(jpg|jpeg|png|webp|gif|mp4|webm)$","i").test(objectKey)) throw new Error("INVALID_POST");
      const head = await discoveryR2().send(new HeadObjectCommand({Bucket:R2_BUCKET,Key:objectKey}));
      mime = String(head.ContentType??"").toLowerCase(); size=Number(head.ContentLength??0);
      const img=["image/jpeg","image/png","image/webp","image/gif"].includes(mime);
      const vid=["video/mp4","video/webm"].includes(mime);
      if ((!img&&!vid)||size<=0||size>(vid?100*1024*1024:15*1024*1024)) throw new Error("INVALID_POST");
      mediaType=vid?"video":"image";
    }
    if (parent) {
      const target = await db.query("select author_profile_id from public.discovery_posts where id=$1::uuid and deleted_at is null limit 1",[parent]);
      if (!target.length) throw new Error("POST_NOT_FOUND");
      const blocked = await db.query("select 1 from public.profile_blocks where (blocker_profile_id=$1 and blocked_profile_id=$2) or (blocker_profile_id=$2 and blocked_profile_id=$1) limit 1",[me.id,target[0].author_profile_id]);
      if (blocked.length) throw new Error("USER_BLOCKED");
    }
    const rows = await db.query(
      "insert into public.discovery_posts(id,author_profile_id,parent_post_id,body,media_object_key,media_type,media_mime_type,media_size_bytes) values(gen_random_uuid(),$1::uuid,$2::uuid,$3,$4,$5,$6,$7) returning id,author_profile_id,parent_post_id,repost_of,body,media_url,media_object_key,media_type,media_mime_type,media_size_bytes,thumbnail_object_key,created_at,edited_at",
      [me.id,parent||null,body,objectKey,mediaType,mime,size]);
    const post=rows[0];
    return {post:{...post,media_url:objectKey?await signDiscoveryMedia(objectKey):null,author:{id:me.id,public_id:me.public_id,username:me.username,display_name:me.display_name,avatar_url:me.avatar_url},like_count:0,reply_count:0,liked_by_me:false}};
  }
  if (action === "discovery_like" || action === "discovery_unlike") {
    const id=clean(input.post_id,36); if(!id) throw new Error("INVALID_POST");
    const exists=await db.query("select author_profile_id from public.discovery_posts where id=$1::uuid and deleted_at is null",[id]);
    if(!exists.length) throw new Error("POST_NOT_FOUND");
    const blocked=await db.query("select 1 from public.profile_blocks where (blocker_profile_id=$1 and blocked_profile_id=$2) or (blocker_profile_id=$2 and blocked_profile_id=$1) limit 1",[me.id,exists[0].author_profile_id]);
    if(blocked.length) throw new Error("USER_BLOCKED");
    if(action==="discovery_like") await db.query("insert into public.discovery_post_likes(post_id,profile_id) values($1::uuid,$2::uuid) on conflict do nothing",[id,me.id]);
    else await db.query("delete from public.discovery_post_likes where post_id=$1::uuid and profile_id=$2::uuid",[id,me.id]);
    const count=await db.query("select count(*)::int as like_count from public.discovery_post_likes where post_id=$1::uuid",[id]);
    return {liked:action==="discovery_like",like_count:Number(count[0]?.like_count??0)};
  }
  if (action === "discovery_impressions") {
    const ids=Array.isArray(input.post_ids)?[...new Set(input.post_ids.slice(0,20).map(x=>clean(x,36)).filter(x=>/^[0-9a-f-]{36}$/i.test(x)))]:[];
    if(!ids.length) return {recorded:0};
    const dwell=Math.max(0,Math.min(30000,Number(input.dwell_ms)||0));
    await db.query("insert into public.discovery_post_impressions(profile_id,post_id,last_viewed_at,view_count,total_dwell_ms) select $1::uuid,x,now(),1,$3::int from unnest($2::uuid[]) x where exists(select 1 from public.discovery_posts p where p.id=x and p.deleted_at is null) on conflict(profile_id,post_id) do update set last_viewed_at=now(),view_count=public.discovery_post_impressions.view_count+1,total_dwell_ms=least(300000,public.discovery_post_impressions.total_dwell_ms+excluded.total_dwell_ms)",[me.id,ids,dwell]);
    return {recorded:ids.length};
  }
  if (action === "discovery_replies") {
    const id=clean(input.post_id,36); if(!id) throw new Error("INVALID_POST");
    const rows=await db.query("select id,author_profile_id,parent_post_id,repost_of,body,media_url,media_object_key,media_type,media_mime_type,media_size_bytes,thumbnail_object_key,created_at,edited_at from public.discovery_posts where parent_post_id=$1::uuid and deleted_at is null order by created_at asc limit 100",[id]);
    return {replies:await hydrateDiscoveryRows(rows)};
  }
  if (action === "discovery_delete_post") {
    const id=clean(input.post_id,36);
    const rows=await db.query("update public.discovery_posts set deleted_at=now() where id=$1::uuid and author_profile_id=$2::uuid and deleted_at is null returning media_object_key",[id,me.id]);
    if(!rows.length) throw new Error("POST_NOT_FOUND");
    if(rows[0].media_object_key) try { await discoveryR2().send(new DeleteObjectCommand({Bucket:R2_BUCKET,Key:rows[0].media_object_key})); } catch(e) { console.error("r2_media_delete_failed"); }
    return {deleted:true};
  }
  if (action === "discovery_report_post") {
    const id=clean(input.post_id,36), reason=clean(input.reason,80), details=clean(input.details,1000);
    if(!id||!reason) throw new Error("INVALID_POST_REPORT");
    const rows=await db.query("insert into public.discovery_post_reports(id,post_id,reporter_profile_id,reason,details) values(gen_random_uuid(),$1::uuid,$2::uuid,$3,$4) returning id,status,created_at",[id,me.id,reason,details]);
    return {report:rows[0]};
  }
  if (action.startsWith("admin_discovery_")) {
    if(caller.provider!=="firebase"||!caller.isAdmin||!caller.emailVerified) throw new Error("ADMIN_REQUIRED");
    if(action==="admin_discovery_get") {
      const [settings,emails]=await Promise.all([
        db.query("select access_mode,updated_at from public.discovery_settings where id=true limit 1"),
        db.query("select email,added_at,added_by from public.discovery_allowed_emails order by added_at desc limit 500")]);
      return {access_mode:settings[0]?.access_mode??"private",emails};
    }
    if(action==="admin_discovery_set_mode") {
      const mode=clean(input.access_mode,10); if(mode!=="private"&&mode!=="public") throw new Error("INVALID_DISCOVERY_MODE");
      const rows=await db.query("insert into public.discovery_settings(id,access_mode,updated_at) values(true,$1,now()) on conflict(id) do update set access_mode=excluded.access_mode,updated_at=now() returning access_mode",[mode]);
      return {access_mode:rows[0]?.access_mode??mode};
    }
    if(action==="admin_discovery_add_email") {
      const email=clean(input.email,254).toLowerCase(); if(!/^[^\s@]+@[^\s@]+\\.[^\s@]+$/.test(email)) throw new Error("INVALID_DISCOVERY_EMAIL");
      await db.query("insert into public.discovery_allowed_emails(email,added_by) values($1,$2) on conflict(email) do nothing",[email,caller.email]);
      return {email};
    }
    if(action==="admin_discovery_remove_email") {
      const email=clean(input.email,254).toLowerCase(); const rows=await db.query("delete from public.discovery_allowed_emails where email=$1 returning email",[email]);
      return {removed:rows.length>0,email};
    }
  }
  throw new Error("UNKNOWN_ACTION");
}

async function runAction(action: string, input: Record<string, unknown>, req: Request) {
  if (action === "health") return { ok: true, service: "castdoo-api", database: Boolean(db), auth_configured: Boolean(authClient), r2_configured: Boolean(r2) };

  if (action.startsWith("discovery_") || action.startsWith("admin_discovery_")) {
    const caller = await verifyCaller(req);
    if (action.startsWith("discovery_")) await requireDiscoveryAccess(caller);
    const me = await profileFor(caller);
    return await runDiscovery(action, input, caller, me);
  }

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
  if (action === "me" || action === "social_summary") return { profile: me };

  if (action === "sync_profile") {
    const banner = clean(input.banner_id, 40) || "castdoo";
    const avatar = clean(input.avatar_id, 40) || "photo";
    const rows = await database().query(
      "update public.profiles set banner_id=$2,avatar_id=$3,updated_at=now() where id=$1 returning id,auth_provider,public_id,username,display_name,avatar_url,bio,banner_id,avatar_id,followers_count,following_count,dm_enabled,created_at",
      [me.id,banner,avatar]);
    return { profile: rows[0] ?? me };
  }

  if (action === "followers" || action === "following") {
    const page = Math.max(0, Math.min(10000, Number(input.page) || 0));
    const direction = action === "followers" ? "followed_profile_id" : "follower_profile_id";
    const other = action === "followers" ? "follower_profile_id" : "followed_profile_id";
    const rows = await database().query(
      `select p.id,p.auth_provider,p.public_id,p.username,p.display_name,p.avatar_url,p.bio,p.banner_id,p.avatar_id,
        p.followers_count,p.following_count,p.dm_enabled,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=$1 and f.followed_profile_id=p.id) as is_following,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=p.id and f.followed_profile_id=$1) as follows_you
       from public.profile_follows rel join public.profiles p on p.id=rel.${other}
       where rel.${direction}=$1 order by p.display_name limit 50 offset $2`,
      [me.id,page*50]);
    return { profiles: rows };
  }

  if (action === "suggestions") {
    const rows = await database().query(
      `select p.id,p.auth_provider,p.public_id,p.username,p.display_name,p.avatar_url,p.bio,p.banner_id,p.avatar_id,
        p.followers_count,p.following_count,p.dm_enabled,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=$1 and f.followed_profile_id=p.id) as is_following,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=p.id and f.followed_profile_id=$1) as follows_you
       from public.profiles p where p.id<>$1
       and not exists(select 1 from public.profile_blocks b where (b.blocker_profile_id=$1 and b.blocked_profile_id=p.id) or (b.blocker_profile_id=p.id and b.blocked_profile_id=$1))
       order by p.created_at desc limit 30`, [me.id]);
    return { profiles: rows };
  }

  if (action === "search") {
    const q = clean(input.query, 40).replace(/^@/, "");
    if (q.length < 2) return { profiles: [] };
    const rows = await database().query(
      `select p.id,p.auth_provider,p.public_id,p.username,p.display_name,p.avatar_url,p.bio,p.banner_id,p.avatar_id,
        p.followers_count,p.following_count,p.dm_enabled,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=$1 and f.followed_profile_id=p.id) as is_following,
        exists(select 1 from public.profile_follows f where f.follower_profile_id=p.id and f.followed_profile_id=$1) as follows_you
       from public.profiles p where p.id<>$1 and
       (lower(p.public_id) like lower($2) or lower(coalesce(p.username,'')) like lower($2) or lower(p.display_name) like lower($2))
       and not exists(select 1 from public.profile_blocks b where (b.blocker_profile_id=$1 and b.blocked_profile_id=p.id) or (b.blocker_profile_id=p.id and b.blocked_profile_id=$1))
       order by case when lower(p.public_id)=lower($3) then 0 else 1 end,p.display_name limit 25`,
      [me.id,`%${q}%`,q]);
    return { profiles: rows };
  }

  if (action === "message_contacts") {
    const rows = await database().query(
      `select distinct p.id,p.auth_provider,p.public_id,p.username,p.display_name,p.avatar_url,p.bio,p.banner_id,p.avatar_id,
        p.followers_count,p.following_count,p.dm_enabled
       from public.profile_follows f join public.profiles p
         on p.id=case when f.follower_profile_id=$1 then f.followed_profile_id else f.follower_profile_id end
       where (f.follower_profile_id=$1 or f.followed_profile_id=$1) and p.dm_enabled=true
       and not exists(select 1 from public.profile_blocks b where (b.blocker_profile_id=$1 and b.blocked_profile_id=p.id) or (b.blocker_profile_id=p.id and b.blocked_profile_id=$1))
       order by p.display_name limit 100`, [me.id]);
    return { contacts: rows };
  }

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

  const requestUrl = new URL(req.url);
  if (req.method === "POST" && requestUrl.pathname.endsWith("/media/upload")) {
    try {
      const caller = await verifyCaller(req);
      await requireDiscoveryAccess(caller);
      const me = await profileFor(caller);
      const input = await req.json() as Record<string, unknown>;
      const mime = clean(input.content_type,100).toLowerCase();
      const size = Number(input.size_bytes);
      const isImage=["image/jpeg","image/png","image/webp","image/gif"].includes(mime);
      const isVideo=["video/mp4","video/webm"].includes(mime);
      if(!isImage&&!isVideo) return json({error:"UNSUPPORTED_MEDIA_TYPE"},415);
      if(!Number.isSafeInteger(size)||size<=0||size>(isVideo?100*1024*1024:15*1024*1024)) return json({error:"MEDIA_TOO_LARGE"},413);
      const ext:Record<string,string>={"image/jpeg":"jpg","image/png":"png","image/webp":"webp","image/gif":"gif","video/mp4":"mp4","video/webm":"webm"};
      const key="discovery/"+me.id+"/"+crypto.randomUUID()+"."+ext[mime];
      const uploadUrl=await getSignedUrl(discoveryR2(),new PutObjectCommand({Bucket:R2_BUCKET,Key:key,ContentType:mime}),{expiresIn:600});
      return json({media_url:"r2://"+key,media_object_key:key,upload_url:uploadUrl,upload_headers:{"Content-Type":mime},media_type:isVideo?"video":"image",media_mime_type:mime,media_size_bytes:size,expires_in:600});
    } catch(error) {
      const c=error instanceof Error?error.message:"MEDIA_REQUEST_FAILED";
      const status=["AUTH_REQUIRED","INVALID_TOKEN"].includes(c)?401:["DISCOVERY_ACCESS_DENIED","DISCOVERY_EMAIL_UNVERIFIED"].includes(c)?403:c==="R2_NOT_CONFIGURED"?503:400;
      return json({error:c,message:c},status);
    }
  }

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
      DISCOVERY_EMAIL_UNVERIFIED:[403,"Verify your email to use Discovery"], DISCOVERY_ACCESS_DENIED:[403,"Discovery access is restricted"],
      R2_NOT_CONFIGURED:[503,"Media storage is not configured"], INVALID_POST:[400,"Post content or media is invalid"],
      POST_NOT_FOUND:[404,"Post not found"], INVALID_POST_REPORT:[400,"Invalid post report"], ADMIN_REQUIRED:[403,"Admin access required"],
      INVALID_DISCOVERY_MODE:[400,"Invalid Discovery access mode"], INVALID_DISCOVERY_EMAIL:[400,"Invalid email"], USER_BLOCKED:[403,"This interaction is unavailable"],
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
