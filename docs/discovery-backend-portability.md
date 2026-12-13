# Discovery backend portability contract

## Current deployment

- Client applications call the Discovery API through the Riderog Cloudflare Worker `castdoo-community-api` at `/discovery`. The Worker forwards the authenticated request to the existing Supabase Edge Function `castdoo-social` while preserving the current action/response contract.
- Supabase Postgres remains the source of truth for post text and metadata, replies, likes, reports, follows and creator profile relationships during this compatibility phase. Do not move or rewrite these records as part of the gateway rollout.
- Android keeps feed JSON and its cursor in app-private SharedPreferences. It persists a process ID and list position so returning to Discovery in the same process does not reload fetched posts.
- Playovia keeps feed pages in IndexedDB. Creator-profile navigation remains client-side.
- The API returns a cursor for the next 15 feed posts. Creator profiles return 10 posts per page. The UI groups five posts into one visible card.

## API contract

Keep client requests provider-neutral. Clients should depend on actions and response fields, not Supabase table names or SQL functions.

Current actions:
- `discovery_my_profile`
- `discovery_feed`
- `discovery_profile_posts`
- `discovery_replies`
- `discovery_create_post`
- `discovery_reply`
- `discovery_like` / `discovery_unlike`
- `discovery_delete_post`
- `discovery_report_post`
- `follow` / `unfollow`

A future backend must preserve the response contract for post IDs, author profile IDs, timestamps, body, media metadata, counts, liked state, follow state, `next_cursor` and `has_more`. Cursor values are opaque to clients.

## Media storage contract

Do not store uploaded image bytes in Postgres or on the API VPS.

- Store image objects in an S3-compatible object store.
- Store only an object key, media type, byte size, dimensions and checksum in the database.
- The API creates short-lived upload authorization, validates ownership and file limits, and records the resulting object key.
- The API returns a stable media delivery URL or media ID. Clients must not depend on provider-specific bucket URLs.
- Generate thumbnail and display-size variants, strip EXIF location metadata, and enforce MIME sniffing and size limits.
- Deletion removes the database reference and schedules object cleanup. Failed cleanup must be retryable.

Cloudflare R2 is the preferred low-cost object store for Discovery image/video/audio bytes. The central `castdoo-content` bucket currently lives in the Dc Cloudflare account; the Riderog account does not have R2 enabled. Use a server-side storage gateway/binding in the Dc account rather than exposing R2 credentials to clients. Keep bucket name, endpoint, credentials and public delivery hostname in server-side configuration only. R2 upload/download and client media-picker integration are not yet deployed.

## Future migration

1. Keep the client API contract unchanged and move the API base URL through one configuration value per client.
2. Implement the same actions on the replacement server, initially reading from the existing database.
3. Move Postgres data with IDs preserved. Do not regenerate post, profile or media IDs.
4. Copy image objects while preserving object keys. Verify object counts and checksums before changing delivery.
5. Switch the API base URL after Android and web smoke tests pass.
6. Keep the old API read-only for a rollback window, then retire it after request logs show no remaining traffic.

The API server and object store are separate components. Replacing Supabase must not require moving image bytes or changing post IDs.