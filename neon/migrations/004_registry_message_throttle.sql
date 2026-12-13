-- Atomic per-member/channel send cooldown metadata.
-- Message bodies remain in Cloudflare R2; this table stores only the last accepted send time.
-- Apply only after the application cutover has been tested and approved.

CREATE TABLE IF NOT EXISTS public.castdoo_registry_message_throttle (
  server_id uuid NOT NULL REFERENCES public.castdoo_registry_servers(id) ON DELETE CASCADE,
  channel_id uuid NOT NULL REFERENCES public.castdoo_registry_channels(id) ON DELETE CASCADE,
  profile_id text NOT NULL,
  last_sent_at timestamptz NOT NULL,
  PRIMARY KEY (server_id, channel_id, profile_id)
);

CREATE INDEX IF NOT EXISTS castdoo_registry_message_throttle_last_sent_idx
  ON public.castdoo_registry_message_throttle (last_sent_at);
