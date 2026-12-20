# CastDoo Admin API — Cloudflare Containers cutover

This creates a separate Worker named `castdoo-admin-api` and a single Cloudflare Container running the existing Node.js Admin API. It does not modify `castdoo-chat-relay-01`, `castdoo-community-api`, Party workers, or the Render service.

## Runtime design

- Existing `server.js` and `party-s4.js` run unchanged inside a Node.js 22 Linux container.
- A Durable Object starts the container and forwards HTTP requests and WebSocket upgrades to port 8080.
- The Durable Object uses one named container instance. This is intentional: the existing API keeps WebSocket connection state and in-memory timers inside the Node process. Do not scale horizontally until that state is externalized or routed with affinity.
- The container requires outbound internet access for MongoDB, Firebase, Supabase, Neon, and push services.

## GitHub Actions prerequisites

Add these repository Actions secrets before manually running **Deploy CastDoo Admin API to Cloudflare Containers**:

- `CLOUDFLARE_API_TOKEN_1`: Cloudflare API token for the intended account with the Workers/Containers deployment permissions required by Wrangler.

The account ID is pinned in the workflow to the previously confirmed CastDoo Cloudflare account. The workflow is manual-only; ordinary pushes will not deploy it.

## Cloudflare Worker secrets and variables

Before routing production clients to this Worker, add the current values from the Render service in Cloudflare Dashboard → Workers & Pages → castdoo-admin-api → Settings → Variables and Secrets. Keep credential values out of source code and chat.

Runtime keys forwarded by the Worker:

- `ADMIN_API_KEY`
- `AI_KEY_ENCRYPTION_SECRET`
- `CASTDOO_ADMIN_CONTROL_TOKEN`
- `CASTDOO_ADMIN_PAIRING_CODE`
- `CLOUDFLARE_API_TOKEN_1`
- `CLOUDFLARE_API_TOKEN_2`
- `CLOUDFLARE_API_TOKEN_3`
- `FIREBASE_SERVICE_ACCOUNT_CASTDOO`
- `FIREBASE_SERVICE_ACCOUNT_CASTDOO_S4`
- `MONGODB_DATABASE`
- `MONGODB_URI`
- `NEON_DATABASE_URL`
- `RENDER_API_KEY`
- `SUPABASE_ANON_KEY`
- `SUPABASE_SERVICE_ROLE_KEY`
- `SUPABASE_URL`
- `WEB_PUSH_PRIVATE_KEY`
- `WEB_PUSH_PUBLIC_KEY`
- `WEB_PUSH_SUBJECT`

Use Secret type for credentials and private keys. The primary Firebase service account project must remain `castdoo`; the S4 service account must remain `castdoo-riderog-s4`.

## Safe cutover sequence

1. Add the GitHub Actions deployment token secret.
2. Deploy the Worker and wait for Cloudflare Container provisioning.
3. Configure the runtime Worker secrets/vars listed above.
4. Verify `GET /health`, admin authentication, announcements, reports, Firebase user listing, Supabase-backed endpoints, Neon endpoints, push registration, and Party S4 HTTP + WebSocket signaling.
5. Update app/admin/party client URLs only after those checks pass.
6. Keep Render running as rollback until client cutover and smoke tests pass.

Do not suspend or delete Render before verification.
