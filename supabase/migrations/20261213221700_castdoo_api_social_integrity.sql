-- CastDoo API social integrity: presence storage and maintained follow counters.
CREATE TABLE IF NOT EXISTS public.user_presence (
  profile_id uuid PRIMARY KEY REFERENCES public.profiles(id) ON DELETE CASCADE,
  status text NOT NULL DEFAULT 'online' CHECK (status IN ('online','away','offline')),
  last_seen_at timestamptz NOT NULL DEFAULT now()
);

UPDATE public.profiles p SET
  followers_count = (SELECT count(*)::integer FROM public.profile_follows f WHERE f.followed_profile_id = p.id),
  following_count = (SELECT count(*)::integer FROM public.profile_follows f WHERE f.follower_profile_id = p.id);

CREATE OR REPLACE FUNCTION public.castdoo_sync_follow_counts() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  IF TG_OP = 'INSERT' THEN
    UPDATE public.profiles SET following_count = (SELECT count(*)::integer FROM public.profile_follows WHERE follower_profile_id = NEW.follower_profile_id) WHERE id = NEW.follower_profile_id;
    UPDATE public.profiles SET followers_count = (SELECT count(*)::integer FROM public.profile_follows WHERE followed_profile_id = NEW.followed_profile_id) WHERE id = NEW.followed_profile_id;
    RETURN NEW;
  ELSIF TG_OP = 'DELETE' THEN
    UPDATE public.profiles SET following_count = (SELECT count(*)::integer FROM public.profile_follows WHERE follower_profile_id = OLD.follower_profile_id) WHERE id = OLD.follower_profile_id;
    UPDATE public.profiles SET followers_count = (SELECT count(*)::integer FROM public.profile_follows WHERE followed_profile_id = OLD.followed_profile_id) WHERE id = OLD.followed_profile_id;
    RETURN OLD;
  END IF;
  RETURN NULL;
END;
$$;

DROP TRIGGER IF EXISTS castdoo_follow_counts_after_change ON public.profile_follows;
CREATE TRIGGER castdoo_follow_counts_after_change
AFTER INSERT OR DELETE ON public.profile_follows
FOR EACH ROW EXECUTE FUNCTION public.castdoo_sync_follow_counts();
