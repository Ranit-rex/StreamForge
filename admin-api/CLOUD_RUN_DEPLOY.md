# CastDoo Admin API — Cloud Run deployment

The Admin API remains the existing Node.js server. This deployment packages the same `admin-api/` directory in Docker and runs it on Cloud Run in `asia-south1` (Mumbai). MongoDB, Firebase Admin, Party S4, Neon, Supabase integrations and existing routes are not rewritten by this migration.

## GitHub Actions secrets

Add these in **Repository → Settings → Secrets and variables → Actions → New repository secret**.

### Deployment credentials
- `GCP_PROJECT_ID`: Google Cloud project ID to host Cloud Run.
- `GCP_SA_KEY`: JSON key for a Google service account with Cloud Run Admin, Service Account User, Cloud Build Editor and Artifact Registry Writer permissions. Enable Cloud Run, Cloud Build and Artifact Registry APIs in the project.

### Existing Admin API runtime configuration
Copy the existing values from the Render service `streamforge-admin-api` into GitHub Actions secrets with these exact names. Do not paste secret values into issues, commits or chat.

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

Preserve existing values exactly. The Firebase service-account secrets are JSON strings. Do not rotate or delete the Render service until Cloud Run is healthy and every client/Worker URL has been switched.

## Deploy
After adding the secrets, open **Actions → Deploy CastDoo Admin API to Cloud Run → Run workflow**. The workflow builds from `admin-api/Dockerfile`, deploys `castdoo-admin-api` to Mumbai and checks `/health`.

Cloud Run uses the injected `PORT=8080`. The existing server already listens on `process.env.PORT` and keeps its WebSocket upgrade handler. The service is public at the transport layer because app/admin routes perform their own authentication.

## Cutover after first deploy
The new Cloud Run URL must be copied from the successful workflow log. Then update all existing references to `streamforge-admin-api-y6ie.onrender.com` in the Android app, Admin app, web Admin dashboard and Party Worker before releasing the new app. Keep the old Render service intact until those checks pass.
