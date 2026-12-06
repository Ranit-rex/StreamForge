# CastDoo CF4 control-plane changes

This branch is based on the current `main` control-plane implementation. The Android room-selection integration remains separately based on the exact Main APK build source commit `238e20a0fffbf0f3ec38c8051353bdec04ff52d3`.

## CF4 identity

- Worker name: `castdoo-party-cf4`
- Server ID: `cf-party-4`
- Room prefix: `10` (six-digit room IDs: `10` + four digits)
- Registry account slot: `cloudflare-account-4`
- Endpoint: `https://castdoo-party-cf4.castdoo-party-edge.workers.dev`

The new registry row is inserted disabled with zero traffic. The Admin UI now has an Enable/Disable control for Party-room servers and a fourth provider traffic-weight field.

## Credentials

Set these environment variables on the Admin API service; never commit their values:

- `CLOUDFLARE_API_TOKEN_4`: dedicated Cloudflare API token for CF4 analytics
- `CLOUDFLARE_ACCOUNT_ID_4`: account ID that owns the CF4 Worker

If CF4 is created in the same Cloudflare account as CF2, `CLOUDFLARE_ACCOUNT_ID_4` should be that same account ID. A separate token value is used for the CF4 account slot so its analytics credential can be managed independently.

The existing Cloudflare metrics functions are account-slot based, so the new slot is included in Workers analytics and daily request usage collection. The public Party-control endpoint includes the fourth routing share and registered server. The Admin routing-weight endpoint allocates the configured CF4 share to servers in `cloudflare-account-4`.

## Rollout order

1. Review this PR and the separate APK/Worker PR.
2. Apply `supabase/migrations/20261206_add_cf4_party_server.sql`; it adds the fourth routing weight and registers CF4 disabled at weight 0.
3. Configure the two Admin API environment variables above.
4. Deploy the Admin API and Admin dashboard changes.
5. Deploy CF4 Worker only after explicit approval and isolated functional checks.
6. Enable CF4 and assign a non-zero traffic share in Admin only after health and room lifecycle checks pass.

No production service, Cloudflare Worker, Supabase schema, or routing setting is changed by this branch.
