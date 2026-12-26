# CastDoo Mail Worker

Isolated Cloudflare Worker for the CastDoo Mail beta. Mail sending, receiving, mailbox registration and deletion are **not** enabled.

## Setup

Use the Cloudflare account containing the private R2 bucket `castdoo-mail-private`.

1. `npm install` inside this folder.
2. Confirm `castdoo_mail_api` is a least-privilege Neon role with access **only** to the `castdoo_mail` schema.
3. In a trusted terminal, set the secret via `npx wrangler secret put DATABASE_URL` and paste the Neon pooled PostgreSQL URL for that role at the prompt. Never commit it, put it in a chat, or configure it as a plain-text Worker variable.
4. `npm run check` then `npm run deploy`.
5. Test `GET /health`, `GET /v1/me`, `GET /v1/mailbox` and `GET /v1/messages?folder=inbox` using an actual Firebase ID token. Verify missing/invalid tokens return 401, users cannot read each other's mail, and missing mailboxes return 404.

## Current boundaries

- `/health` reports configuration flags, not database connectivity.
- The list API returns only metadata, excludes expired/deleted messages, and limits results to 50. Body and attachments remain private in R2.
- `/v1/mailbox` and `/v1/messages` require Firebase authentication.
- No automatic mailbox creation, send/receive integration, SMTP, MX records, R2 message retrieval, or 7-day cleanup yet.
- Never point DNS MX records to this Worker. Inbound mail requires an approved receiving provider and verified webhook.
- Public mail service needs anti-abuse controls, email verification, per-user quotas, and operational monitoring before release.
