-- Discovery-owned data lives in Neon. Supabase Auth and profiles remain authoritative.
-- Follow/block relationships remain in Supabase because messaging and profile permissions use them.
CREATE TABLE IF NOT EXISTS public.discovery_posts (
  id uuid PRIMARY KEY,
  author_profile_id uuid NOT NULL,
  parent_post_id uuid NULL REFERENCES public.discovery_posts(id) ON DELETE CASCADE,
  repost_of uuid NULL REFERENCES public.discovery_posts(id) ON DELETE SET NULL,
  body text NOT NULL DEFAULT '' CHECK (char_length(body) <= 2000),
  media_url text NULL,
  media_object_key text NULL,
  media_type text NULL CHECK (media_type IS NULL OR media_type IN ('image','video','audio')),
  media_mime_type text NULL,
  media_size_bytes bigint NULL CHECK (media_size_bytes IS NULL OR media_size_bytes >= 0),
  thumbnail_object_key text NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  edited_at timestamptz NULL,
  deleted_at timestamptz NULL
);
CREATE INDEX IF NOT EXISTS discovery_posts_feed_idx ON public.discovery_posts (created_at DESC, id DESC) WHERE deleted_at IS NULL AND parent_post_id IS NULL;
CREATE INDEX IF NOT EXISTS discovery_posts_author_idx ON public.discovery_posts (author_profile_id, created_at DESC) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS discovery_posts_parent_idx ON public.discovery_posts (parent_post_id, created_at ASC) WHERE deleted_at IS NULL;
CREATE TABLE IF NOT EXISTS public.discovery_post_likes (
  post_id uuid NOT NULL REFERENCES public.discovery_posts(id) ON DELETE CASCADE,
  profile_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (post_id, profile_id)
);
CREATE INDEX IF NOT EXISTS discovery_post_likes_profile_idx ON public.discovery_post_likes (profile_id, created_at DESC);
CREATE TABLE IF NOT EXISTS public.discovery_post_reposts (
  post_id uuid NOT NULL REFERENCES public.discovery_posts(id) ON DELETE CASCADE,
  profile_id uuid NOT NULL,
  created_at timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (post_id, profile_id)
);
CREATE TABLE IF NOT EXISTS public.discovery_post_reports (
  id uuid PRIMARY KEY,
  post_id uuid NOT NULL REFERENCES public.discovery_posts(id) ON DELETE CASCADE,
  reporter_profile_id uuid NOT NULL,
  reason text NOT NULL CHECK (char_length(reason) BETWEEN 1 AND 80),
  details text NOT NULL DEFAULT '' CHECK (char_length(details) <= 1000),
  status text NOT NULL DEFAULT 'open' CHECK (status IN ('open','reviewing','resolved','dismissed')),
  created_at timestamptz NOT NULL DEFAULT now(),
  UNIQUE (post_id, reporter_profile_id)
);
CREATE INDEX IF NOT EXISTS discovery_post_reports_status_idx ON public.discovery_post_reports (status, created_at DESC);
CREATE TABLE IF NOT EXISTS public.discovery_post_impressions (
  profile_id uuid NOT NULL,
  post_id uuid NOT NULL REFERENCES public.discovery_posts(id) ON DELETE CASCADE,
  last_viewed_at timestamptz NOT NULL DEFAULT now(),
  view_count integer NOT NULL DEFAULT 1 CHECK (view_count > 0),
  total_dwell_ms bigint NOT NULL DEFAULT 0 CHECK (total_dwell_ms >= 0),
  PRIMARY KEY (profile_id, post_id)
);
CREATE INDEX IF NOT EXISTS discovery_post_impressions_recent_idx ON public.discovery_post_impressions (profile_id, last_viewed_at DESC);
CREATE TABLE IF NOT EXISTS public.discovery_settings (
  id boolean PRIMARY KEY DEFAULT true CHECK (id = true),
  access_mode text NOT NULL DEFAULT 'private' CHECK (access_mode IN ('private','public')),
  updated_at timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE IF NOT EXISTS public.discovery_allowed_emails (
  email text PRIMARY KEY,
  added_at timestamptz NOT NULL DEFAULT now(),
  added_by text NOT NULL DEFAULT 'admin'
);
CREATE TABLE IF NOT EXISTS public.discovery_audit_logs (
  id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor text NOT NULL DEFAULT 'admin',
  action text NOT NULL,
  target_id text NULL,
  details jsonb NOT NULL DEFAULT '{}'::jsonb,
  created_at timestamptz NOT NULL DEFAULT now()
);