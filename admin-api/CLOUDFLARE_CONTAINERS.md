# CastDoo Admin API — Cloudflare Containers cutover

This creates a separate Worker named `castdoo-admin-api` and a single Cloudflare Container running the existing Node.js Admin API. It does not modify `castdoo-chat-relay-01`, `castdoo-community-api`, Party workers, or the Render service.

## Runtime design

- Existing `server.js` and `party-s4.js` run unchanged inside a Node.js 22 Linux container.
- A Durable Object starts the container and forwards HTTP requests and WebSocket upgrades to port 8080.
- One instance is intentional initially: the existing API keeps WebSocket connection state and in-memory timers inside the Node process. Do not scale horizontally until that state is externalized or routed with affinity.
- MongoDB, Firebase, Supabase, Neon and push services remain external dependencies.

## GitHub Actions prerequisites

Add these repository Actions secrets before manually running **Deploy CastDoo Admin API to Cloudflare Containers**:

- `CLOUDFLARE_API_TOKEN_1`: API token for the target Cloudflare account with the Workers Scripts edit and Container deployment permissions required by Wrangler.
- `CLOUDFLARE_ACCOUNT_ID`: target Cloudflare account ID.

The workflow is manual-only; ordinary pushes will not deploy it.

## Cloudflare Worker secrets

Before routing production clients to this Worker, add the following values in Cloudflare Dashboard → Workers & Pages → castdoo-admin-api → Settings → Variables and Secrets. Copy the current values from Render. Never place secret values in source code or chat.

- `MONGODB_URI`
- `MONGODB_DATABASE`
- `FIREBASE_SERVICE_ACCOUNT_CASTDOO`
- `FIREBASE_SERVICE_ACCOUNT_CASTDOO_S4`
- `ADMIN_API_KEY`
- `CASTDOO_ADMIN_PAIRING_CODE`
- `CASTDOO_ADMIN_CONTROL_TOKEN`
- `SUPABASE_URL`
- `SUPABASE_SERVICE_ROLE_KEY` (or the existing supported alias)
- `NEON_DATABASE_URL`
- `WEB_PUSH_PUBLIC_KEY`
- `WEB_PUSH_PRIVATE_KEY`
- `WEB_PUSH_SUBJECT`

The Worker passes these values to the container on startup. Keep the primary Firebase service account project set to `castdoo`; the S4 service account must remain `castdoo-riderog-s4`.

## Safe cutover sequence

1. Deploy the Worker and wait for Cloudflare Container provisioning.
2. Configure all required Worker secrets.
3. Verify `GET /health`, admin authentication, announcements, reports, Firebase user listing, Supabase-backed endpoints, Neon endpoints, push registration, and Party S4 HTTP + WebSocket signaling.
4. Update app/admin/party client URLs only after those checks pass.
5. Keep Render running as rollback until client cutover and smoke tests pass.

Do not suspend or delete Render before verification.
