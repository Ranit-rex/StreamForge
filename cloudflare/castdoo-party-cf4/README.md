# CastDoo Party Worker 4

This Worker is an isolated copy of the currently deployed `castdoo-party-cf2` implementation, adapted for the CF4 room namespace. It is not a new architecture or a replacement for CF2.

## Identity

- Worker: `castdoo-party-cf4`
- Server ID: `cf-party-4`
- Room prefix: `10`
- Room IDs: exactly six digits, `10` followed by four digits

## Secrets to configure before deployment

Set these as Worker secrets, never in source control:

- `CASTDOO_ADMIN_CONTROL_TOKEN` — same internal Admin API event/control credential used by the existing Party infrastructure.
- `CASTDOO_ADMIN_API_URL` — optional; defaults to the existing CastDoo Admin API origin.
- `PARTY_CONTROL_URL` — optional; defaults to the existing public routing-control endpoint.
- `ICE_SERVERS_JSON` — optional TURN/STUN configuration, matching the current production Party setup.

The independent `USAGE_LIMIT` Durable Object enforces a 100,000-request-per-UTC-day application cap. This is an application safeguard, not a statement of Cloudflare plan limits.

## Admin API credential slot

The Admin API integration expects the Render service to have:

- `CLOUDFLARE_API_TOKEN_4`
- `CLOUDFLARE_ACCOUNT_ID_4`

Use a narrowly scoped token for the account that will host CF4. If CF4 is hosted in the same Cloudflare account as CF2, the account ID may be the same; the Worker script and Durable Object namespaces remain separate. Do not put token values in this repository.

## Provisioning

1. Apply `supabase/migrations/20261206_add_cf4_party_server.sql`.
2. Add the two Admin API environment variables above.
3. Add Worker secrets with Wrangler.
4. Deploy only this directory using `wrangler deploy --config wrangler.toml`.
5. Verify `/api/voice/health`, room creation/join, signaling, chat, directory and cleanup.

Production deployment is intentionally not performed by this change.
