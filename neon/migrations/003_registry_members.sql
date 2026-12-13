-- CastDoo member and role-assignment storage in Neon.
-- Additive only: existing Supabase records are intentionally left untouched.
-- Apply only after the application cutover has been tested and approved.

CREATE TABLE IF NOT EXISTS public.castdoo_registry_members (
  server_id uuid NOT NULL
    REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  profile_id text NOT NULL,
  role_id uuid,
  nickname text,
  joined_at timestamptz NOT NULL DEFAULT now(),
  updated_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (server_id, profile_id),
  CONSTRAINT castdoo_registry_members_role_same_server_fk
    FOREIGN KEY (server_id, role_id)
    REFERENCES public.castdoo_registry_roles(server_id, id)
    ON DELETE SET NULL (role_id)
);

CREATE INDEX IF NOT EXISTS castdoo_registry_members_server_joined_idx
  ON public.castdoo_registry_members (server_id, joined_at, profile_id);

CREATE INDEX IF NOT EXISTS castdoo_registry_members_profile_idx
  ON public.castdoo_registry_members (profile_id, server_id);

-- Keep member totals queryable without storing profile data in Neon.
CREATE OR REPLACE VIEW public.castdoo_registry_member_counts AS
SELECT server_id, count(*)::integer AS member_count
FROM public.castdoo_registry_members
GROUP BY server_id;
