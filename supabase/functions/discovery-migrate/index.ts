import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2.49.8";
import { neon } from "npm:@neondatabase/serverless@1.0.2";
import { createRemoteJWKSet, jwtVerify } from "npm:jose@5.9.6";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const NEON_DATABASE_URL = Deno.env.get("NEON_DATABASE_URL") ?? "";
const FIREBASE_PROJECT_ID = "castdoo";
const ADMIN_EMAILS = ["mranit66@gmail.com", "firegamingugw@gmail.com"];
const firebaseJwks = createRemoteJWKSet(new URL("https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com"));
const admin = createClient(SUPABASE_URL, SERVICE_KEY, { auth: { persistSession: false, autoRefreshToken: false } });

const cors = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Content-Type": "application/json",
};
const json = (body: unknown, status = 200) => new Response(JSON.stringify(body), { status, headers: cors });

async function verifyAdmin(req: Request) {
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\s+/i, "").trim();
  if (!token) throw new Error("AUTH_REQUIRED");
  let email = "";
  let verifiedEmail = false;
  let provider = "";

  try {
    const payload = await jwtVerify(token, firebaseJwks, {
      issuer: `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`,
      audience: FIREBASE_PROJECT_ID,
      algorithms: ["RS256"],
    });
    provider = "firebase";
    email = String(payload.payload.email ?? "").trim().toLowerCase();
    verifiedEmail = payload.payload.email_verified === true;
  } catch {
    const { data, error } = await admin.auth.getUser(token);
    if (error || !data.user) throw new Error("INVALID_TOKEN");
    provider = "supabase";
    email = String(data.user.email ?? "").trim().toLowerCase();
    verifiedEmail = Boolean(data.user.email_confirmed_at);
  }

  if (!verifiedEmail || !ADMIN_EMAILS.includes(email)) throw new Error("ADMIN_REQUIRED");
  return { email, provider };
}

async function readAll(table: string) {
  const all: Record<string, unknown>[] = [];
  for (let offset = 0; ; offset += 1000) {
    const { data, error } = await admin.from(table).select("*").range(offset, offset + 999);
    if (error) throw error;
    all.push(...(data ?? []));
    if (!data || data.length < 1000) break;
    if (offset >= 10000) throw new Error("MIGRATION_ROW_LIMIT");
  }
  return all;
}

async function upsertRows(sql: ReturnType<typeof neon>, table: string, rows: Record<string, unknown>[], columns: string[], conflict: string, updates: string[]) {
  const statement = `INSERT INTO public.${table} (${columns.join(",")}) VALUES (${columns.map((_, i) => "$" + (i + 1)).join(",")}) ON CONFLICT (${conflict}) DO UPDATE SET ${updates.map(c => `${c}=EXCLUDED.${c}`).join(",")}`;
  for (const row of rows) {
    const values = columns.map(c => row[c] ?? null);
    await sql.query(statement, values);
  }
  return rows.length;
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") return new Response("ok", { headers: cors });
  if (req.method !== "POST") return json({ error: "METHOD_NOT_ALLOWED" }, 405);
  try {
    const actor = await verifyAdmin(req);
    if (!NEON_DATABASE_URL) return json({ error: "NEON_DATABASE_URL_NOT_CONFIGURED" }, 503);
    const body = await req.json().catch(() => ({}));
    if (body.confirm !== "MIGRATE_DISCOVERY_COPY") return json({ error: "EXPLICIT_CONFIRMATION_REQUIRED" }, 400);

    const sql = neon(NEON_DATABASE_URL);
    const source = {
      posts: await readAll("discovery_posts"),
      likes: await readAll("discovery_post_likes"),
      reposts: await readAll("discovery_post_reposts"),
      reports: await readAll("discovery_post_reports"),
      impressions: await readAll("discovery_post_impressions"),
      settings: await readAll("discovery_settings"),
      allowed_emails: await readAll("discovery_allowed_emails"),
    };

    // Insert all posts first without self-references. This avoids FK failures
    // when replies/reposts are returned before their parent posts.
    const postRows = source.posts.map(row => ({ ...row, parent_post_id: null, repost_of: null }));
    const copied = {
      posts: await upsertRows(sql, "discovery_posts", postRows,
        ["id","author_profile_id","parent_post_id","repost_of","body","media_url","created_at","edited_at","deleted_at"],
        "id", ["author_profile_id","parent_post_id","repost_of","body","media_url","created_at","edited_at","deleted_at"]),
    };

    // Restore reply/repost links only after every referenced post exists.
    for (const row of source.posts) {
      await sql.query("UPDATE public.discovery_posts SET parent_post_id = $1, repost_of = $2 WHERE id = $3",
        [row.parent_post_id ?? null, row.repost_of ?? null, row.id]);
    }

    copied.likes = await upsertRows(sql, "discovery_post_likes", source.likes,
      ["post_id","profile_id","created_at"], "post_id,profile_id", ["created_at"]);
    copied.reposts = await upsertRows(sql, "discovery_post_reposts", source.reposts,
      ["post_id","profile_id","created_at"], "post_id,profile_id", ["created_at"]);
    copied.reports = await upsertRows(sql, "discovery_post_reports", source.reports,
      ["id","post_id","reporter_profile_id","reason","details","status","created_at"],
      "id", ["post_id","reporter_profile_id","reason","details","status","created_at"]);
    copied.impressions = await upsertRows(sql, "discovery_post_impressions", source.impressions,
      ["profile_id","post_id","last_viewed_at","view_count","total_dwell_ms"],
      "profile_id,post_id", ["last_viewed_at","view_count","total_dwell_ms"]);
    copied.settings = await upsertRows(sql, "discovery_settings", source.settings,
      ["id","access_mode","updated_at"], "id", ["access_mode","updated_at"]);
    copied.allowed_emails = await upsertRows(sql, "discovery_allowed_emails", source.allowed_emails,
      ["email","added_at","added_by"], "email", ["added_at","added_by"]);

    const targetCounts: Record<string, number> = {};
    for (const [key, table] of Object.entries({
      posts:"discovery_posts", likes:"discovery_post_likes", reposts:"discovery_post_reposts",
      reports:"discovery_post_reports", impressions:"discovery_post_impressions",
      settings:"discovery_settings", allowed_emails:"discovery_allowed_emails"
    })) {
      const result = await sql.query(`SELECT count(*)::int AS count FROM public.${table}`);
      targetCounts[key] = Number(result[0]?.count ?? 0);
    }

    const sourceCounts = Object.fromEntries(Object.entries(source).map(([k,v]) => [k,v.length]));
    const matches = Object.entries(sourceCounts).every(([key, count]) => targetCounts[key] === count);
    return json({
      success: matches,
      mode: "copy_only_source_preserved",
      actor,
      source_counts: sourceCounts,
      copied_rows: copied,
      neon_target_counts: targetCounts,
      counts_match: matches,
      legacy_media_urls_preserved: true,
      note: "Metadata only. Media bytes are not moved and the production API is not switched."
    }, matches ? 200 : 409);
  } catch (error) {
    const code = error instanceof Error ? error.message : "MIGRATION_FAILED";
    const status = code === "AUTH_REQUIRED" ? 401 : code === "ADMIN_REQUIRED" ? 403 : code === "INVALID_TOKEN" ? 401 : 500;
    console.error("discovery-migrate error", code);
    return json({ error: code }, status);
  }
});