create table if not exists public.castdoo_chat_keys (
  profile_id uuid primary key references public.profiles(id) on delete cascade,
  public_key text not null,
  updated_at timestamptz not null default now()
);
create table if not exists public.castdoo_chat_groups (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(name) between 1 and 64),
  owner_profile_id uuid not null references public.profiles(id) on delete cascade,
  created_at timestamptz not null default now()
);
create table if not exists public.castdoo_chat_group_members (
  group_id uuid not null references public.castdoo_chat_groups(id) on delete cascade,
  profile_id uuid not null references public.profiles(id) on delete cascade,
  joined_at timestamptz not null default now(),
  primary key (group_id, profile_id)
);
create table if not exists public.castdoo_chat_ephemeral_messages (
  id uuid primary key default gen_random_uuid(),
  message_id text not null,
  conversation_id text not null,
  kind text not null check (kind in ('direct_message','group_message','group_key')),
  sender_profile_id uuid not null references public.profiles(id) on delete cascade,
  recipient_profile_id uuid not null references public.profiles(id) on delete cascade,
  sender_name text not null default 'CastDoo User',
  envelope jsonb not null,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '24 hours'),
  delivered_at timestamptz,
  deleted_at timestamptz,
  unique (message_id, recipient_profile_id)
);
create index if not exists castdoo_chat_pending_recipient_idx
  on public.castdoo_chat_ephemeral_messages(recipient_profile_id, expires_at, created_at)
  where delivered_at is null and deleted_at is null;
create index if not exists castdoo_chat_message_id_idx
  on public.castdoo_chat_ephemeral_messages(message_id, expires_at);
create table if not exists public.castdoo_chat_ephemeral_actions (
  id uuid primary key default gen_random_uuid(),
  message_id text not null,
  conversation_id text not null,
  actor_profile_id uuid not null references public.profiles(id) on delete cascade,
  recipient_profile_id uuid not null references public.profiles(id) on delete cascade,
  action text not null check (action in ('reaction','delete_for_everyone')),
  value text not null default '',
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '24 hours')
);
create index if not exists castdoo_chat_actions_recipient_idx
  on public.castdoo_chat_ephemeral_actions(recipient_profile_id, expires_at, created_at);
alter table public.castdoo_chat_keys enable row level security;
alter table public.castdoo_chat_groups enable row level security;
alter table public.castdoo_chat_group_members enable row level security;
alter table public.castdoo_chat_ephemeral_messages enable row level security;
alter table public.castdoo_chat_ephemeral_actions enable row level security;
revoke all on public.castdoo_chat_keys, public.castdoo_chat_groups,
  public.castdoo_chat_group_members, public.castdoo_chat_ephemeral_messages,
  public.castdoo_chat_ephemeral_actions from anon, authenticated;
create or replace function public.castdoo_chat_expire_ephemeral()
returns void language sql security definer set search_path = public
as $$
  delete from public.castdoo_chat_ephemeral_messages where expires_at <= now();
  delete from public.castdoo_chat_ephemeral_actions where expires_at <= now();
$$;
revoke all on function public.castdoo_chat_expire_ephemeral() from public, anon, authenticated;
do $$
begin
  if not exists (select 1 from cron.job where jobname = 'castdoo-chat-expire-every-minute') then
    perform cron.schedule('castdoo-chat-expire-every-minute', '* * * * *',
      'select public.castdoo_chat_expire_ephemeral();');
  end if;
end $$;
