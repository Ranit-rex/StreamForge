# CastDoo Party — CF4 staging

CF4 is an independent Cloudflare Worker. Its source is based on the **currently deployed** `castdoo-party-cf2` Worker script retrieved from the connected Cloudflare account, while Android integration starts from the CastDoo release build source at commit `238e20a0fffbf0f3ec38c8051353bdec04ff52d3` (Actions run 47635872453) and preserves the subsequent PartyServerCatalog refactor already on that same feature branch.

## Identity and room IDs

- Worker: `castdoo-party-cf4`
- Server ID: `cf-party-4`
- Room prefix: `10`
- Room ID shape: exactly six digits, `10` followed by four digits (for example, `104827`).

CF4 uses its own Worker Durable Object bindings and new SQLite migrations. It does not reuse the CF2 Worker namespaces. Existing CF1/CF2 prefixes and room ownership rules remain unchanged.

## Source parity findings

The live CF2 script includes:
- PartyRoom and PartyDirectory Durable Objects
- WebSocket signaling and reconnect handling
- Room creation, join, leave, chat and host controls
- Admin room listing, stop and delete endpoints protected by `CASTDOO_ADMIN_CONTROL_TOKEN`
- Central Party control-plane checks through `/api/public/party/control`

The inspected live CF2 script/settings did **not** contain a `CloudflareDailyRequestLimit` Durable Object, a literal 100,000/day request cap, or an Admin event-reporting helper. Do not describe those as inherited from CF2. Any app-level daily cap or event pipeline must be specified and implemented separately after its intended semantics and existing backend are verified.

## Required secrets and environment

Do not commit secret values. Configure these only in the relevant service secret/environment settings:

- CF4 Worker secret: `CASTDOO_ADMIN_CONTROL_TOKEN` (use a dedicated CF4 value; never paste it into Git)
- Admin API environment: `CLOUDFLARE_API_TOKEN_4` (a dedicated token for the CF4 account slot)
- Admin API environment: `CLOUDFLARE_ACCOUNT_ID_4` (the account that owns the CF4 Worker; if CF4 is created in the same Cloudflare account as CF2, use that same account ID)

The Worker reads the public routing policy from `https://streamforge-admin-api-y6ie.onrender.com/api/public/party/control`. That read-only endpoint already exists in the current Admin API control plane. The separate control-plane change adds CF4's `cloudflare-account-4` slot, its routing-weight group and Admin enable/disable controls; it does not change the APK source branch.

## Staging steps — no production deployment performed

1. Review the CF4 Worker source and Wrangler config.
2. Apply `supabase/migrations/20261206_add_cf4_party_server.sql`. It registers CF4 as disabled with weight 0.
3. Set the CF4 Worker secret and Admin API environment variables through their secret managers.
4. Run the CF4 Node tests, Worker syntax check and Wrangler dry-run workflow.
5. Verify the new Worker health endpoint and the central policy endpoint.
6. Run isolated room lifecycle, chat, WebSocket reconnect/signaling and cleanup tests.
7. Only after explicit approval, deploy the CF4 Worker, verify it, then enable it and assign a non-zero routing weight in the Admin dashboard.

No Worker deployment, Supabase migration, Admin API production update, or routing enablement is performed by this branch.
