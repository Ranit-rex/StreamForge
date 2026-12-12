-- CastDoo Discord-style server foundation. Supabase is the authorization index;
-- R2 stores the server manifests, profiles/member-list snapshots and settings objects.
create extension if not exists pgcrypto;

create table if not exists public.castdoo_servers (
  id uuid primary key default gen_random_uuid(),
  slug text not null unique check (slug ~ '^[a-z0-9][a-z0-9-]{2,47}$'),
  name text not null check (char_length(name) between 2 and 80),
  description text not null default '' check (char_length(description) <= 500),
  owner_profile_id uuid not null references public.profiles(id) on delete restrict,
  icon_object_key text,
  banner_object_key text,
  visibility text not null default 'public' check (visibility in ('public','private','unlisted')),
  discoverable boolean not null default true,
  default_channel_id uuid,
  r2_manifest_key text not null,
  member_count integer not null default 1 check (member_count >= 0),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create table if not exists public.castdoo_server_roles (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 32),
  color text not null default '#A7B0C0',
  position integer not null default 0,
  permissions jsonb not null default '[]'::jsonb,
  is_system boolean not null default false,
  created_at timestamptz not null default now(),
  unique(server_id, name),
  unique(server_id, id)
);

create table if not exists public.castdoo_server_categories (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  name text not null check (char_length(name) between 1 and 50),
  position integer not null default 0,
  created_at timestamptz not null default now(),
  unique(server_id, id)
);

create table if not exists public.castdoo_server_channels (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  category_id uuid,
  name text not null check (name ~ '^[a-z0-9][a-z0-9-]{0,63}$'),
  topic text not null default '' check (char_length(topic) <= 160),
  channel_type text not null default 'text' check (channel_type = 'text'),
  position integer not null default 0,
  read_only boolean not null default false,
  slow_mode_seconds integer not null default 0 check (slow_mode_seconds between 0 and 21600),
  created_at timestamptz not null default now(),
  unique(server_id, id),
  unique(server_id, name),
  foreign key(server_id, category_id) references public.castdoo_server_categories(server_id, id) on delete set null
);

alter table public.castdoo_servers
  drop constraint if exists castdoo_servers_default_channel_fk;
alter table public.castdoo_servers
  add constraint castdoo_servers_default_channel_fk
  foreign key (id, default_channel_id)
  references public.castdoo_server_channels(server_id, id)
  deferrable initially deferred;

create table if not exists public.castdoo_server_members (
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  profile_id uuid not null references public.profiles(id) on delete cascade,
  role_id uuid,
  nickname text check (nickname is null or char_length(nickname) <= 32),
  joined_at timestamptz not null default now(),
  last_seen_at timestamptz,
  timed_out_until timestamptz,
  primary key(server_id, profile_id),
  foreign key(server_id, role_id) references public.castdoo_server_roles(server_id, id) on delete set null
);

create table if not exists public.castdoo_server_bans (
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  profile_id uuid not null references public.profiles(id) on delete cascade,
  actor_profile_id uuid not null references public.profiles(id) on delete restrict,
  reason text not null default '' check (char_length(reason) <= 300),
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  primary key(server_id, profile_id)
);

create table if not exists public.castdoo_server_invites (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null references public.castdoo_servers(id) on delete cascade,
  code text not null unique check (code ~ '^[A-Za-z0-9]{8,16}$'),
  created_by uuid not null references public.profiles(id) on delete restrict,
  max_uses integer check (max_uses is null or max_uses > 0),
  uses integer not null default 0 check (uses >= 0),
  expires_at timestamptz,
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create table if not exists public.castdoo_channel_messages (
  id uuid primary key default gen_random_uuid(),
  server_id uuid not null,
  channel_id uuid not null,
  sender_profile_id uuid not null references public.profiles(id) on delete restrict,
  content text not null check (char_length(content) between 1 and 4000),
  edited_at timestamptz,
  deleted_at timestamptz,
  created_at timestamptz not null default now(),
  foreign key(server_id, channel_id) references public.castdoo_server_channels(server_id, id) on delete cascade
);

create index if not exists castdoo_servers_discover_idx on public.castdoo_servers(visibility, discoverable, created_at desc) where deleted_at is null;
create index if not exists castdoo_server_members_profile_idx on public.castdoo_server_members(profile_id, joined_at desc);
create index if not exists castdoo_server_channels_server_idx on public.castdoo_server_channels(server_id, position);
create index if not exists castdoo_channel_messages_channel_idx on public.castdoo_channel_messages(channel_id, created_at desc) where deleted_at is null;
create index if not exists castdoo_server_invites_code_idx on public.castdoo_server_invites(code) where revoked_at is null;

alter table public.castdoo_servers enable row level security;
alter table public.castdoo_server_roles enable row level security;
alter table public.castdoo_server_categories enable row level security;
alter table public.castdoo_server_channels enable row level security;
alter table public.castdoo_server_members enable row level security;
alter table public.castdoo_server_bans enable row level security;
alter table public.castdoo_server_invites enable row level security;
alter table public.castdoo_channel_messages enable row level security;

revoke all on public.castdoo_servers, public.castdoo_server_roles, public.castdoo_server_categories,
  public.castdoo_server_channels, public.castdoo_server_members, public.castdoo_server_bans,
  public.castdoo_server_invites, public.castdoo_channel_messages from anon, authenticated;

comment on table public.castdoo_servers is 'Server metadata index; full server manifests are mirrored to Cloudflare R2.';
comment on table public.castdoo_server_members is 'Authoritative membership/authorization index; R2 stores a member-list snapshot for server-side discovery.';
comment on table public.castdoo_channel_messages is 'Initial text-only server channel messages; future channel types can be added without changing server identity.';
