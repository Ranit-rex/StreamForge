-- CastDoo server registry schema.
-- Server configuration lives in Neon. Membership authorization remains in Supabase.
-- Chat messages are deliberately excluded from Neon.

CREATE TABLE IF NOT EXISTS public.castdoo_registry_servers (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  slug text NOT NULL UNIQUE,
  name text NOT NULL CHECK (char_length(name) BETWEEN 2 AND 80),
  description text NOT NULL DEFAULT '',
  owner_profile_id text NOT NULL,
  visibility text NOT NULL DEFAULT 'public' CHECK (visibility IN ('public','private','unlisted')),
  discoverable boolean NOT NULL DEFAULT true,
  default_channel_id uuid,
  icon_object_key text,
  banner_object_key text,
  r2_manifest_key text,
  member_count integer NOT NULL DEFAULT 0 CHECK (member_count >= 0),
  settings jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  deleted_at timestamptz
);

CREATE INDEX IF NOT EXISTS castdoo_registry_servers_discoverable_idx
  ON public.castdoo_registry_servers (discoverable, created_at DESC)
  WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS castdoo_registry_servers_owner_idx
  ON public.castdoo_registry_servers (owner_profile_id);

CREATE TABLE IF NOT EXISTS public.castdoo_registry_roles (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  name text NOT NULL,
  color text NOT NULL DEFAULT '#A7B0C0',
  position integer NOT NULL DEFAULT 0,
  permissions jsonb NOT NULL DEFAULT '[]'::jsonb,
  is_system boolean NOT NULL DEFAULT false,
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE(server_id, name)
);

CREATE TABLE IF NOT EXISTS public.castdoo_registry_categories (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  name text NOT NULL,
  position integer NOT NULL DEFAULT 0,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.castdoo_registry_channels (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  category_id uuid REFERENCES public.castdoo_registry_categories(id) ON DELETE SET NULL,
  name text NOT NULL,
  channel_type text NOT NULL DEFAULT 'text' CHECK (channel_type IN ('text','voice','announcement')),
  topic text NOT NULL DEFAULT '',
  position integer NOT NULL DEFAULT 0,
  read_only boolean NOT NULL DEFAULT false,
  slow_mode_seconds integer NOT NULL DEFAULT 0 CHECK (slow_mode_seconds >= 0),
  permissions jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now()
);

CREATE INDEX IF NOT EXISTS castdoo_registry_channels_server_idx
  ON public.castdoo_registry_channels(server_id, position);

DO $$
BEGIN
  IF NOT EXISTS (
    SELECT 1 FROM pg_constraint WHERE conname = 'castdoo_registry_servers_default_channel_fk'
  ) THEN
    ALTER TABLE public.castdoo_registry_servers
      ADD CONSTRAINT castdoo_registry_servers_default_channel_fk
      FOREIGN KEY (default_channel_id)
      REFERENCES public.castdoo_registry_channels(id) ON DELETE SET NULL;
  END IF;
END $$;

CREATE TABLE IF NOT EXISTS public.castdoo_registry_invites (
  id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  code text NOT NULL UNIQUE,
  created_by_profile_id text NOT NULL,
  max_uses integer CHECK (max_uses IS NULL OR max_uses > 0),
  uses integer NOT NULL DEFAULT 0 CHECK (uses >= 0),
  expires_at timestamptz,
  revoked_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE IF NOT EXISTS public.castdoo_registry_bans (
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  profile_id text NOT NULL,
  actor_profile_id text NOT NULL,
  reason text NOT NULL DEFAULT '',
  expires_at timestamptz,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY(server_id, profile_id)
);
