-- Register the independent CF4 Party Worker in the existing infrastructure control plane.
-- Apply this migration manually after reviewing the CF4 rollout plan.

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
  '{"roomPrefix":"10"}'::jsonb
)
ON CONFLICT (id) DO UPDATE SET
  name = EXCLUDED.name,
  provider = EXCLUDED.provider,
  account_slot = EXCLUDED.account_slot,
  role = EXCLUDED.role,
  endpoint = EXCLUDED.endpoint,
  metadata = EXCLUDED.metadata;

-- Intentionally keep the server disabled with weight 0 until deployment,
-- health checks, and an explicit production approval are complete.
