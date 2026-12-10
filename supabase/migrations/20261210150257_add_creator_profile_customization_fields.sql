ALTER TABLE public.profiles
  ADD COLUMN IF NOT EXISTS banner_id text NOT NULL DEFAULT 'castdoo',
  ADD COLUMN IF NOT EXISTS avatar_id text NOT NULL DEFAULT 'photo';
