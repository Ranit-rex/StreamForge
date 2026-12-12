# CastDoo server data boundaries

## Hard separation

Neon is the relational store for server configuration only:
- servers and ownership
- roles and permission definitions
- categories and channels
- invite and ban metadata

**Chat messages are not stored in Neon.** Do not create message tables, copy message rows, or route message reads/writes through the Neon API. Live chat remains on the existing Supabase/Firebase messaging path.

## Membership

Supabase remains the authoritative membership/authorization index during this migration. The R2 Worker stores per-server member-list snapshots at:

`servers/{server_id}/members/snapshot.json`

Snapshots are derived from Supabase and are not the source of truth for permission checks. R2 is object storage, not a relational database; do not use a full JSON object rewrite for every single join. The current Edge Function sync is best-effort only when both `R2_MEMBER_SYNC_URL` and `R2_MEMBER_SYNC_SECRET` are configured. Deploy the Worker, configure matching secrets, and verify snapshot count/checksum before considering snapshots live.

## Images and assets

Server icon and banner bytes live in R2. Neon stores only object keys/metadata. Never store image bytes or base64 image payloads in Neon.

## Default server creation

A newly created server starts with exactly:
- one Owner role
- one category named `TEXT CHANNELS`
- one text channel named `general`

No Admin, Moderator, or Member role is created automatically. Members without an explicit custom role use the baseline View channels / Send messages permissions. Existing servers are not rewritten by this default change.

## Migration safety

Do not delete source Supabase/Firebase rows until the corresponding R2 snapshot/archive has been written, verified, and replay/retry behavior has been tested. Existing Neon member rows are migration staging data only until R2 snapshot verification; they must not be used as the app's membership authority.
