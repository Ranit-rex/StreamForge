import "jsr:@supabase/functions-js/edge-runtime.d.ts";
import { createClient } from "npm:@supabase/supabase-js@2.49.8";
import { neon } from "npm:@neondatabase/serverless@1.0.2";
import { createRemoteJWKSet, jwtVerify } from "npm:jose@5.9.6";

const SUPABASE_URL = Deno.env.get("SUPABASE_URL")!;
const SERVICE_KEY = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY")!;
const NEON_DATABASE_URL = Deno.env.get("NEON_DATABASE_URL") ?? "";
const FIREBASE_PROJECT_ID = "castdoo";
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
  const token = (req.headers.get("authorization") ?? "").replace(/^Bearer\\s+/i, "").trim();
  if (!token) throw new Error("AUTH_REQUIRED");
  const verified = await jwtVerify(token, firebaseJwks, {
    issuer: `https://securetoken.google.com/${FIREBASE_PROJECT_ID}`,
    audience: FIREBASE_PROJECT_ID,
    algorithms: ["RS256"],
  });
  const email = String(verified.payload.email ?? "").trim().toLowerCase();
  if (verified.payload.admin !== true || verified.payload.email_verified !== true ||
      !["mranit66@gmail.com", "firegamingugw@gmail.com"].includes(email)) {
    throw new Error("ADMIN_REQUIRED");
  }
  return email;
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
  for (const row of rows) await sql.query(statement, columns.map(c => row[c] ?? null));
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

    const copied = {
      posts: await upsertRows(sql, "discovery_posts", source.posts,
        ["id","author_profile_id","parent_post_id","repost_of","body","media_url","created_at","edited_at","deleted_at"],
        "id", ["author_profile_id","parent_post_id","repost_of","body","media_url","created_at","edited_at","deleted_at"]),
      likes: await upsertRows(sql, "discovery_post_likes", source.likes,
        ["post_id","profile_id","created_at"], "post_id,profile_id", ["created_at"]),
      reposts: await upsertRows(sql, "discovery_post_reposts", source.reposts,
        ["post_id","profile_id","created_at"], "post_id,profile_id", ["created_at"]),
      reports: await upsertRows(sql, "discovery_post_reports", source.reports,
        ["id","post_id","reporter_profile_id","reason","details","status","created_at"],
        "id", ["post_id","reporter_profile_id","reason","details","status","created_at"]),
      impressions: await upsertRows(sql, "discovery_post_impressions", source.impressions,
        ["profile_id","post_id","last_viewed_at","view_count","total_dwell_ms"],
        "profile_id,post_id", ["last_viewed_at","view_count","total_dwell_ms"]),
      settings: await upsertRows(sql, "discovery_settings", source.settings,
        ["id","access_mode","updated_at"], "id", ["access_mode","updated_at"]),
      allowed_emails: await upsertRows(sql, "discovery_allowed_emails", source.allowed_emails,
        ["email","added_at","added_by"], "email", ["added_at","added_by"]),
    };

    const targetCounts: Record<string, number> = {};
    for (const [key, table] of Object.entries({
      posts:"discovery_posts", likes:"discovery_post_likes", reposts:"discovery_post_reposts",
      reports:"discovery_post_reports", impressions:"discovery_post_impressions",
      settings:"discovery_settings", allowed_emails:"discovery_allowed_emails"
    })) {
      const result = await sql.query(`SELECT count(*)::int AS count FROM public.${table}`);
      targetCounts[key] = Number(result[0]?.count ?? 0);
    }

    return json({
      success: true,
      mode: "copy_only_source_preserved",
      actor,
      source_counts: Object.fromEntries(Object.entries(source).map(([k,v]) => [k,v.length])),
      copied_rows: copied,
      neon_target_counts: targetCounts,
      legacy_media_urls_preserved: true,
      note: "Metadata copied only. Media bytes and production API are unchanged."
    });
  } catch (error) {
    const code = error instanceof Error ? error.message : "MIGRATION_FAILED";
    const status = code === "AUTH_REQUIRED" ? 401 : code === "ADMIN_REQUIRED" ? 403 : 500;
    console.error("discovery-migrate error", code);
    return json({ error: code }, status);
  }
});