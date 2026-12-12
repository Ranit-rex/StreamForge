-- Keep the versioned Neon registry as the only active public server schema.
-- Legacy mirror rows are retained for rollback/audit, not deleted.
CREATE SCHEMA IF NOT EXISTS legacy_archive;
ALTER TABLE public.castdoo_app_servers SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_roles SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_categories SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_channels SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_members SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_invites SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_app_bans SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_servers SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_roles SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_categories SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_channels SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_members SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_member_roles SET SCHEMA legacy_archive;
ALTER TABLE public.castdoo_server_invites SET SCHEMA legacy_archive;
-- Match the registry's public discovery and server-scoped ordering queries.
DROP INDEX IF EXISTS public.castdoo_registry_servers_discoverable_idx;
CREATE INDEX castdoo_registry_servers_discovery_idx
  ON public.castdoo_registry_servers (visibility, discoverable, created_at DESC)
  WHERE deleted_at IS NULL;
CREATE INDEX castdoo_registry_roles_server_position_idx
  ON public.castdoo_registry_roles (server_id, position DESC);
CREATE INDEX castdoo_registry_categories_server_position_idx
  ON public.castdoo_registry_categories (server_id, position);
-- Enforce same-server category/default-channel references.
CREATE UNIQUE INDEX castdoo_registry_categories_server_id_id_uidx
  ON public.castdoo_registry_categories (server_id, id);
CREATE UNIQUE INDEX castdoo_registry_channels_server_id_id_uidx
  ON public.castdoo_registry_channels (server_id, id);
ALTER TABLE public.castdoo_registry_channels
  DROP CONSTRAINT castdoo_registry_channels_category_id_fkey;
ALTER TABLE public.castdoo_registry_channels
  ADD CONSTRAINT castdoo_registry_channels_category_server_fk
  FOREIGN KEY (server_id, category_id)
  REFERENCES public.castdoo_registry_categories (server_id, id)
  ON DELETE SET NULL (category_id);
ALTER TABLE public.castdoo_registry_servers
  DROP CONSTRAINT castdoo_registry_servers_default_channel_fk;
ALTER TABLE public.castdoo_registry_servers
  ADD CONSTRAINT castdoo_registry_servers_default_channel_server_fk
  FOREIGN KEY (id, default_channel_id)
  REFERENCES public.castdoo_registry_channels (server_id, id)
  ON DELETE SET NULL (default_channel_id);