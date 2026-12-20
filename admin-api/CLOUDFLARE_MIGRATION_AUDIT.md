# CastDoo Admin API — Cloudflare Workers Migration Audit

Status: Phase 1 (live infrastructure monitoring) is deployed. This document records the migration order for the remaining Node Admin API. It is an audit/plan, not a claim that these routes have been ported.

## Runtime and data dependencies found in admin-api/server.js

- MongoDB collections: admin_announcements, admin_audit_logs, admin_devices, admin_events, app_users, home_posters, notification_campaigns, notifications, push_devices, subscriptions, support_call_requests, support_conversations, support_messages, support_reports. The code also uses app_releases.
- Firebase Admin: CastDoo ID-token verification, Firestore user counts, and Firebase Cloud Messaging.
- Supabase: Auth user lookup/admin operations, REST tables including castdoo_infra_telemetry_batches and community data.
- Neon Postgres: community server/profile/member queries through the postgres Node client.
- Web Push: VAPID notifications.
- Party S4: isolated Firebase Realtime Database + Node WebSocketServer signaling transport.
- GitHub Releases API: public APK release metadata.

## Route groups discovered

### Public/app-facing
- GET /health
- GET /api/releases/{stable|beta|admin}
- GET /api/releases/builds/{stable|beta}
- POST /api/devices/fcm/register
- POST /api/devices/register-fcm
- POST /api/devices/register
- GET /api/subscriptions/me
- POST /api/subscriptions/demo/{activate|cancel}
- POST /api/usage/session
- POST /api/infra/telemetry
- POST /api/reports
- GET /api/public/party/{control|rooms}
- GET/POST /api/support/calls and call offer/candidates/end/ICE routes
- POST /api/support/conversations
- GET/POST /api/support/conversations/{id}/messages
- GET /api/home-posters
- GET /api/voice/* and WebSocket /api/voice/signaling (Party S4)

### Admin-facing
- POST /api/admin/pair
- POST /api/admin/unpair
- POST /api/party/s4/token
- GET/POST /api/admin/support/* and support calling controls
- GET/POST/PATCH /api/admin/home-posters
- GET /api/admin/discovery; PUT settings; POST/DELETE allowlist
- GET /api/admin/community/servers and /servers/{id}[/members]
- GET/PATCH/PUT /api/admin/infrastructure/*
- GET /api/overview, /api/analytics/{summary|trends}
- GET /api/admin/operations/rooms and POST room stop/delete
- GET /api/admin/users and PATCH /api/admin/users/{id}
- GET /api/admin/devices, /api/admin/reports, /api/admin/campaigns, /api/admin/audit
- GET/POST/DELETE /api/announcements
- GET/PATCH /api/config
- GET /api/push/status; POST /api/push/send

## Migration sequence

1. **Worker-compatible shared foundation:** request parsing, CORS, error contract, Firebase ID-token verification with WebCrypto/JWKS, admin authorization, secret bindings, route contract tests.
2. **Low-coupling read/public routes:** health, release metadata, public posters, ICE server config. Preserve GitHub release behavior.
3. **Supabase REST routes:** telemetry, discovery allowlist/settings, community read routes, Supabase Auth admin operations. Keep service-role secrets server-side.
4. **Mongo-backed operational routes:** announcements, reports, devices, campaigns, audit, subscriptions, usage, support calls/conversations, home posters, user moderation. First select a Workers-compatible Mongo access path or explicitly preserve Mongo as the system of record; do not silently copy or drop data.
5. **Notifications:** FCM REST/OAuth-compatible sender and Web Push implementation; verify delivery and failure semantics.
6. **Party S4:** separate design/test phase. The existing implementation relies on Firebase Admin Realtime Database transactions and a Node ws server. Porting must use Workers WebSockets/Durable Objects and a Workers-compatible Firebase REST auth path, with room-code, TTL, reconnect, host controls and signaling compatibility tests.
7. **Cutover gate:** contract tests for every route, auth/role checks, database read/write tests, notification tests, Party HTTP + WebSocket tests, then switch clients. Keep Render untouched until this gate passes.

## Constraints

- Native Cloudflare Workers only; no Docker or Containers.
- Do not change the Android app API base URL during migration.
- Do not stop or delete Render before end-to-end parity.
- Do not move MongoDB records to D1 merely to make the code compile. Preserve source-of-truth and data.
- The existing Node packages (mongodb, postgres, firebase-admin, web-push, ws) are not assumed to work unchanged in Workers.
- Secrets are provisioned through secret bindings; never commit secret values.
