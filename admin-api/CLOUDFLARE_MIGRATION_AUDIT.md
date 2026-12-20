# CastDoo Admin API — Cloudflare Workers Migration Audit

Updated: 2026-12-20

## Deployed and verified

- Native Worker: `https://castdoo-admin-api.gameyt444.workers.dev`.
- MongoDB Atlas remains the source of truth: database `streamforge`, existing collections/data unchanged.
- D1 remains in place for infrastructure status history and pairing-attempt rate limits.
- MongoDB connectivity is verified by the deployed `/health/mongodb` ping.
- Render proxy and `LEGACY_ADMIN_API` Worker binding have been removed. Unported API routes return HTTP 501 rather than silently falling back to Render.
- Owner device pairing/unpairing and Firebase email/password Owner sign-in are implemented.
- Mongo-backed Admin routes migrated: reports read/update, campaigns, audit, device inventory, announcements, app config, release metadata, home posters, analytics summary/trends, actions summary, support conversations/calling, and email-based role assignments.
- Infrastructure overview/metrics/history/export remain on D1.
- Worker deployment workflow runs syntax/config validation and smoke tests for health, MongoDB, public posters, and the email-login route contract.
- Android Admin API base and Admin support voice engine now point to the Cloudflare Worker. APK build workflow is configured to build and sign the Admin APK.

## Still pending before full production parity

These are real route groups in the Android Admin client / original API that are not yet fully ported and end-to-end tested:

- AI provider configuration, test, and chat: `/api/ai/*`.
- Push delivery: `POST /api/push/send` (status/inventory reads are available; actual delivery is not).
- Unified Firebase + Supabase account directory and account suspension: `/api/admin/users*`.
- Community server/member directory: `/api/admin/community/servers*`.
- Live party room listing and stop/delete operations: `/api/admin/operations/rooms*`.
- Party S4 HTTP/WebSocket signalling and user-side support call flows remain a separate migration phase.

## Required external bindings for the remaining integrations

The Worker currently has MongoDB, D1, Firebase project ID/Web API key, owner email allowlist, and the private pairing secret. Full route parity additionally requires the corresponding credentials to be provisioned as Cloudflare Worker secrets:

- `SUPABASE_URL` and `SUPABASE_SERVICE_ROLE_KEY` (or `SUPABASE_SECRET_KEY`).
- `NEON_DATABASE_URL`.
- `CASTDOO_ADMIN_CONTROL_TOKEN`.
- `FIREBASE_SERVICE_ACCOUNT_CASTDOO`.
- `WEB_PUSH_PUBLIC_KEY`, `WEB_PUSH_PRIVATE_KEY`, and optionally `WEB_PUSH_SUBJECT`.
- `AI_PROVIDER_ENCRYPTION_KEY` for encrypted provider API keys.

Do not put secret values in Git. MongoDB is not being migrated or copied. Do not stop Render dependencies for any other production app paths until the remaining API groups pass their own contract and end-to-end tests.
