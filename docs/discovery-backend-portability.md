# CastDoo distributed API and central storage architecture

## Architecture rule

CastDoo is designed as a multi-account, multi-provider system. Cloudflare account boundaries are deployment boundaries, not product boundaries. More Workers/APIs may be added under other Cloudflare accounts or on other platforms without changing the client-facing contracts.

**Compute is distributed; object storage is centralized.**

- Multiple Cloudflare accounts may host API Workers.
- APIs may later run on Cloudflare Workers, Cloud Run, AWS Lambda, Supabase Edge Functions, or another provider.
- Only the Dc Cloudflare account owns the central Cloudflare R2 buckets.
- Other accounts and platforms call the central media API over authenticated HTTPS. They do not create their own R2 buckets or store media locally.
- Clients never receive R2 credentials and never depend on bucket-specific URLs.

## Service boundaries

Route by capability, not by Cloudflare account:

| Capability | Service boundary | Storage / state |
|---|---|---|
| Discovery feed, posts, replies, likes | Discovery API | Neon/Supabase metadata during migration |
| Photos, videos, voice notes, attachments | Central Media API in Dc | R2 `castdoo-media` / `castdoo-content` |
| DMs and group realtime | Existing chat relay | Existing Durable Objects and encrypted envelopes |
| Server/channel chat | Existing data API | Existing R2 message objects and Neon registry |
| Party rooms | Existing Party Workers | Existing room ownership and routing; do not alter |
| Future features | Independent APIs by capability | Choose database/state store separately; central R2 for file bytes |

A service may be deployed more than once for capacity or resilience. Each deployment must implement the same versioned API contract.

## Service discovery and provider portability

- `GET /v1/services` on `castdoo-community-api` publishes the non-secret service directory and contract version. The Android Discovery media uploader resolves the media base URL from this directory and caches it for 15 minutes, with a stable fallback URL.
- Each API deployment is configured independently with provider-specific environment variables. No credentials or secrets are placed in the app or in this public directory.
- The client keeps a stable bootstrap URL and can refresh service locations/configuration without an APK release.
- Use explicit capability names (for example `discovery`, `media`, `chat`, `voice`) rather than account names in client code.
- Maintain a provider adapter behind each capability. The Android and web clients depend only on the CastDoo request/response contract.
- Health checks and deployment status are tracked per API deployment. A new provider is added as another implementation, not as a rewrite of every client.

Do not blindly retry writes against another provider after a timeout: the first provider may already have committed the request. Use idempotency keys and explicit ownership/replication before enabling write failover. Read failover may be added for idempotent reads after consistency behavior is defined.

## Central media API

The central media service is deployed in the Dc Cloudflare account and is the only service with R2 bucket bindings/credentials.

- `castdoo-media`: private user uploads (currently image uploads; other media types can be added under the same contract).
- `castdoo-content`: Discovery and creator content, thumbnails and generated variants. The current API accepts JPEG, PNG, WebP and GIF images (15 MB max), plus MP4 and WebM videos (100 MB max) through `POST /v1/discovery`; public delivery uses `GET /v1/discovery/{media_id}`.
- API Workers in Riderog or other accounts call the central media API over HTTPS; the media service streams the bytes into R2 and returns stable media IDs/URLs.
- The media API validates the Supabase session and Discovery beta access, validates MIME type and size, generates opaque object IDs, and streams uploads into the correct private R2 bucket. Discovery media is served through the Worker; user media is private and owner-scoped.
- Store media metadata and object keys in the relevant application database; store bytes only in R2.
- Use stable media IDs/delivery URLs so changing the storage implementation does not change post IDs or client contracts.
- Strip EXIF location metadata from images, generate thumbnails, and apply retention/deletion cleanup.
- R2 buckets remain private. Discovery media is deliberately delivered through the Media API's opaque URL; private user media requires the owner's authenticated session.

## Current Discovery rollout

- Android Discovery calls the Riderog Worker at `https://castdoo-community-api.gameyt444.workers.dev/discovery`.
- The Worker forwards the existing authenticated action/response contract to `castdoo-social`.
- The upstream is configurable with `DISCOVERY_UPSTREAM_URL`; the provider label is `DISCOVERY_PROVIDER`. This lets the same Worker source run against a future Cloud Run, Lambda, or other API adapter.
- `GET /v1/services` publishes the service directory and active central media endpoint at `https://castdoo-media-api.castdoo-dc.workers.dev`.
- Supabase remains the source of truth for current Discovery post text/metadata, replies, likes, reports, follows and creator profile relationships. No existing rows are moved or regenerated.
- DMs, server/channel chat and Party routing are not routed through this Discovery Worker.

## Migration and rollout rules

1. Add a new provider implementation with the same versioned contract.
2. Run contract tests and read/write smoke tests against a staging dataset.
3. Preserve user, profile, post and media IDs when moving metadata.
4. Preserve R2 object keys or provide a verified mapping.
5. Compare row/object counts and checksums before switching traffic.
6. Switch the service directory only after Android and web smoke tests pass.
7. Keep the old provider available for a rollback window.
8. Never change Party room affinity or route Party traffic through a generic community gateway.
