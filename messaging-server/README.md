# CastDoo Messaging Server 1 (staging scaffold)

Isolated Convex backend for CastDoo direct messages and group messages. It is separate from Party voice/rooms/screen share, the YouTube Live Chat proxy, and the existing Firebase/Supabase auth services.

## Existing identity providers

The repository's CastDoo admin service pins Firebase Admin to project ID `castdoo` and rejects a different service-account project ID. The existing Supabase CastDoo project reference is `gpqvxqtqqsqfheecermk`.

`convex/auth.config.ts` is configured to accept:
- Firebase ID tokens: issuer `https://securetoken.google.com/castdoo`, audience `castdoo`, Google's public RS256 signing keys.
- Supabase Auth access tokens: issuer `https://gpqvxqtqqsqfheecermk.supabase.co/auth/v1`, audience `authenticated`, project JWKS, ES256.

**Auth verification gate:** Supabase's active JWT signing key/algorithm and the actual `iss`/`aud` claims must be confirmed against a real, non-production test session before any deployment is enabled. If the existing Supabase project is still issuing HS256 or a different audience/issuer, do not change its auth settings to make this pass. Convex custom JWT accepts only RS256 or ES256, so direct Supabase JWT validation will not work for HS256. The fallback is a token-exchange bridge: validate the Supabase access token against the existing Supabase Auth `/auth/v1/user` endpoint using only the public publishable key, then mint a short-lived app-scoped asymmetric JWT for Convex. That bridge requires a separately generated signing key stored only as a Convex secret and a public JWKS. This bridge is not implemented yet. Firebase and Supabase must each pass independent verification. No service-account JSON, private signing key, Supabase secret, or user token belongs in this repository.

Both provider identities are namespaced using the verified issuer and immutable subject. Email is not used for identity matching or automatic account linking.

## Data and retention

- DMs: ciphertext-only delivery queue, recipient-scoped reads, recipient acknowledgement deletes, maximum 24-hour expiry.
- Groups: ciphertext-only persistence, membership-gated reads/writes.
- Group purge: scheduled for 00:00 UTC on the first day of each month.
- Expired DM cleanup: hourly; bounded batches self-schedule until the queue is cleared.
- Group purge: bounded batches self-schedule until all messages and stored attachment objects are deleted.
- No server-side private keys or plaintext.

## Staging status and known gaps

This is not production-ready and has not been deployed. Current repo inspection found the Android Friends panel authenticates to the legacy friends API using a Google OAuth access token; that is not an acceptable messaging identity. Do not reuse it as a Firebase or Supabase ID token. The existing Android module also has no Firebase Auth or Supabase Auth SDK dependency visible in its Gradle configuration, so native token acquisition and client transport must be integrated only after the real in-app auth handoff is identified.

Still required before rollout:
- Confirm Supabase JWT signing algorithm and exact token claims using a test account from each auth provider.
- Implement client-side E2EE, key verification/rotation, encrypted local history, and multi-device key handling.
- Integrate the actual Firebase/Supabase login session token sources; do not introduce a new login system.
- Add trusted friend/group authorization (current group creation accepts member identity keys from its authenticated creator; this is a staging-only primitive and must not be exposed to production users).
- Add rate limiting, abuse controls, idempotency, pagination cursors, delivery receipts, push notifications, and reconnect handling.
- Add encrypted attachment upload with ownership checks. Group-message writes currently do not accept attachment IDs until that secure flow exists.
- Add end-to-end tests for both identity providers, retention, group authorization, and client flows.

## CI validation

Latest run for commit `ee522e8c4614cfcfe596b5f1a38462fa05721766` passed:
- dependency installation
- anonymous Convex development deployment and generated types
- TypeScript typecheck

[GitHub Actions run 47771531346](https://github.com/Ranit-rex/StreamForge/actions/runs/47771531346)

This validates the scaffold only. It does not provision the user's Messaging Server 1 deployment, verify real Firebase/Supabase tokens, or prove the mobile client works.

Do not route production traffic or modify the APK workflow, Firebase Auth, Supabase Auth, Party services, or existing Cloudflare workers until all gates pass.
