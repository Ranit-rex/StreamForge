import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2";
import { createRemoteJWKSet, decodeJwt, jwtVerify } from "npm:jose@5";
import postgres from "npm:postgres@3.4.5";
import { S3Client, PutObjectCommand, GetObjectCommand, HeadObjectCommand, DeleteObjectCommand } from "npm:@aws-sdk/client-s3@3.750.0";
import { getSignedUrl } from "npm:@aws-sdk/s3-request-presigner@3.750.0";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const ANON_KEY = Deno.env.get("SUPABASE_ANON_KEY") ?? Deno.env.get("SUPABASE_PUBLISHABLE_KEY") ?? "";
const FIREBASE_PROJECT_ID = "castdoo";
const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
const firebaseJwks = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const admin = createClient(SUPABASE_URL, SERVICE_KEY, { auth: { persistSession: false, autoRefreshToken: false } });
const publicAuth = ANON_KEY ? createClient(SUPABASE_URL, ANON_KEY, { auth: { persistSession: false, autoRefreshToken: false } }) : null;

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, DELETE, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });
const clean = (v: unknown, max = 80) => typeof v === "string" ? v.trim().slice(0, max) : "";
const makeId = (length: number) => Array.from({length}, () => alphabet[Math.floor(Math.random() * alphabet.length)]).join("");

async function verifyCaller(req: Request) {
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
  if (!token) throw new Error("AUTH_REQUIRED");
  let payload: Record<string, unknown>;
  try { payload = decodeJwt(token) as Record<string, unknown>; } catch { throw new Error("INVALID_TOKEN"); }
  const issuer = String(payload.iss ?? "");
  if (issuer === `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`) {
    const verified = await jwtVerify(token, firebaseJwks, {
      issuer: `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`,
      audience: FIREBASE_PROJECT_ID,
      algorithms: ["RS256"],
    });
    const uid = String(verified.payload.sub ?? "");
    if (!uid) throw new Error("INVALID_TOKEN");
    return { provider: "firebase" as const, subject: uid, displayName: clean(verified.payload.name, 60), email: clean(verified.payload.email, 254).toLowerCase(), emailVerified: verified.payload.email_verified === true, isAdmin: verified.payload.admin === true, accessToken: token };
  }
  const { data, error } = await admin.auth.getUser(token);
  if (error || !data.user) throw new Error("INVALID_TOKEN");
  return { provider: "supabase" as const, subject: data.user.id, displayName: clean(data.user.user_metadata?.display_name ?? data.user.user_metadata?.name, 60), email: clean(data.user.email, 254).toLowerCase(), emailVerified: Boolean(data.user.email_confirmed_at), accessToken: token };
}

async function profileFor(caller: Awaited<ReturnType<typeof verifyCaller>>) {
  const column = caller.provider === "firebase" ? "firebase_uid" : "auth_user_id";
  const { data: existing, error } = await admin.from("profiles").select("*").eq(column, caller.subject).maybeSingle();
  if (error) throw error;
  if (caller.provider === "supabase") {
    if (!existing) throw new Error("PROFILE_NOT_READY");
    const displayName = clean(existing.display_name, 60) || caller.displayName || clean(existing.username, 24) || "CastDoo User";
    if (displayName !== existing.display_name) {
      const { data, error: updateError } = await admin.from("profiles")
        .update({ display_name: displayName }).eq("id", existing.id).select("*").single();
      if (updateError) throw updateError;
      return data;
    }
    return existing;
  }

  // Once the Firebase identity is linked, keep the social profile canonical in Supabase.
  // Avoid a Firestore read on every social request; the first link still verifies the Firebase profile.
  if (existing) return existing;

  // Read the Firebase user's own Firestore profile using their verified ID token.
  // This preserves the existing six-character Firebase CastDoo ID without trusting client input.
  const firestoreUrl = `https://firestore.googleapis.com/v1/projects/${FIREBASE_PROJECT_ID}/databases/(default)/documents/users/${encodeURIComponent(caller.subject)}`;
  const firestoreResponse = await fetch(firestoreUrl, { headers: { Authorization: `Bearer ${caller.accessToken}` } });
  if (!firestoreResponse.ok) throw new Error("FIREBASE_PROFILE_NOT_READY");
  const firestoreDoc = await firestoreResponse.json();
  const fields = firestoreDoc.fields ?? {};
  const publicId = clean(fields.publicId?.stringValue, 6).toUpperCase();
  if (!/^[A-Z0-9]{5,6}$/.test(publicId)) throw new Error("FIREBASE_PROFILE_NOT_READY");
  const displayName = clean(fields.displayName?.stringValue, 60) || clean(fields.display_name?.stringValue, 60) || clean(fields.name?.stringValue, 60) || clean(fields.username?.stringValue, 60) || caller.displayName || "CastDoo User";
  const avatarUrl = clean(fields.photoUrl?.stringValue, 2048) || clean(fields.avatar_url?.stringValue, 2048) || clean(fields.avatarUrl?.stringValue, 2048) || null;

  if (existing) {
    const patch = { public_id: publicId, display_name: displayName, avatar_url: avatarUrl };
    if (existing.public_id === publicId && existing.display_name === displayName && existing.avatar_url === avatarUrl) return existing;
    const { data, error: updateError } = await admin.from("profiles").update(patch).eq("id", existing.id).select("*").single();
    if (updateError) throw updateError;
    return data;
  }

  const { data, error: insertError } = await admin.from("profiles").insert({
    auth_provider: "firebase",
    firebase_uid: caller.subject,
    public_id: publicId,
    display_name: displayName,
    avatar_url: avatarUrl,
  }).select("*").single();
  if (insertError) {
    if (insertError.code === "23505") throw new Error("FIREBASE_PROFILE_ID_CONFLICT");
    throw insertError;
  }
  return data;
}

async function sha256Hex(value: string) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(value));
  return Array.from(new Uint8Array(digest)).map(x => x.toString(16).padStart(2, "0")).join("");
}
function requestIp(req: Request) {
  return req.headers.get("cf-connecting-ip") ??
    req.headers.get("x-real-ip") ??
    req.headers.get("x-forwarded-for")?.split(",")[0]?.trim() ?? "unknown";
}
async function verifyTurnstile(token: string, remoteIp: string | null) {
  const secret = Deno.env.get("TURNSTILE_SECRET_KEY");
  if (!secret) return;
  if (!token) throw new Error("CAPTCHA_REQUIRED");
  const body = new URLSearchParams({ secret, response: token });
  if (remoteIp) body.set("remoteip", remoteIp);
  const response = await fetch("https://challenges.cloudflare.com/turnstile/v0/siteverify", { method: "POST", body });
  const result = await response.json();
  if (!result.success) throw new Error("CAPTCHA_FAILED");
}
async function createSignupChallenge(input: Record<string, unknown>, req: Request) {
  const deviceId = clean(input.device_id, 80);
  if (deviceId.length < 16) throw new Error("DEVICE_ID_REQUIRED");
  const ipHash = await sha256Hex(requestIp(req));
  const deviceHash = await sha256Hex(deviceId);
  const hourAgo = new Date(Date.now() - 60 * 60 * 1000).toISOString();
  const dayAgo = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
  const [ipChallenges, deviceChallenges] = await Promise.all([
    admin.from("signup_challenges").select("nonce").eq("ip_hash", ipHash).gte("created_at", hourAgo).limit(11),
    admin.from("signup_challenges").select("nonce").eq("device_hash", deviceHash).gte("created_at", dayAgo).limit(21),
  ]);
  if (ipChallenges.error) throw ipChallenges.error;
  if (deviceChallenges.error) throw deviceChallenges.error;
  if ((ipChallenges.data?.length ?? 0) >= 10 || (deviceChallenges.data?.length ?? 0) >= 20) throw new Error("RATE_LIMITED");
  await admin.from("signup_challenges").delete().lt("created_at", dayAgo);
  const bytes = crypto.getRandomValues(new Uint8Array(24));
  const nonce = btoa(String.fromCharCode(...bytes)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/g, "");
  const { error } = await admin.from("signup_challenges").insert({ nonce, ip_hash: ipHash, device_hash: deviceHash });
  if (error) throw error;
  return { nonce, difficulty: 16, expires_in: 300, captcha: Deno.env.get("TURNSTILE_SECRET_KEY") ? "turnstile_required" : "proof_of_work" };
}
async function verifySignupChallenge(input: Record<string, unknown>, req: Request) {
  const nonce = clean(input.challenge_nonce, 80);
  const proof = clean(input.proof, 20);
  const deviceId = clean(input.device_id, 80);
  if (!nonce || !proof || deviceId.length < 16) throw new Error("CHALLENGE_REQUIRED");
  const ipHash = await sha256Hex(requestIp(req));
  const deviceHash = await sha256Hex(deviceId);
  const { data: challenge, error } = await admin.from("signup_challenges")
    .select("nonce,ip_hash,device_hash,created_at,used_at").eq("nonce", nonce).maybeSingle();
  if (error) throw error;
  if (!challenge || challenge.used_at || challenge.ip_hash !== ipHash || challenge.device_hash !== deviceHash ||
      Date.now() - new Date(challenge.created_at).getTime() > 5 * 60 * 1000) throw new Error("CHALLENGE_INVALID");
  const digest = new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(nonce + ":" + deviceId + ":" + proof)));
  if (digest[0] !== 0 || digest[1] !== 0) throw new Error("CHALLENGE_INVALID");
  const { data: consumed, error: consumeError } = await admin.from("signup_challenges")
    .update({ used_at: new Date().toISOString() }).eq("nonce", nonce).is("used_at", null).select("nonce").maybeSingle();
  if (consumeError) throw consumeError;
  if (!consumed) throw new Error("CHALLENGE_INVALID");
  const hourAgo = new Date(Date.now() - 60 * 60 * 1000).toISOString();
  const dayAgo = new Date(Date.now() - 24 * 60 * 60 * 1000).toISOString();
  const [ipAttempts, deviceAttempts] = await Promise.all([
    admin.from("signup_attempts").select("id").eq("ip_hash", ipHash).gte("created_at", hourAgo).limit(6),
    admin.from("signup_attempts").select("id").eq("device_hash", deviceHash).gte("created_at", dayAgo).limit(4),
  ]);
  if (ipAttempts.error) throw ipAttempts.error;
  if (deviceAttempts.error) throw deviceAttempts.error;
  if ((ipAttempts.data?.length ?? 0) >= 5 || (deviceAttempts.data?.length ?? 0) >= 3) throw new Error("RATE_LIMITED");
  const { error: attemptError } = await admin.from("signup_attempts").insert({ ip_hash: ipHash, device_hash: deviceHash });
  if (attemptError) throw attemptError;
}

async function signup(input: Record<string, unknown>, req: Request) {
  if (!publicAuth) throw new Error("AUTH_CLIENT_NOT_CONFIGURED");
  const email = clean(input.email, 254).toLowerCase();
  const username = clean(input.username, 24);
  const password = typeof input.password === "string" ? input.password : "";
  const displayName = clean(input.display_name, 60) || username;
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new Error("INVALID_EMAIL");
  if (!/^[a-zA-Z0-9_.]{3,24}$/.test(username)) throw new Error("INVALID_USERNAME");
  if (password.length < 8 || !/[A-Z]/.test(password) || !/[a-z]/.test(password) || !/[0-9]/.test(password)) throw new Error("WEAK_PASSWORD");
  await verifySignupChallenge(input, req);
  await verifyTurnstile(clean(input.captcha_token, 4096), requestIp(req));
  const { data: usernameTaken, error: usernameError } = await admin.from("profiles").select("id").ilike("username", username).limit(1);
  if (usernameError) throw usernameError;
  if (usernameTaken?.length) throw new Error("USERNAME_TAKEN");
  const { data: created, error: createError } = await admin.auth.admin.createUser({
    email, password, email_confirm: true, user_metadata: { display_name: displayName },
  });
  if (createError || !created.user) throw createError ?? new Error("SIGNUP_FAILED");
  const { error: updateError } = await admin.from("profiles").update({ username, display_name: displayName }).eq("auth_user_id", created.user.id);
  if (updateError) throw updateError;
  const { data: signed, error: signError } = await publicAuth.auth.signInWithPassword({ email, password });
  if (signError || !signed.session) throw signError ?? new Error("SIGNIN_AFTER_SIGNUP_FAILED");
  const { data: profile } = await admin.from("profiles").select("id,auth_provider,public_id,username,display_name,created_at").eq("auth_user_id", created.user.id).single();
  return { session: signed.session, user: signed.user, profile };
}

async function login(input: Record<string, unknown>) {
  if (!publicAuth) throw new Error("AUTH_CLIENT_NOT_CONFIGURED");
  const identifier = clean(input.identifier, 254);
  const password = typeof input.password === "string" ? input.password : "";
  if (!identifier || !password) throw new Error("CREDENTIALS_REQUIRED");
  let email = identifier.toLowerCase();
  if (!identifier.includes("@")) {
    const { data: profile, error } = await admin.from("profiles").select("auth_user_id").ilike("username", identifier).eq("auth_provider", "supabase").maybeSingle();
    if (error || !profile?.auth_user_id) throw new Error("INVALID_CREDENTIALS");
    const { data: userData, error: userError } = await admin.auth.admin.getUserById(profile.auth_user_id);
    if (userError || !userData.user?.email) throw new Error("INVALID_CREDENTIALS");
    email = userData.user.email;
  }
  const { data, error } = await publicAuth.auth.signInWithPassword({ email, password });
  if (error || !data.session) throw new Error("INVALID_CREDENTIALS");
  const { data: profile } = await admin.from("profiles").select("id,auth_provider,public_id,username,display_name,created_at").eq("auth_user_id", data.user.id).single();
  return { session: data.session, user: data.user, profile };
}

async function checkMessageAccess(senderId: string, recipientId: string) {
  const [{ data: recipient, error: recipientError }, { data: blocked, error: blockError }, { data: relation, error: relationError }] = await Promise.all([
    admin.from("profiles").select("dm_enabled").eq("id", recipientId).maybeSingle(),
    admin.from("profile_blocks").select("blocker_profile_id")
      .or(`and(blocker_profile_id.eq.${senderId},blocked_profile_id.eq.${recipientId}),and(blocker_profile_id.eq.${recipientId},blocked_profile_id.eq.${senderId})`).limit(1),
    admin.from("profile_follows").select("follower_profile_id")
      .or(`and(follower_profile_id.eq.${senderId},followed_profile_id.eq.${recipientId}),and(follower_profile_id.eq.${recipientId},followed_profile_id.eq.${senderId})`).limit(1)
  ]);
  if (recipientError) throw recipientError;
  if (blockError) throw blockError;
  if (relationError) throw relationError;
  if (!recipient) throw new Error("INVALID_TARGET");
  if (blocked?.length) return { allowed: false, reason: "USER_BLOCKED" };
  if (!recipient.dm_enabled) return { allowed: false, reason: "DM_DISABLED" };
  return { allowed: Boolean(relation?.length), reason: relation?.length ? "" : "FOLLOW_REQUIRED" };
}



const NEON_DATABASE_URL = Deno.env.get("NEON_DATABASE_URL") ?? "";
const neon = NEON_DATABASE_URL ? postgres(NEON_DATABASE_URL, {
  max: 4, idle_timeout: 20, connect_timeout: 10, prepare: false
}) : null;

const R2_ACCOUNT_ID = Deno.env.get("R2_ACCOUNT_ID") ?? "b5c1d2e842281d0dc79fa58e1bb6f78f";
const R2_BUCKET = Deno.env.get("R2_BUCKET_NAME") ?? "castdoo-media";
const R2_ACCESS_KEY_ID = Deno.env.get("R2_ACCESS_KEY_ID") ?? "";
const R2_SECRET_ACCESS_KEY = Deno.env.get("R2_SECRET_ACCESS_KEY") ?? "";
const r2 = R2_ACCESS_KEY_ID && R2_SECRET_ACCESS_KEY
  ? new S3Client({
      region: "auto",
      endpoint: "https://" + R2_ACCOUNT_ID + ".r2.cloudflarestorage.com",
      forcePathStyle: true,
      credentials: { accessKeyId: R2_ACCESS_KEY_ID, secretAccessKey: R2_SECRET_ACCESS_KEY }
    })
  : null;

function discoveryDb() {
  if (!neon) throw new Error("NEON_NOT_CONFIGURED");
  return neon;
}
function discoveryR2() {
  if (!r2) throw new Error("R2_NOT_CONFIGURED");
  return r2;
}
async function signDiscoveryMedia(key: string) {
  return await getSignedUrl(discoveryR2(), new GetObjectCommand({ Bucket: R2_BUCKET, Key: key }), { expiresIn: 3600 });
}
async function hydrateDiscoveryRows(rows: any[]) {
  if (!rows.length) return [];
  const authorIds = [...new Set(rows.map((row: any) => row.author_profile_id).filter(Boolean))];
  const { data: profiles, error } = authorIds.length
    ? await admin.from("profiles").select("id,public_id,username,display_name,avatar_url,banner_id,avatar_id").in("id", authorIds)
    : { data: [], error: null };
  if (error) throw error;
  const profileMap = new Map((profiles ?? []).map((profile: any) => [profile.id, profile]));
  return await Promise.all(rows.map(async (row: any) => ({
    ...row,
    author: profileMap.get(row.author_profile_id) ?? null,
    media_url: row.media_object_key ? await signDiscoveryMedia(row.media_object_key) : row.media_url ?? null,
    thumbnail_url: row.thumbnail_object_key ? await signDiscoveryMedia(row.thumbnail_object_key) : null,
    like_count: Number(row.like_count ?? 0),
    reply_count: Number(row.reply_count ?? 0),
    liked_by_me: Boolean(row.liked_by_me)
  })));
}


async function requireDiscoveryAccess(caller: Awaited<ReturnType<typeof verifyCaller>>) {
  if (!caller.email || !caller.emailVerified) throw new Error("DISCOVERY_EMAIL_UNVERIFIED");
  const db = discoveryDb();
  const settings = await db.unsafe("select access_mode from public.discovery_settings where id = true limit 1");
  const mode = settings[0]?.access_mode ?? "private";
  if (mode === "public") return;
  const allowed = await db.unsafe("select email from public.discovery_allowed_emails where lower(email) = $1 limit 1", [caller.email.trim().toLowerCase()]);
  if (!allowed.length) throw new Error("DISCOVERY_ACCESS_DENIED");
}

async function runDiscoveryAdmin(action: string, input: Record<string, unknown>, caller: Awaited<ReturnType<typeof verifyCaller>>) {
  if (caller.provider !== "firebase" || !caller.isAdmin || !caller.emailVerified) throw new Error("ADMIN_REQUIRED");
  const db = discoveryDb();
  const audit = async (event: string, target: string, details: Record<string, unknown> = {}) => {
    try {
      await db.unsafe(
        "insert into public.discovery_audit_logs (id, actor, action, target_id, details) values (nextval('public.discovery_audit_logs_id_seq'), $1, $2, $3, $4::jsonb)",
        [caller.email || caller.subject, event, target, JSON.stringify(details)]
      );
    } catch (error) {
      console.error("discovery_admin_audit_failed", error instanceof Error ? error.message : "unknown");
    }
  };
  if (action === "admin_discovery_get") {
    const [settings, emails] = await Promise.all([
      db.unsafe("select access_mode, updated_at from public.discovery_settings where id = true limit 1"),
      db.unsafe("select email, added_at, added_by from public.discovery_allowed_emails order by added_at desc limit 500")
    ]);
    return { access_mode: settings[0]?.access_mode ?? "private", emails };
  }
  if (action === "admin_discovery_set_mode") {
    const mode = clean(input.access_mode, 10);
    if (mode !== "private" && mode !== "public") throw new Error("INVALID_DISCOVERY_MODE");
    const rows = await db.unsafe(
      "insert into public.discovery_settings (id, access_mode, updated_at) values (true, $1, now()) on conflict (id) do update set access_mode = excluded.access_mode, updated_at = now() returning access_mode",
      [mode]
    );
    await audit("discovery.access_mode.updated", "discovery", { access_mode: mode });
    return { access_mode: rows[0]?.access_mode ?? mode };
  }
  if (action === "admin_discovery_add_email") {
    const email = clean(input.email, 254).toLowerCase();
    if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) throw new Error("INVALID_DISCOVERY_EMAIL");
    const inserted = await db.unsafe(
      "insert into public.discovery_allowed_emails (email, added_by) values ($1, $2) on conflict (email) do nothing returning email",
      [email, caller.email]
    );
    if (inserted.length) await audit("discovery.email.added", email);
    return { email };
  }
  if (action === "admin_discovery_remove_email") {
    const email = clean(input.email, 254).toLowerCase();
    if (!email || email.length > 254) throw new Error("INVALID_DISCOVERY_EMAIL");
    const removed = await db.unsafe("delete from public.discovery_allowed_emails where email = $1 returning email", [email]);
    if (removed.length) await audit("discovery.email.removed", email);
    return { removed: removed.length > 0, email };
  }
  throw new Error("UNKNOWN_ACTION");
}


async function runSocial(action: string, input: Record<string, unknown>, caller: Awaited<ReturnType<typeof verifyCaller>>) {
  const me = await profileFor(caller);
  if (action.startsWith("discovery_")) await requireDiscoveryAccess(caller);

  if (action === "discovery_my_profile") {
    return { profile: {
      id: me.id, public_id: me.public_id, username: me.username,
      display_name: me.display_name, avatar_url: me.avatar_url,
      avatar_id: me.avatar_id, banner_id: me.banner_id
    } };
  }
  if (action === "discovery_media_access") return { allowed: true, profile_id: me.id };

  if (action === "discovery_feed") {
    const db = discoveryDb();
    const limit = 10;
    const queryTerm = clean(input.query, 100);
    const safeTerm = queryTerm.replace(/[%_,()]/g, "").trim();
    const mode = clean(input.mode, 20).toLowerCase() === "latest" ? "latest" : "for_you";
    let cursor: Record<string, unknown> = {};
    if (typeof input.cursor === "string" && input.cursor) {
      try { cursor = JSON.parse(input.cursor) as Record<string, unknown>; } catch { throw new Error("INVALID_FEED_CURSOR"); }
    } else if (input.cursor && typeof input.cursor === "object") cursor = input.cursor as Record<string, unknown>;
    const asOf = typeof cursor.as_of === "string" && Number.isFinite(Date.parse(cursor.as_of))
      ? new Date(cursor.as_of).toISOString() : new Date().toISOString();
    const cursorScore = cursor.score === undefined || cursor.score === null ? null : Number(cursor.score);
    const cursorCreatedAt = typeof cursor.created_at === "string" ? cursor.created_at : null;
    const cursorId = typeof cursor.id === "string" ? cursor.id : null;
    if (cursorScore !== null && (!Number.isFinite(cursorScore) || !cursorCreatedAt || !cursorId)) throw new Error("INVALID_FEED_CURSOR");

    const [followRows, blockResult, nameRows, usernameRows] = await Promise.all([
      mode === "for_you"
        ? admin.from("profile_follows").select("followed_profile_id").eq("follower_profile_id", me.id).limit(10000)
        : Promise.resolve({ data: [], error: null }),
      admin.from("profile_blocks").select("blocker_profile_id,blocked_profile_id")
        .or("and(blocker_profile_id.eq." + me.id + ",blocked_profile_id.neq." + me.id + "),and(blocked_profile_id.eq." + me.id + ",blocker_profile_id.neq." + me.id + ")").limit(10000),
      safeTerm ? admin.from("profiles").select("id").ilike("display_name", "%" + safeTerm + "%").limit(500) : Promise.resolve({ data: [], error: null }),
      safeTerm ? admin.from("profiles").select("id").ilike("username", "%" + safeTerm + "%").limit(500) : Promise.resolve({ data: [], error: null })
    ]);
    for (const result of [followRows, blockResult, nameRows, usernameRows]) if (result.error) throw result.error;
    const followedIds = (followRows.data ?? []).map((row: any) => row.followed_profile_id);
    const blockedIds = (blockResult.data ?? []).map((row: any) =>
      row.blocker_profile_id === me.id ? row.blocked_profile_id : row.blocker_profile_id
    );
    const matchedAuthorIds = [...new Set([
      ...(nameRows.data ?? []).map((row: any) => row.id),
      ...(usernameRows.data ?? []).map((row: any) => row.id)
    ])];

    const feedSql = [
      "with base as (",
      "  select p.id, p.author_profile_id, p.parent_post_id, p.repost_of, p.body, p.media_url,",
      "    p.media_object_key, p.media_type, p.media_mime_type, p.media_size_bytes, p.thumbnail_object_key,",
      "    p.created_at, p.edited_at, coalesce(l.like_count, 0)::bigint as like_count,",
      "    coalesce(r.reply_count, 0)::bigint as reply_count, coalesce(l.mine, false) as liked_by_me,",
      "    (p.author_profile_id = any($5::uuid[])) as author_followed, i.last_viewed_at,",
      "    coalesce(i.total_dwell_ms, 0)::bigint as total_dwell_ms",
      "  from public.discovery_posts p",
      "  left join lateral (select count(*) as like_count, bool_or(x.profile_id = $1::uuid) as mine",
      "    from public.discovery_post_likes x where x.post_id = p.id) l on true",
      "  left join lateral (select count(*) as reply_count from public.discovery_posts x",
      "    where x.parent_post_id = p.id and x.deleted_at is null) r on true",
      "  left join public.discovery_post_impressions i on i.profile_id = $1::uuid and i.post_id = p.id",
      "  where p.deleted_at is null and p.parent_post_id is null",
      "    and ($2::text = '' or position(lower($2::text) in lower(p.body)) > 0 or p.author_profile_id = any($7::uuid[]))",
      "    and not (p.author_profile_id = any($6::uuid[]))",
      "), scored as (",
      "  select base.*, case when lower(coalesce($3::text, 'for_you')) = 'latest'",
      "    then extract(epoch from base.created_at)::numeric",
      "    else ((1.0 / (1.0 + greatest(0, extract(epoch from ($4::timestamptz - base.created_at)) / 3600.0) / 30.0))",
      "      + (ln(1.0 + (base.like_count * 2.0) + (base.reply_count * 3.0)) * 0.11)",
      "      + (case when base.author_followed then 0.42 else 0 end)",
      "      + (case when base.author_profile_id = $1::uuid then 0.08 else 0 end)",
      "      - (case when base.last_viewed_at > $4::timestamptz - interval '24 hours'",
      "          then case when base.total_dwell_ms >= 8000 then 0.34 else 0.18 end else 0 end)",
      "      + ((abs(hashtext(base.author_profile_id::text || date_trunc('day', $4::timestamptz)::text)) % 1000)::numeric / 100000.0)",
      "    )::numeric end as raw_score from base",
      "), diversified as (",
      "  select scored.*, (raw_score / (1.0 + (row_number() over (partition by author_profile_id",
      "    order by raw_score desc, created_at desc, id desc) - 1) * 0.28))::numeric as ranked_score",
      "  from scored",
      ")",
      "select d.id, d.author_profile_id, d.parent_post_id, d.repost_of, d.body, d.media_url,",
      "  d.media_object_key, d.media_type, d.media_mime_type, d.media_size_bytes, d.thumbnail_object_key,",
      "  d.created_at, d.edited_at, d.like_count, d.reply_count, d.liked_by_me, d.ranked_score as score",
      "from diversified d where $8::numeric is null or (d.ranked_score, d.created_at, d.id) < ($8::numeric, $9::timestamptz, $10::uuid)",
      "order by d.ranked_score desc, d.created_at desc, d.id desc limit greatest(1, least($11::integer, 30))"
    ].join("\n");
    const rows = await db.unsafe(feedSql, [
      me.id, queryTerm, mode, asOf, followedIds, blockedIds, matchedAuthorIds,
      cursorScore, cursorCreatedAt, cursorId, limit + 1
    ]);
    const hasMore = rows.length > limit;
    const pageRows = rows.slice(0, limit);
    if (!pageRows.length) return { posts: [], has_more: false, next_cursor: null, mode, query: queryTerm };
    const posts = await hydrateDiscoveryRows(pageRows);
    const last = pageRows[pageRows.length - 1] as any;
    const nextCursor = hasMore ? JSON.stringify({
      as_of: asOf, score: Number(last.score), created_at: last.created_at, id: last.id
    }) : null;
    return { posts, has_more: hasMore, next_cursor: nextCursor, mode, query: queryTerm };
  }

  if (action === "discovery_profile_posts") {
    const db = discoveryDb();
    const page = Math.max(0, Math.min(10000, Number(input.page) || 0));
    const limit = 10;
    const profileId = clean(input.profile_id, 36) || null;
    const rows = await db.unsafe(
      "select p.id, p.author_profile_id, p.parent_post_id, p.repost_of, p.body, p.media_url, p.media_object_key, p.media_type, p.media_mime_type, p.media_size_bytes, p.thumbnail_object_key, p.created_at, p.edited_at, " +
      "coalesce(l.like_count,0)::bigint as like_count, coalesce(r.reply_count,0)::bigint as reply_count, coalesce(l.mine,false) as liked_by_me " +
      "from public.discovery_posts p " +
      "left join lateral (select count(*) as like_count, bool_or(x.profile_id=$2::uuid) as mine from public.discovery_post_likes x where x.post_id=p.id) l on true " +
      "left join lateral (select count(*) as reply_count from public.discovery_posts x where x.parent_post_id=p.id and x.deleted_at is null) r on true " +
      "where p.deleted_at is null and p.parent_post_id is null and ($3::uuid is null or p.author_profile_id=$3::uuid) " +
      "order by p.created_at desc, p.id desc offset $1::integer limit $4::integer",
      [page * limit, me.id, profileId, limit]
    );
    return { posts: await hydrateDiscoveryRows(rows), has_more: rows.length === limit };
  }

  if (action === "discovery_impressions") {
    const db = discoveryDb();
    const postIds = Array.isArray(input.post_ids)
      ? [...new Set(input.post_ids.slice(0, 20).map((id: unknown) => clean(id, 36)).filter((id: string) => /^[0-9a-f-]{36}$/i.test(id)))]
      : [];
    if (!postIds.length) return { recorded: 0 };
    const dwellMs = Math.max(0, Math.min(30000, Number(input.dwell_ms) || 0));
    await db.unsafe(
      "insert into public.discovery_post_impressions (profile_id, post_id, last_viewed_at, view_count, total_dwell_ms) " +
      "select $1::uuid, p.post_id, now(), 1, $3::integer from unnest($2::uuid[]) as p(post_id) " +
      "where exists (select 1 from public.discovery_posts d where d.id=p.post_id and d.deleted_at is null and d.parent_post_id is null) " +
      "on conflict (profile_id, post_id) do update set last_viewed_at=excluded.last_viewed_at, " +
      "view_count=public.discovery_post_impressions.view_count+1, " +
      "total_dwell_ms=least(300000, public.discovery_post_impressions.total_dwell_ms+excluded.total_dwell_ms)",
      [me.id, postIds, dwellMs]
    );
    return { recorded: postIds.length };
  }

  if (action === "discovery_replies") {
    const db = discoveryDb();
    const parent = clean(input.post_id, 36);
    if (!parent) throw new Error("INVALID_POST");
    const rows = await db.unsafe(
      "select id, author_profile_id, parent_post_id, body, media_url, media_object_key, media_type, media_mime_type, media_size_bytes, thumbnail_object_key, created_at, edited_at " +
      "from public.discovery_posts where parent_post_id=$1::uuid and deleted_at is null order by created_at asc limit 100",
      [parent]
    );
    return { replies: await hydrateDiscoveryRows(rows) };
  }

  if (action === "discovery_create_post" || action === "discovery_reply") {
    const db = discoveryDb();
    const body = clean(input.body, 2000);
    const parent = action === "discovery_reply" ? clean(input.post_id, 36) : "";
    const mediaUrl = action === "discovery_create_post" ? clean(input.media_url, 1000) : "";
    let objectKey: string | null = null;
    let legacyMediaUrl: string | null = null;
    let mediaType: string | null = null;
    let mediaMimeType: string | null = null;
    let mediaSizeBytes: number | null = null;

    if (mediaUrl.startsWith("r2://")) {
      objectKey = mediaUrl.slice(5);
      const allowedKey = new RegExp("^discovery/" + me.id + "/[0-9a-f-]{36}\\.(jpg|jpeg|png|webp|gif|mp4|webm)$", "i");
      if (!allowedKey.test(objectKey)) throw new Error("INVALID_POST");
      const head = await discoveryR2().send(new HeadObjectCommand({ Bucket: R2_BUCKET, Key: objectKey }));
      mediaMimeType = String(head.ContentType ?? "").toLowerCase();
      mediaSizeBytes = Number(head.ContentLength ?? 0);
      const isImage = ["image/jpeg", "image/png", "image/webp", "image/gif"].includes(mediaMimeType);
      const isVideo = ["video/mp4", "video/webm"].includes(mediaMimeType);
      if ((!isImage && !isVideo) || mediaSizeBytes <= 0 ||
          mediaSizeBytes > (isVideo ? 100 * 1024 * 1024 : 15 * 1024 * 1024)) throw new Error("INVALID_POST");
      mediaType = isVideo ? "video" : "image";
    } else if (mediaUrl) {
      const validLegacy = /^https:\/\/(?:castdoo-media-api|castdoo-data-api)\.castdoo-dc\.workers\.dev\/v1\/discovery\/[0-9a-f-]{36}(?:\?type=(?:image(?:\/|%2f)(?:jpeg|png|webp|gif)|video(?:\/|%2f)(?:mp4|webm)))?$/i.test(mediaUrl);
      if (!validLegacy) throw new Error("INVALID_POST");
      legacyMediaUrl = mediaUrl;
    }
    if ((!body && !mediaUrl) || (action === "discovery_reply" && (!body || !parent))) throw new Error("INVALID_POST");

    if (parent) {
      const targetRows = await db.unsafe("select id, author_profile_id from public.discovery_posts where id=$1::uuid and deleted_at is null limit 1", [parent]);
      const target = targetRows[0];
      if (!target) throw new Error("POST_NOT_FOUND");
      const { data: blocked, error: blockError } = await admin.from("profile_blocks").select("blocker_profile_id")
        .or("and(blocker_profile_id.eq." + me.id + ",blocked_profile_id.eq." + target.author_profile_id + "),and(blocker_profile_id.eq." + target.author_profile_id + ",blocked_profile_id.eq." + me.id + ")").limit(1);
      if (blockError) throw blockError;
      if (blocked?.length) throw new Error("USER_BLOCKED");
    }
    const inserted = await db.unsafe(
      "insert into public.discovery_posts (id, author_profile_id, parent_post_id, body, media_url, media_object_key, media_type, media_mime_type, media_size_bytes) " +
      "values (gen_random_uuid(), $1::uuid, $2::uuid, $3, $4, $5, $6, $7, $8) returning id, author_profile_id, parent_post_id, repost_of, body, media_url, media_object_key, media_type, media_mime_type, media_size_bytes, thumbnail_object_key, created_at, edited_at",
      [me.id, parent || null, body || "", legacyMediaUrl, objectKey, mediaType, mediaMimeType, mediaSizeBytes]
    );
    const post = inserted[0];
    return { post: {
      ...post,
      media_url: objectKey ? await signDiscoveryMedia(objectKey) : legacyMediaUrl,
      author: { id: me.id, display_name: me.display_name, username: me.username, avatar_url: me.avatar_url },
      like_count: 0, reply_count: 0, liked_by_me: false
    } };
  }

  if (action === "discovery_like" || action === "discovery_unlike") {
    const db = discoveryDb();
    const postId = clean(input.post_id, 36);
    if (!postId) throw new Error("INVALID_POST");
    if (action === "discovery_like") {
      await db.unsafe("insert into public.discovery_post_likes (post_id, profile_id) values ($1::uuid, $2::uuid) on conflict (post_id, profile_id) do nothing", [postId, me.id]);
    } else {
      await db.unsafe("delete from public.discovery_post_likes where post_id=$1::uuid and profile_id=$2::uuid", [postId, me.id]);
    }
    const counts = await db.unsafe("select count(*)::bigint as like_count from public.discovery_post_likes where post_id=$1::uuid", [postId]);
    return { liked: action === "discovery_like", like_count: Number(counts[0]?.like_count ?? 0) };
  }

  if (action === "discovery_delete_post") {
    const db = discoveryDb();
    const postId = clean(input.post_id, 36);
    const rows = await db.unsafe(
      "update public.discovery_posts set deleted_at=now() where id=$1::uuid and author_profile_id=$2::uuid and deleted_at is null returning media_object_key",
      [postId, me.id]
    );
    if (!rows.length) throw new Error("POST_NOT_FOUND");
    if (rows[0].media_object_key) {
      try { await discoveryR2().send(new DeleteObjectCommand({ Bucket: R2_BUCKET, Key: rows[0].media_object_key })); }
      catch (error) { console.error("discovery_media_delete_failed", error instanceof Error ? error.message : "unknown"); }
    }
    return { deleted: true };
  }

  if (action === "discovery_report_post") {
    const db = discoveryDb();
    const postId = clean(input.post_id, 36), reason = clean(input.reason, 80), details = clean(input.details, 1000);
    if (!postId || !reason) throw new Error("INVALID_POST_REPORT");
    try {
      const rows = await db.unsafe(
        "insert into public.discovery_post_reports (id, post_id, reporter_profile_id, reason, details) values (gen_random_uuid(), $1::uuid, $2::uuid, $3, $4) returning id, status, created_at",
        [postId, me.id, reason, details]
      );
      return { report: rows[0] };
    } catch (error) {
      if ((error as any)?.code === "23505") throw new Error("POST_ALREADY_REPORTED");
      throw error;
    }
  }

  if (action === "sync_profile") {
    const allowedBanners = new Set(["castdoo","sunrise","ocean","aurora","dusk","mint","berry","graphite","neon","galaxy","gold","holo"]);
    const allowedAvatars = new Set(["photo","robo","kitty","ghosty","foxy","pandy","alien","astro","ninja","octo"]);
    const patch: Record<string, string> = {};
    if (Object.prototype.hasOwnProperty.call(input, "banner_id")) {
      const bannerId = clean(input.banner_id, 24);
      if (!allowedBanners.has(bannerId)) throw new Error("INVALID_PROFILE_STYLE");
      patch.banner_id = bannerId;
    }
    if (Object.prototype.hasOwnProperty.call(input, "avatar_id")) {
      const avatarId = clean(input.avatar_id, 24);
      if (!allowedAvatars.has(avatarId)) throw new Error("INVALID_PROFILE_STYLE");
      patch.avatar_id = avatarId;
    }
    let profile = me;
    if (Object.keys(patch).length) {
      const { data, error } = await admin.from("profiles").update(patch).eq("id", me.id).select("*").single();
      if (error) throw error;
      profile = data;
    }
    return { profile: {
      id: profile.id, auth_provider: profile.auth_provider, public_id: profile.public_id,
      username: profile.username, display_name: profile.display_name,
      banner_id: profile.banner_id ?? "castdoo", avatar_id: profile.avatar_id ?? "photo"
    } };
  }

  const publicProfileFields = "id,auth_provider,public_id,username,display_name,avatar_url,bio,banner_id,avatar_id,followers_count,following_count,dm_enabled";

  async function withFollowState(rows: any[]) {
    const ids = rows.map(row => row.id).filter((id: string) => id && id !== me.id);
    if (!ids.length) return rows;
    const [following, followers] = await Promise.all([
      admin.from("profile_follows").select("followed_profile_id").eq("follower_profile_id", me.id).in("followed_profile_id", ids),
      admin.from("profile_follows").select("follower_profile_id").eq("followed_profile_id", me.id).in("follower_profile_id", ids)
    ]);
    if (following.error) throw following.error;
    if (followers.error) throw followers.error;
    const followingSet = new Set((following.data ?? []).map((row: any) => row.followed_profile_id));
    const followerSet = new Set((followers.data ?? []).map((row: any) => row.follower_profile_id));
    return rows.map(row => ({ ...row, is_following: followingSet.has(row.id), follows_you: followerSet.has(row.id) }));
  }

  if (action === "social_summary") {
    const month = new Date();
    const monthKey = new Date(Date.UTC(month.getUTCFullYear(), month.getUTCMonth(), 1)).toISOString().slice(0, 10);
    return { profile: {
      id: me.id, auth_provider: me.auth_provider, public_id: me.public_id,
      username: me.username, display_name: me.display_name, avatar_url: me.avatar_url,
      bio: me.bio ?? "", banner_id: me.banner_id ?? "castdoo", avatar_id: me.avatar_id ?? "photo",
      followers_count: me.followers_count ?? 0, following_count: me.following_count ?? 0,
      dm_enabled: me.dm_enabled ?? false,
      name_changes_remaining: Math.max(0, 2 - (me.name_change_month === monthKey ? me.name_change_count ?? 0 : 0)),
      bio_changes_remaining: Math.max(0, 5 - (me.bio_change_month === monthKey ? me.bio_change_count ?? 0 : 0))
    } };
  }

  if (action === "search") {
    const term = clean(input.query, 64);
    if (term.length < 2) throw new Error("SEARCH_TOO_SHORT");
    let query = admin.from("profiles").select(publicProfileFields).neq("id", me.id).limit(20);
    if (/^[A-Z0-9]{5,7}$/i.test(term)) query = query.eq("public_id", term.toUpperCase());
    else if (term.startsWith("@") && /^[a-zA-Z0-9_.]{3,24}$/.test(term.slice(1))) query = query.ilike("username", term.slice(1));
    else query = query.ilike("display_name", `%${term.replace(/[%_,()]/g, "")}%`);
    const { data, error } = await query;
    if (error) throw error;
    return { profiles: await withFollowState(data ?? []) };
  }

  if (action === "suggestions") {
    const { data, error } = await admin.from("profiles").select(publicProfileFields)
      .neq("id", me.id).order("followers_count", { ascending: false }).limit(12);
    if (error) throw error;
    return { profiles: await withFollowState(data ?? []) };
  }

  if (action === "followers" || action === "following") {
    const page = Math.max(0, Math.min(1000, Number(input.page) || 0));
    const limit = 30;
    const column = action === "followers" ? "follower_profile_id" : "followed_profile_id";
    const targetColumn = action === "followers" ? "followed_profile_id" : "follower_profile_id";
    const { data: links, error } = await admin.from("profile_follows").select("follower_profile_id,followed_profile_id,created_at")
      .eq(targetColumn, me.id).order("created_at", { ascending: false }).range(page * limit, page * limit + limit);
    if (error) throw error;
    const ids = (links ?? []).slice(0, limit).map((row: any) => row[column]).filter(Boolean);
    if (!ids.length) return { profiles: [], has_more: false };
    const { data, error: profileError } = await admin.from("profiles").select(publicProfileFields).in("id", ids);
    if (profileError) throw profileError;
    const ordered = ids.map(id => (data ?? []).find((row: any) => row.id === id)).filter(Boolean);
    return { profiles: await withFollowState(ordered), has_more: (links ?? []).length > limit };
  }

  if (action === "follow" || action === "unfollow") {
    const target = clean(input.target_profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const { data: blocked, error: blockError } = await admin.from("profile_blocks").select("blocker_profile_id")
      .or(`and(blocker_profile_id.eq.${me.id},blocked_profile_id.eq.${target}),and(blocker_profile_id.eq.${target},blocked_profile_id.eq.${me.id})`).limit(1);
    if (blockError) throw blockError;
    if (blocked?.length) throw new Error("USER_BLOCKED");
    if (action === "follow") {
      const { error } = await admin.from("profile_follows").insert({ follower_profile_id: me.id, followed_profile_id: target });
      if (error && error.code !== "23505") throw error;
    } else {
      const { error } = await admin.from("profile_follows").delete()
        .eq("follower_profile_id", me.id).eq("followed_profile_id", target);
      if (error) throw error;
    }
    const { data: counts, error: countError } = await admin.from("profiles").select("followers_count,following_count")
      .eq("id", me.id).single();
    if (countError) throw countError;
    return { following: action === "follow", ...counts };
  }

  if (action === "social_connection_check") {
    const targets = Array.isArray(input.target_ids)
      ? [...new Set(input.target_ids.map((value: unknown) => clean(value, 36)).filter((value: string) => value && value !== me.id))].slice(0, 100)
      : [];
    if (!targets.length) return { allowed_ids: [] };
    const [outgoing, incoming] = await Promise.all([
      admin.from("profile_follows").select("followed_profile_id").eq("follower_profile_id", me.id).in("followed_profile_id", targets),
      admin.from("profile_follows").select("follower_profile_id").eq("followed_profile_id", me.id).in("follower_profile_id", targets)
    ]);
    if (outgoing.error) throw outgoing.error;
    if (incoming.error) throw incoming.error;
    const allowed = new Set([
      ...(outgoing.data ?? []).map((row: any) => row.followed_profile_id),
      ...(incoming.data ?? []).map((row: any) => row.follower_profile_id)
    ]);
    return { allowed_ids: targets.filter(id => allowed.has(id)) };
  }

  if (action === "message_access") {
    const target = clean(input.target_profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const [{ data: recipient, error: recipientError }, { data: blocked, error: blockError }] = await Promise.all([
      admin.from("profiles").select("dm_enabled").eq("id", target).maybeSingle(),
      admin.from("profile_blocks").select("blocker_profile_id")
        .or(`and(blocker_profile_id.eq.${me.id},blocked_profile_id.eq.${target}),and(blocker_profile_id.eq.${target},blocked_profile_id.eq.${me.id})`).limit(1)
    ]);
    if (recipientError) throw recipientError;
    if (blockError) throw blockError;
    if (!recipient) throw new Error("INVALID_TARGET");
    if (blocked?.length) return { allowed: false, reason: "USER_BLOCKED" };
    if (!recipient.dm_enabled) return { allowed: false, reason: "DM_DISABLED" };
    const { data: relation, error: relationError } = await admin.from("profile_follows").select("follower_profile_id")
      .or(`and(follower_profile_id.eq.${me.id},followed_profile_id.eq.${target}),and(follower_profile_id.eq.${target},followed_profile_id.eq.${me.id})`).limit(1);
    if (relationError) throw relationError;
    return { allowed: Boolean(relation?.length), reason: relation?.length ? "" : "FOLLOW_REQUIRED" };
  }

  if (action === "message_contacts") {
    const [outgoing, incoming] = await Promise.all([
      admin.from("profile_follows").select("followed_profile_id").eq("follower_profile_id", me.id).limit(500),
      admin.from("profile_follows").select("follower_profile_id").eq("followed_profile_id", me.id).limit(500)
    ]);
    if (outgoing.error) throw outgoing.error;
    if (incoming.error) throw incoming.error;
    const ids = [...new Set([
      ...(outgoing.data ?? []).map((row: any) => row.followed_profile_id),
      ...(incoming.data ?? []).map((row: any) => row.follower_profile_id)
    ])];
    if (!ids.length) return { contacts: [] };
    const { data, error } = await admin.from("profiles").select(publicProfileFields).in("id", ids).eq("dm_enabled", true).limit(500);
    if (error) throw error;
    return { contacts: data ?? [] };
  }

  if (action === "set_dm_enabled") {
    const enabled = input.enabled === true;
    const { data, error } = await admin.from("profiles").update({ dm_enabled: enabled })
      .eq("id", me.id).select("dm_enabled").single();
    if (error) throw error;
    return { dm_enabled: data.dm_enabled };
  }

  if (action === "update_profile") {
    const displayName = Object.prototype.hasOwnProperty.call(input, "display_name") ? clean(input.display_name, 60) : null;
    const username = Object.prototype.hasOwnProperty.call(input, "username") ? clean(input.username, 24).toLowerCase() : null;
    const bio = Object.prototype.hasOwnProperty.call(input, "bio") ? clean(input.bio, 120) : null;
    const { data, error } = await admin.rpc("castdoo_update_profile", {
      p_profile_id: me.id, p_display_name: displayName, p_username: username, p_bio: bio
    });
    if (error) throw new Error(error.message || "PROFILE_UPDATE_FAILED");
    return { profile: data };
  }

  if (action === "send_message" || action === "messages") throw new Error("CHAT_MIGRATED");

  if (action === "send_message") {
    const target = clean(input.to_profile_id, 36);
    const body = clean(input.body, 8000);
    if (!target || !body || target === me.id) throw new Error("INVALID_MESSAGE");
    const { data: blocked } = await admin.from("profile_blocks").select("blocker_profile_id").or(`and(blocker_profile_id.eq.${me.id},blocked_profile_id.eq.${target}),and(blocker_profile_id.eq.${target},blocked_profile_id.eq.${me.id})`).limit(1);
    if (blocked?.length) throw new Error("USER_BLOCKED");
    const access = await checkMessageAccess(me.id, target);
    if (!access.allowed) throw new Error(access.reason || "MESSAGE_NOT_ALLOWED");
    const { data, error } = await admin.from("direct_messages").insert({ sender_profile_id: me.id, recipient_profile_id: target, body }).select().single();
    if (error) throw error;
    return { message: data };
  }

  if (action === "messages") {
    const other = clean(input.other_profile_id, 36);
    if (!other || other === me.id) throw new Error("INVALID_CONVERSATION");
    const access = await checkMessageAccess(me.id, other);
    if (!access.allowed) throw new Error(access.reason || "MESSAGE_NOT_ALLOWED");
    const [a,b] = await Promise.all([
      admin.from("direct_messages").select("*").eq("sender_profile_id", me.id).eq("recipient_profile_id", other).order("created_at", {ascending:false}).limit(50),
      admin.from("direct_messages").select("*").eq("sender_profile_id", other).eq("recipient_profile_id", me.id).order("created_at", {ascending:false}).limit(50),
    ]);
    if (a.error) throw a.error;
    if (b.error) throw b.error;
    const messages = [...(a.data ?? []), ...(b.data ?? [])].sort((x,y) => new Date(x.created_at).getTime()-new Date(y.created_at).getTime()).slice(-50);
    await admin.from("direct_messages").update({read_at:new Date().toISOString()}).eq("sender_profile_id", other).eq("recipient_profile_id", me.id).is("read_at", null);
    return { messages };
  }

  if (action === "presence") {
    const status = ["online","away","offline"].includes(String(input.status)) ? String(input.status) : "online";
    const { data, error } = await admin.from("user_presence").upsert({ profile_id: me.id, status, last_seen_at: new Date().toISOString() }).select().single();
    if (error) throw error;
    return { presence: data };
  }

  if (action === "report") {
    const target = clean(input.target_profile_id, 36);
    const reason = clean(input.reason, 80);
    const details = clean(input.details, 1000);
    const source = clean(input.source, 40);
    const targetName = clean(input.target_name, 80);
    if (!target || target === me.id || !reason) throw new Error("INVALID_REPORT");
    const { data: recipient, error: recipientError } = await admin.from("profiles").select("id").eq("id", target).maybeSingle();
    if (recipientError) throw recipientError;
    if (!recipient) throw new Error("INVALID_TARGET");
    const since = new Date(Date.now() - 60 * 60 * 1000).toISOString();
    const { data: recent, error: rateError } = await admin.from("user_reports").select("id").eq("reporter_profile_id", me.id).gte("created_at", since).limit(6);
    if (rateError) throw rateError;
    if ((recent?.length ?? 0) >= 5) throw new Error("REPORT_RATE_LIMITED");
    const { data, error } = await admin.from("user_reports").insert({
      reporter_profile_id: me.id, target_profile_id: target, target_name: targetName,
      source, reason, details
    }).select("id,status,created_at").single();
    if (error) throw error;
    return { report: data, message: "Report submitted." };
  }

  if (action === "is_blocked") {
    const target = clean(input.profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const { data, error } = await admin.from("profile_blocks").select("blocked_profile_id")
      .eq("blocker_profile_id", me.id).eq("blocked_profile_id", target).maybeSingle();
    if (error) throw error;
    return { blocked: Boolean(data) };
  }

  if (action === "unblock") {
    const target = clean(input.profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const { data, error } = await admin.from("profile_blocks").delete()
      .eq("blocker_profile_id", me.id).eq("blocked_profile_id", target)
      .select("blocker_profile_id").maybeSingle();
    if (error) throw error;
    return { unblocked: Boolean(data) };
  }

  if (action === "block") {
    const target = clean(input.profile_id, 36);
    if (!target || target === me.id) throw new Error("INVALID_TARGET");
    const { data, error } = await admin.from("profile_blocks").upsert({ blocker_profile_id: me.id, blocked_profile_id: target }).select().single();
    if (error) throw error;
    const [profileLow, profileHigh] = [me.id, target].sort();
    const { error: followError } = await admin.from("profile_follows").delete()
      .or(`and(follower_profile_id.eq.${me.id},followed_profile_id.eq.${target}),and(follower_profile_id.eq.${target},followed_profile_id.eq.${me.id})`);
    if (followError) throw followError;
    return { block: data, followsRemoved: true };
  }

  throw new Error("UNKNOWN_ACTION");
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });

  const requestUrl = new URL(req.url);
  const uploadPath = requestUrl.pathname.endsWith("/media/upload");
  if (req.method === "POST" && uploadPath) {
    try {
      const caller = await verifyCaller(req);
      await requireDiscoveryAccess(caller);
      const me = await profileFor(caller);
      const input = await req.json() as Record<string, unknown>;
      const mime = clean(input.content_type, 100).toLowerCase();
      const sizeBytes = Number(input.size_bytes);
      const isImage = ["image/jpeg", "image/png", "image/webp", "image/gif"].includes(mime);
      const isVideo = ["video/mp4", "video/webm"].includes(mime);
      if (!isImage && !isVideo) return json({ error: "UNSUPPORTED_MEDIA_TYPE", message: "Choose JPG, PNG, WebP, GIF, MP4 or WebM." }, 415);
      const maxBytes = isVideo ? 100 * 1024 * 1024 : 15 * 1024 * 1024;
      if (!Number.isSafeInteger(sizeBytes) || sizeBytes <= 0 || sizeBytes > maxBytes) {
        return json({ error: "MEDIA_TOO_LARGE", message: "The selected file is empty or too large." }, 413);
      }
      const extensionByMime: Record<string, string> = {
        "image/jpeg": "jpg", "image/png": "png", "image/webp": "webp", "image/gif": "gif",
        "video/mp4": "mp4", "video/webm": "webm"
      };
      const objectKey = "discovery/" + me.id + "/" + crypto.randomUUID() + "." + extensionByMime[mime];
      const uploadUrl = await getSignedUrl(discoveryR2(), new PutObjectCommand({
        Bucket: R2_BUCKET, Key: objectKey, ContentType: mime
      }), { expiresIn: 600 });
      return json({
        media_url: "r2://" + objectKey,
        media_object_key: objectKey,
        upload_url: uploadUrl,
        upload_headers: { "Content-Type": mime },
        media_type: isVideo ? "video" : "image",
        media_mime_type: mime,
        media_size_bytes: sizeBytes,
        expires_in: 600
      });
    } catch (error) {
      const code = error instanceof Error ? error.message : "MEDIA_REQUEST_FAILED";
      const status = code === "AUTH_REQUIRED" || code === "INVALID_TOKEN" ? 401
        : code === "DISCOVERY_ACCESS_DENIED" || code === "DISCOVERY_EMAIL_UNVERIFIED" ? 403
        : code === "R2_NOT_CONFIGURED" ? 503 : 400;
      return json({ error: code, message: code }, status);
    }
  }
  if (req.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  try {
    const input = await req.json() as Record<string, unknown>;
    const action = clean(input.action, 40);
    if (action === "challenge") return json(await createSignupChallenge(input, req));
    if (action === "signup") return json(await signup(input, req), 201);
    if (action === "login") return json(await login(input), 200);
    if (action === "creator_profile") {
      const publicId = clean(input.public_id, 7).toUpperCase();
      if (!/^[A-Z0-9]{5,7}$/.test(publicId)) throw new Error("INVALID_CREATOR_ID");
      const { data, error } = await admin.from("profiles")
        .select("id,public_id,username,display_name,avatar_url,bio,banner_id,avatar_id,followers_count,following_count,dm_enabled,created_at")
        .eq("public_id", publicId)
        .maybeSingle();
      if (error) throw error;
      if (!data) throw new Error("CREATOR_NOT_FOUND");
      const authHeader = (req.headers.get("authorization") ?? "").trim();
      if (!authHeader) return json({ profile: data });
      const viewer = await profileFor(await verifyCaller(req));
      if (viewer.id === data.id) return json({ profile: { ...data, is_following: false, follows_you: false, can_message: false } });
      const [outgoing, incoming, blocked] = await Promise.all([
        admin.from("profile_follows").select("followed_profile_id").eq("follower_profile_id", viewer.id).eq("followed_profile_id", data.id).maybeSingle(),
        admin.from("profile_follows").select("follower_profile_id").eq("followed_profile_id", viewer.id).eq("follower_profile_id", data.id).maybeSingle(),
        admin.from("profile_blocks").select("blocker_profile_id")
          .or(`and(blocker_profile_id.eq.${viewer.id},blocked_profile_id.eq.${data.id}),and(blocker_profile_id.eq.${data.id},blocked_profile_id.eq.${viewer.id})`).limit(1)
      ]);
      if (outgoing.error) throw outgoing.error;
      if (incoming.error) throw incoming.error;
      if (blocked.error) throw blocked.error;
      const isFollowing = Boolean(outgoing.data);
      const followsYou = Boolean(incoming.data);
      return json({ profile: {
        ...data, is_following: isFollowing, follows_you: followsYou,
        can_message: Boolean(data.dm_enabled && !blocked.data?.length && (isFollowing || followsYou))
      } });
    }
    const caller = await verifyCaller(req);
    if (action.startsWith("admin_discovery_")) return json(await runDiscoveryAdmin(action, input, caller));
    return json(await runSocial(action, input, caller));
  } catch (error) {
    const code = error instanceof Error ? error.message : "INTERNAL_ERROR";
    const known: Record<string, [number,string]> = {
      NEON_NOT_CONFIGURED:[503,"Discovery database is not configured"], R2_NOT_CONFIGURED:[503,"Media storage is not configured"], MEDIA_TOO_LARGE:[413,"The selected file is too large"], UNSUPPORTED_MEDIA_TYPE:[415,"Unsupported media type"],
      AUTH_REQUIRED:[401,"Sign in required"], ADMIN_REQUIRED:[403,"A verified CastDoo Firebase admin account is required."], INVALID_DISCOVERY_MODE:[400,"Access mode must be private or public."], INVALID_DISCOVERY_EMAIL:[400,"Enter a valid email address."], DISCOVERY_ACCESS_DENIED:[403,"Discovery is currently private. Your email has not been approved yet."], DISCOVERY_EMAIL_UNVERIFIED:[403,"Verify your email before using Discovery."], INVALID_FEED_CURSOR:[400,"The feed cursor is invalid. Refresh Discovery to continue."], INVALID_POST:[400,"Write a post or select a valid post."], POST_NOT_FOUND:[404,"Post not found or unavailable."], INVALID_POST_REPORT:[400,"Choose a valid report reason."], POST_ALREADY_REPORTED:[409,"You already reported this post."], INVALID_TOKEN:[401,"Invalid session"], PROFILE_NOT_READY:[409,"Profile not ready"],
      CHALLENGE_REQUIRED:[400,"Complete the signup security check"], CHALLENGE_INVALID:[400,"Signup security check expired; retry"],
      DEVICE_ID_REQUIRED:[400,"Device registration is required"], RATE_LIMITED:[429,"Too many signup attempts. Try again later."], CAPTCHA_REQUIRED:[400,"Complete the robot check"],
      CAPTCHA_FAILED:[400,"Robot check failed"], INVALID_EMAIL:[400,"Enter a valid email"], INVALID_USERNAME:[400,"Username must be 3–24 letters, numbers, dots or underscores"],
      WEAK_PASSWORD:[400,"Password needs 8+ characters, uppercase, lowercase and a number"], USERNAME_TAKEN:[409,"Username is already taken"],
      INVALID_CREDENTIALS:[401,"Invalid login details"], CREDENTIALS_REQUIRED:[400,"Enter username/email and password"],
      SEARCH_TOO_SHORT:[400,"Enter at least 2 characters"], INVALID_CREATOR_ID:[400,"Invalid CastDoo creator ID"], INVALID_PROFILE_STYLE:[400,"Invalid creator profile style"], CREATOR_NOT_FOUND:[404,"This creator profile could not be found"], INVALID_RECIPIENT:[400,"Invalid friend"], USER_BLOCKED:[403,"This interaction is unavailable"],
      ALREADY_FRIENDS:[409,"You are already friends"], REQUEST_ALREADY_SENT:[409,"Friend request already sent"], INCOMING_REQUEST_EXISTS:[409,"This user has already sent you a request"], FRIEND_LIMIT_REACHED:[409,"Friend limit reached. Remove a friend first."], FRIENDSHIP_NOT_FOUND:[404,"Friendship not found"], FIREBASE_PROFILE_NOT_READY:[409,"Firebase profile is not ready"], FIREBASE_PROFILE_ID_CONFLICT:[409,"Your Firebase CastDoo ID is already linked to another profile"], INVALID_RESPONSE:[400,"Invalid response"], REQUEST_NOT_FOUND:[404,"Friend request not found"],
      CHAT_MIGRATED:[410,"Messaging moved to CastDoo secure chat. Update the app."], INVALID_MESSAGE:[400,"Message is empty or invalid"], NOT_FRIENDS:[403,"Friend system is no longer available"], INVALID_CONVERSATION:[400,"Invalid conversation"],
      FOLLOW_REQUIRED:[403,"You or this creator must follow the other account before messaging"], DM_DISABLED:[403,"This creator has direct messages turned off"], MESSAGE_NOT_ALLOWED:[403,"Direct messaging is not available for this account"],
      INVALID_DISPLAY_NAME:[400,"Display name must be 1–60 characters"], BIO_TOO_LONG:[400,"Bio must be 120 characters or fewer"],
      NAME_CHANGE_LIMIT:[429,"You can change your name or username only twice per month"], BIO_CHANGE_LIMIT:[429,"You can change your bio only five times per month"],
      PROFILE_NOT_FOUND:[404,"Profile not found"],
      INVALID_TARGET:[400,"Invalid user"], INVALID_REPORT:[400,"Select a valid user and report reason"], REPORT_RATE_LIMITED:[429,"Too many reports. Try again later."], UNKNOWN_ACTION:[400,"Unknown action"], ID_ALLOCATION_FAILED:[500,"Could not allocate a CastDoo ID"],
    };
    const [status,message] = known[code] ?? [500,"Request failed"];
    console.error("castdoo-social error", code);
    return json({ error: code, message }, status);
  }
});
