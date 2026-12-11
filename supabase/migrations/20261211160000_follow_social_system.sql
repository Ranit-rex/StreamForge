-- CastDoo follow graph, opt-in DMs, and server-enforced profile edit limits.
ALTER TABLE public.profiles
  ADD COLUMN IF NOT EXISTS followers_count integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS following_count integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS dm_enabled boolean NOT NULL DEFAULT false,
  ADD COLUMN IF NOT EXISTS name_change_month date,
  ADD COLUMN IF NOT EXISTS name_change_count integer NOT NULL DEFAULT 0,
  ADD COLUMN IF NOT EXISTS bio_change_month date,
  ADD COLUMN IF NOT EXISTS bio_change_count integer NOT NULL DEFAULT 0;

CREATE TABLE IF NOT EXISTS public.profile_follows (
  follower_profile_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  followed_profile_id uuid NOT NULL REFERENCES public.profiles(id) ON DELETE CASCADE,
  created_at timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT profile_follows_pk PRIMARY KEY (follower_profile_id, followed_profile_id),
  CONSTRAINT profile_follows_not_self CHECK (follower_profile_id <> followed_profile_id)
);

CREATE INDEX IF NOT EXISTS profile_follows_followed_created_idx
  ON public.profile_follows (followed_profile_id, created_at DESC);
CREATE INDEX IF NOT EXISTS profile_follows_follower_created_idx
  ON public.profile_follows (follower_profile_id, created_at DESC);

ALTER TABLE public.profile_follows ENABLE ROW LEVEL SECURITY;
REVOKE ALL ON public.profile_follows FROM anon, authenticated;
GRANT ALL ON public.profile_follows TO service_role;

CREATE OR REPLACE FUNCTION public.castdoo_update_follow_counts()
RETURNS trigger
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    UPDATE public.profiles
      SET following_count = following_count + 1
      WHERE id = NEW.follower_profile_id;
    UPDATE public.profiles
      SET followers_count = followers_count + 1
      WHERE id = NEW.followed_profile_id;
    RETURN NEW;
  ELSIF TG_OP = 'DELETE' THEN
    UPDATE public.profiles
      SET following_count = GREATEST(0, following_count - 1)
      WHERE id = OLD.follower_profile_id;
    UPDATE public.profiles
      SET followers_count = GREATEST(0, followers_count - 1)
      WHERE id = OLD.followed_profile_id;
    RETURN OLD;
  END IF;
  RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS profile_follows_count_insert ON public.profile_follows;
CREATE TRIGGER profile_follows_count_insert
AFTER INSERT ON public.profile_follows
FOR EACH ROW EXECUTE FUNCTION public.castdoo_update_follow_counts();

DROP TRIGGER IF EXISTS profile_follows_count_delete ON public.profile_follows;
CREATE TRIGGER profile_follows_count_delete
AFTER DELETE ON public.profile_follows
FOR EACH ROW EXECUTE FUNCTION public.castdoo_update_follow_counts();

-- Reconcile counters when this migration is first applied.
UPDATE public.profiles p
SET following_count = (SELECT count(*)::integer FROM public.profile_follows f WHERE f.follower_profile_id = p.id),
    followers_count = (SELECT count(*)::integer FROM public.profile_follows f WHERE f.followed_profile_id = p.id);

CREATE OR REPLACE FUNCTION public.castdoo_update_profile(
  p_profile_id uuid,
  p_display_name text DEFAULT NULL,
  p_username text DEFAULT NULL,
  p_bio text DEFAULT NULL
)
RETURNS jsonb
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
  current_profile public.profiles%ROWTYPE;
  month_key date := date_trunc('month', now() AT TIME ZONE 'UTC')::date;
  next_display_name text;
  next_username text;
  next_bio text;
  name_count integer;
  bio_count integer;
  name_changed boolean;
  bio_changed boolean;
  updated_profile public.profiles%ROWTYPE;
BEGIN
  SELECT * INTO current_profile
  FROM public.profiles
  WHERE id = p_profile_id
  FOR UPDATE;

  IF NOT FOUND THEN
    RAISE EXCEPTION 'PROFILE_NOT_FOUND';
  END IF;

  next_display_name := CASE WHEN p_display_name IS NULL THEN current_profile.display_name ELSE btrim(p_display_name) END;
  next_username := CASE WHEN p_username IS NULL THEN current_profile.username ELSE lower(btrim(p_username)) END;
  next_bio := CASE WHEN p_bio IS NULL THEN COALESCE(current_profile.bio, '') ELSE btrim(p_bio) END;

  IF next_display_name IS NULL OR length(next_display_name) < 1 OR length(next_display_name) > 60 THEN
    RAISE EXCEPTION 'INVALID_DISPLAY_NAME';
  END IF;
  IF next_username IS NOT NULL AND next_username <> '' AND next_username !~ '^[a-zA-Z0-9_.]{3,24}$' THEN
    RAISE EXCEPTION 'INVALID_USERNAME';
  END IF;
  IF length(next_bio) > 120 THEN
    RAISE EXCEPTION 'BIO_TOO_LONG';
  END IF;

  name_changed := next_display_name IS DISTINCT FROM current_profile.display_name
    OR next_username IS DISTINCT FROM current_profile.username;
  bio_changed := next_bio IS DISTINCT FROM COALESCE(current_profile.bio, '');

  name_count := CASE WHEN current_profile.name_change_month = month_key THEN current_profile.name_change_count ELSE 0 END;
  bio_count := CASE WHEN current_profile.bio_change_month = month_key THEN current_profile.bio_change_count ELSE 0 END;

  IF name_changed AND name_count >= 2 THEN RAISE EXCEPTION 'NAME_CHANGE_LIMIT'; END IF;
  IF bio_changed AND bio_count >= 5 THEN RAISE EXCEPTION 'BIO_CHANGE_LIMIT'; END IF;

  IF next_username IS NOT NULL AND next_username <> '' AND next_username IS DISTINCT FROM current_profile.username
     AND EXISTS (SELECT 1 FROM public.profiles p WHERE lower(p.username) = next_username AND p.id <> p_profile_id) THEN
    RAISE EXCEPTION 'USERNAME_TAKEN';
  END IF;

  UPDATE public.profiles
  SET display_name = next_display_name,
      username = NULLIF(next_username, ''),
      bio = next_bio,
      name_change_month = CASE WHEN name_changed THEN month_key ELSE current_profile.name_change_month END,
      name_change_count = CASE WHEN name_changed THEN name_count + 1 ELSE name_count END,
      bio_change_month = CASE WHEN bio_changed THEN month_key ELSE current_profile.bio_change_month END,
      bio_change_count = CASE WHEN bio_changed THEN bio_count + 1 ELSE bio_count END
  WHERE id = p_profile_id
  RETURNING * INTO updated_profile;

  RETURN jsonb_build_object(
    'id', updated_profile.id,
    'display_name', updated_profile.display_name,
    'username', updated_profile.username,
    'bio', updated_profile.bio,
    'followers_count', updated_profile.followers_count,
    'following_count', updated_profile.following_count,
    'dm_enabled', updated_profile.dm_enabled,
    'name_changes_remaining', GREATEST(0, 2 - CASE WHEN updated_profile.name_change_month = month_key THEN updated_profile.name_change_count ELSE 0 END),
    'bio_changes_remaining', GREATEST(0, 5 - CASE WHEN updated_profile.bio_change_month = month_key THEN updated_profile.bio_change_count ELSE 0 END)
  );
END;
$$;

REVOKE ALL ON FUNCTION public.castdoo_update_profile(uuid, text, text, text) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.castdoo_update_profile(uuid, text, text, text) TO service_role;
