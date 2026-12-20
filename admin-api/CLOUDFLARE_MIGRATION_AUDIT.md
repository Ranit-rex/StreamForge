# CastDoo Admin API — Cloudflare Workers Migration Audit

Updated: 2026-12-20

## Deployed and verified

- Native Worker: `https://castdoo-admin-api.gameyt444.workers.dev`.
- MongoDB Atlas remains the source of truth: database `streamforge`, existing collections/data unchanged.
- D1 stores infrastructure status history, telemetry batches, server policies, and Admin email-login attempt rate limits.
- MongoDB connectivity is verified by the deployed `/health/mongodb` ping.
- Render proxy and `LEGACY_ADMIN_API` Worker binding have been removed. Admin APK routes use the Cloudflare Worker; any truly unsupported route returns HTTP 501 instead of silently falling back to Render.
- Firebase email/password Admin sign-in and role assignment are implemented. Shared-code pairing was retired; the old pairing route is no longer served.
- Mongo-backed Admin routes migrated: reports read/update, campaigns, audit, device inventory, announcements, app config, release metadata, home posters, analytics summary/trends, actions summary, support conversations/calling, and email-based role assignments.
- Infrastructure overview/metrics/history/export, server policy updates, and per-server history cleanup run on D1.
- Worker deployment workflow runs syntax/config validation and smoke tests for health, MongoDB, public posters, and anonymous rejection on protected Admin endpoints.
- Android Admin API base and Admin support voice engine now point to the Cloudflare Worker. APK build workflow is configured to build and sign the Admin APK.

## Migrated route groups (end-to-end validation still required)

- AI provider configuration, encrypted key storage, test, and chat: `/api/ai/*`.
- Firebase Cloud Messaging push delivery: `POST /api/push/send` (FCM only; no Supabase or web-push dependency).
- Firebase Auth account directory and account suspension: `/api/admin/users*` (Firebase Admin API only).
- Community server/member directory: `/api/admin/community/servers*` (existing Neon community registry; profile details not sourced from Supabase).
- Live party room listing and stop/delete operations: `/api/admin/operations/rooms*`.
- Infrastructure server policy updates and per-server history cleanup are on D1.

Party S4 HTTP/WebSocket signalling and user-side support call flows remain a separate migration phase.

## Required external bindings

The new Admin APK and Cloudflare Worker runtime have no Supabase dependency. Firebase Auth is the only identity provider. The old Render `admin-api/server.js` is retained as a legacy file for rollback/older clients and still contains Supabase code; the new APK does not call it. MongoDB Atlas remains the app/admin document store, D1 stores infrastructure telemetry and policy data, and Neon remains the existing community-server registry database. The following secrets are already configured on the Worker except for the AI encryption key:

- `FIREBASE_SERVICE_ACCOUNT_CASTDOO` (Firebase Auth Admin API and FCM).
- `MONGODB_URI` (existing MongoDB Atlas database).
- `NEON_DATABASE_URL` (existing community registry only; not an auth provider).
- `CASTDOO_ADMIN_CONTROL_TOKEN` (Party room control calls).
- `AI_PROVIDER_ENCRYPTION_KEY` (configured as a Cloudflare Secret for encrypted provider-key storage).

Do not put secret values in Git. MongoDB and Neon data are not being migrated or copied. Do not stop Render dependencies for any other production app paths until the remaining Party S4 and user-side support call flows pass their own contract and end-to-end tests.
