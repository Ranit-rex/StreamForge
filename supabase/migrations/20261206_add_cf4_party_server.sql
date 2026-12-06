-- CF4 Party Worker registration. Apply this migration in the CastDoo Supabase project.
-- The account slot is a credential alias; it can point at the same Cloudflare account
-- that hosts CF2 while using a separately scoped API token for CF4 administration.
ALTER TABLE public.castdoo_party_routing_config
  ADD COLUMN IF NOT EXISTS cloudflare_3_weight numeric NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS cloudflare_4_weight numeric NOT NULL DEFAULT 0;

INSERT INTO public.castdoo_infra_servers
  (id, name, provider, account_slot, role, endpoint, enabled, paused, drain, weight, metadata, updated_at)
VALUES
  (
    'cf-party-4',
    'Cloudflare Party 4',
    'cloudflare',
    'cloudflare-account-4',
    'party-rooms',
    'https://castdoo-party-cf4.castdoo-party-edge.workers.dev',
    true,
    false,
    false,
    0,
    '{"worker":"castdoo-party-cf4","roomPrefix":"10","roomIdLength":6}'::jsonb,
    now()
  )
ON CONFLICT (id) DO UPDATE SET
  name = EXCLUDED.name,
  provider = EXCLUDED.provider,
  account_slot = EXCLUDED.account_slot,
  role = EXCLUDED.role,
  endpoint = EXCLUDED.endpoint,
  metadata = EXCLUDED.metadata,
  updated_at = now();
