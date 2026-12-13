create table if not exists public.discovery_post_impressions (
  profile_id uuid not null references public.profiles(id) on delete cascade,
  post_id uuid not null references public.discovery_posts(id) on delete cascade,
  last_viewed_at timestamptz not null default now(),
  view_count integer not null default 1 check (view_count > 0),
  total_dwell_ms bigint not null default 0 check (total_dwell_ms >= 0),
  primary key (profile_id, post_id)
);
create index if not exists discovery_post_impressions_recent_idx
  on public.discovery_post_impressions (profile_id, last_viewed_at desc);
alter table public.discovery_post_impressions enable row level security;
revoke all on public.discovery_post_impressions from anon, authenticated;
grant all on public.discovery_post_impressions to service_role;

create or replace function public.discovery_ranked_feed(
  p_viewer uuid, p_query text default '', p_mode text default 'for_you',
  p_as_of timestamptz default now(), p_cursor_score numeric default null,
  p_cursor_created_at timestamptz default null, p_cursor_id uuid default null,
  p_limit integer default 10
)
returns table (
  id uuid, author_profile_id uuid, parent_post_id uuid, repost_of uuid,
  body text, media_url text, created_at timestamptz, edited_at timestamptz,
  like_count bigint, reply_count bigint, liked_by_me boolean, score numeric
)
language sql stable security definer set search_path = public
as $$
  with base as (
    select p.id,p.author_profile_id,p.parent_post_id,p.repost_of,p.body,p.media_url,p.created_at,p.edited_at,
      coalesce(l.like_count,0)::bigint as like_count,coalesce(r.reply_count,0)::bigint as reply_count,
      coalesce(l.mine,false) as liked_by_me,
      exists(select 1 from public.profile_follows f where f.follower_profile_id=p_viewer and f.followed_profile_id=p.author_profile_id) as author_followed,
      i.last_viewed_at,coalesce(i.total_dwell_ms,0)::bigint as total_dwell_ms
    from public.discovery_posts p
    left join lateral (select count(*) as like_count,bool_or(x.profile_id=p_viewer) as mine from public.discovery_post_likes x where x.post_id=p.id) l on true
    left join lateral (select count(*) as reply_count from public.discovery_posts x where x.parent_post_id=p.id and x.deleted_at is null) r on true
    left join public.discovery_post_impressions i on i.profile_id=p_viewer and i.post_id=p.id
    where p.deleted_at is null and p.parent_post_id is null
      and (coalesce(trim(p_query),'')='' or position(lower(trim(p_query)) in lower(p.body))>0
        or exists(select 1 from public.profiles a where a.id=p.author_profile_id and
          (position(lower(trim(p_query)) in lower(coalesce(a.display_name,'')))>0 or position(lower(trim(p_query)) in lower(coalesce(a.username,'')))>0)))
      and not exists(select 1 from public.profile_blocks b where
        (b.blocker_profile_id=p_viewer and b.blocked_profile_id=p.author_profile_id) or
        (b.blocker_profile_id=p.author_profile_id and b.blocked_profile_id=p_viewer))
  ),
  scored as (
    select base.*,
      case when lower(coalesce(p_mode,'for_you'))='latest'
        then extract(epoch from base.created_at)::numeric
        else (
          (1.0/(1.0+greatest(0,extract(epoch from (p_as_of-base.created_at))/3600.0)/30.0))
          +(ln(1.0+(base.like_count*2.0)+(base.reply_count*3.0))*0.11)
          +(case when base.author_followed then 0.42 else 0 end)
          +(case when base.author_profile_id=p_viewer then 0.08 else 0 end)
          -(case when base.last_viewed_at>p_as_of-interval '24 hours'
            then case when base.total_dwell_ms>=8000 then 0.34 else 0.18 end else 0 end)
          +((abs(hashtext(base.author_profile_id::text||date_trunc('day',p_as_of)::text))%1000)::numeric/100000.0)
        )::numeric end as raw_score
    from base
  ),
  diversified as (
    select scored.*,(raw_score/(1.0+(row_number() over(partition by author_profile_id order by raw_score desc,created_at desc,id desc)-1)*0.28))::numeric as ranked_score
    from scored
  )
  select d.id,d.author_profile_id,d.parent_post_id,d.repost_of,d.body,d.media_url,d.created_at,d.edited_at,
    d.like_count,d.reply_count,d.liked_by_me,d.ranked_score
  from diversified d
  where p_cursor_score is null or (d.ranked_score,d.created_at,d.id)<(p_cursor_score,p_cursor_created_at,p_cursor_id)
  order by d.ranked_score desc,d.created_at desc,d.id desc
  limit greatest(1,least(coalesce(p_limit,10),30));
$$;
revoke all on function public.discovery_ranked_feed(uuid,text,text,timestamptz,numeric,timestamptz,uuid,integer) from public,anon,authenticated;
grant execute on function public.discovery_ranked_feed(uuid,text,text,timestamptz,numeric,timestamptz,uuid,integer) to service_role;

create or replace function public.record_discovery_impressions(p_viewer uuid,p_post_ids uuid[],p_dwell_ms integer default 0)
returns void language sql volatile security definer set search_path = public
as $$
  insert into public.discovery_post_impressions(profile_id,post_id,last_viewed_at,view_count,total_dwell_ms)
  select p_viewer,post_id,now(),1,greatest(0,least(coalesce(p_dwell_ms,0),30000))
  from unnest(coalesce(p_post_ids,'{}'::uuid[])) as post_id
  where exists(select 1 from public.discovery_posts p where p.id=post_id and p.deleted_at is null and p.parent_post_id is null)
  on conflict(profile_id,post_id) do update set last_viewed_at=excluded.last_viewed_at,
    view_count=public.discovery_post_impressions.view_count+1,
    total_dwell_ms=least(300000,public.discovery_post_impressions.total_dwell_ms+excluded.total_dwell_ms);
$$;
revoke all on function public.record_discovery_impressions(uuid,uuid[],integer) from public,anon,authenticated;
grant execute on function public.record_discovery_impressions(uuid,uuid[],integer) to service_role;
