-- Register the independent CF4 Party Worker in the existing infrastructure control plane.
-- Apply this migration manually after reviewing the CF4 rollout plan.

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

-- Intentionally keep the server disabled with weight 0 until deployment,
-- health checks, and an explicit production approval are complete.
