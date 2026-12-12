# CastDoo server data boundaries

## Hard separation

Neon is the relational registry for server configuration:
- server records, ownership and visibility
- role definitions and permission sets
- categories and channel metadata
- invite and ban metadata

The production schema is versioned in `neon/migrations/001_castdoo_server_registry.sql` and uses the `castdoo_registry_*` table family.

**Chat messages do not live in Neon.** Server channel messages remain in Supabase. Existing direct/group chat continues through the existing Supabase/Firebase and Cloudflare chat paths. Do not create Neon message tables or route message reads/writes through the Neon registry.

## Request and authorization flow

- Android calls the authenticated Supabase `castdoo-servers` Edge Function.
- That Edge Function calls the Neon `castdooregistry` Function for server configuration reads/writes.
- Supabase Auth/Firebase token verification and the `profiles` mapping remain in Supabase.
- Supabase `castdoo_server_members`, `castdoo_server_roles`, and `castdoo_server_bans` remain the authoritative membership/authorization context during this migration. Neon checks the membership context returned by the authenticated `castdoo-neon-identity` Edge Function.
- Supabase server/category/channel/role rows are compatibility mirrors used by membership resolution, message authorization and the R2 snapshot Worker. Neon is the registry source for configuration responses; the mirrors must be kept in sync by the Edge Function.
- Do not expose the Neon Function's privileged database connection to clients. Clients use the authenticated Supabase Edge Function boundary.

## Membership and R2 snapshots

Supabase remains the source of truth for memberships and permission checks. R2 stores derived member snapshots at:

`servers/{server_id}/members/snapshot.json`

The Cloudflare `castdoo-data-api` Worker does not trust a client-supplied member list. It re-reads the server and members through the authenticated `castdoo-servers` API, then writes the snapshot to the `castdoo-server-registry` bucket. Snapshots are derived/cache data, never the authorization source.

The Supabase Edge Function invokes this Worker after server creation and membership/role/moderation changes. A failed snapshot sync is surfaced as an operation failure; retry/reconciliation remains important because Neon, Supabase and R2 cannot participate in one distributed transaction.

## Images and assets

Server icon and banner bytes live in R2. Neon stores object keys/metadata only. Never store image bytes or base64 image payloads in Neon.

## Default server creation

A newly created server starts with exactly:
- one Owner role
- one category named `TEXT CHANNELS`
- one text channel named `general`

No Admin, Moderator or Member role is created automatically for new servers. Members without an explicit custom role use baseline View channels / Send messages permissions. Existing servers are not rewritten by this default change.

## Migration and safety

- Existing server configuration was copied from Supabase to Neon using stable IDs; source rows were not deleted.
- Existing memberships and messages were not moved into Neon.
- Never delete source Supabase/Firebase rows until replacement data and R2 snapshots have been verified and retry/replay behavior is proven.
- Keep Neon and Supabase mirror writes idempotent. Use stable IDs and upserts where possible.
- Do not add chat message tables to Neon.

## Verified state (2026-12-12)

- Neon Function `castdooregistry`: active deployment 13, Node.js 24, 2 GiB memory. The public `/health` and `/health/db` smoke checks, unauthenticated-request rejection (401), and CORS preflight (204) all passed after correcting the ZIP entrypoint to `index.mjs`.
- Neon registry data: 7 server records (6 active), 7 categories, 7 channels and 28 roles; no broken default-channel references. No invite or ban records existed in the Supabase source at backfill time.
- Supabase Edge Functions `castdoo-servers` (v18) and `castdoo-neon-identity` (v2) are ACTIVE.
- Six existing server member snapshots were found in the `castdoo-server-registry` R2 bucket.
- End-to-end authenticated create/join/role/message tests still require a real app session. Deployment and database catalog checks alone are not proof of full production behavior.
