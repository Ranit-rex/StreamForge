# CastDoo Supabase removal: staged migration audit

Target: the next CastDoo Android release and its runtime services must not require Supabase.

Do not remove a Supabase endpoint or client until its replacement is deployed and verified. Several current features still depend on Supabase Edge Functions, so deleting only the client constants would break existing app functionality.

## Known remaining runtime dependencies

### Android app

- `CastDooAuthGate.kt`: legacy encrypted Supabase session helpers and social API request path.
- `MainActivity.kt`: provider/session checks and legacy profile identity.
- `CastDooChatNetwork.kt`: chat fallback path still targets the Supabase chat function.
- `CastDooFriendsSection.kt`: friends, follows and discovery requests target Supabase Edge Functions.
- `ProfileScreen.kt`, `AccountProfileScreen.kt`, `StreamForgeApp.kt`, `PartyVoicePanel.kt`, `CastDooOwnerAccess.kt`: legacy Supabase profile fallbacks.
- `CreatorHelpScreens.kt` and `CastDooUnifiedPushService.kt`: provider-dependent session handling.

### Service and web layer

- `cloudflare/chat-relay`: forwards social operations to the Supabase social function.
- `cloudflare/data-api` and `server-registry-api`: server operations still call Supabase server functions.
- `cloudflare/community-api`: discovery upstream currently points to a Supabase function.
- `cloudflare/testing-analytics`: accepts a legacy Supabase token provider.
- `browser/community.js`: browser community uses Supabase Auth/Realtime and server functions.
- `admin/index.html` and `admin-api/server.js`: legacy discovery/admin integrations still contain Supabase endpoints or environment variables.
- `supabase/functions/**` and `supabase/migrations/**`: current deployed edge logic and historical schema changes.

## Migration order

1. **Identity and email:** Firebase Auth only; custom Firebase Admin verification and password reset email delivery.
2. **Profile and identity lookup:** move profile reads/writes, username uniqueness and CastDoo IDs to Firestore/Cloudflare or the existing Neon data services.
3. **Chat and presence:** port message, membership, realtime and notification operations to the existing Cloudflare chat relay plus its replacement data service.
4. **Friends and discovery:** port follows, blocks, reports, creator discovery and feed APIs to Cloudflare/Neon.
5. **Servers and party integration:** move server CRUD, membership, roles, permissions and signalling dependencies to Cloudflare/Neon while preserving Party S4 as a separate service.
6. **Browser and admin:** replace browser Realtime and legacy admin discovery calls.
7. **Cutover:** remove Supabase SDKs, URLs, keys, session storage, provider branches, workflows and deployment secrets only after feature parity tests pass.

## Acceptance checks before declaring Supabase-free

- No Supabase SDK or Supabase URL/key in Android runtime source or packaged APK.
- No app feature calls a Supabase Edge Function through a proxy.
- Firebase login, signup, email verification and password reset pass.
- Chat, friends, discovery, servers, reports, push, profile and party flows pass end-to-end tests.
- Browser community and Admin app no longer depend on Supabase.
- Deployed production routes and CI workflows contain no required Supabase service or secrets.
