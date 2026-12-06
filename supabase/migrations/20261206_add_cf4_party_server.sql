-- Add CF4 as an independent Party room server.
-- CF4 uses a dedicated API token slot. Set CLOUDFLARE_ACCOUNT_ID_4 to the
-- Cloudflare account ID that owns castdoo-party-cf4 (the same account may
-- also contain CF2; the token itself should be separately scoped).

ALTER TABLE public.castdoo_party_routing_config
  ADD COLUMN IF NOT EXISTS cloudflare_4_weight numeric NOT NULL DEFAULT 0;

INSERT INTO public.castdoo_infra_servers (
  id, name, provider, account_slot, role, endpoint,
  weight, enabled, paused, drain, metadata
)
VALUES (
  'cf-party-4',
  'CastDoo Party Cloudflare 4',
  'cloudflare',
  'cloudflare-account-4',
  'party-rooms',
  'https://castdoo-party-cf4.castdoo-party-edge.workers.dev',
  0,
  false,
  false,
  false,
  '{"roomPrefix":"10","worker":"castdoo-party-cf4"}'::jsonb
)
ON CONFLICT (id) DO UPDATE SET
  name = EXCLUDED.name,
  provider = EXCLUDED.provider,
  account_slot = EXCLUDED.account_slot,
  role = EXCLUDED.role,
  endpoint = EXCLUDED.endpoint,
  metadata = EXCLUDED.metadata;

-- Keep the server disabled with zero traffic until its isolated tests pass
-- and the operator explicitly enables it in Admin.
