# CastDoo Messaging Server 1 (staging scaffold)

This isolated Convex app implements the first server-side messaging primitives. It is separate from Party voice/rooms/screen share and does not replace Firebase Auth or Supabase Auth.

## Data and retention

- DMs: ciphertext-only delivery queue, recipient-scoped reads, recipient acknowledgement deletes, maximum 24-hour expiry.
- Groups: ciphertext-only persistence, membership-gated reads/writes, encrypted attachment storage references.
- Group purge: scheduled for 00:00 UTC on the first day of each month.
- No email-based identity matching and no server-side private keys.

## Authentication gate

The functions require a verified Convex user identity and derive a namespaced key from JWT issuer + immutable subject. The actual Convex JWT provider configuration is intentionally not included until the CastDoo Firebase issuer/project configuration and the existing Supabase Auth issuer/JWKS are verified against official provider settings. Do not enable production traffic until both providers pass independent token verification tests.

## Important staging limitations

- This is a scaffold, not a production-ready service.
- The scheduled purges are bounded to 500 records per invocation; production deployment must add continuation scheduling until all eligible records are removed.
- Group creation currently expects trusted client-supplied member identity keys; production must replace this with server-verified friend/group authorization.
- Client-side E2EE, key rotation, attachment encryption before upload, abuse/rate controls, pagination cursors, idempotency, push notifications, and full integration tests are not yet implemented.
- Do not store plaintext, private keys, or message content in logs.
