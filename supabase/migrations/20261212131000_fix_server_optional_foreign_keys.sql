alter table public.castdoo_server_channels
  drop constraint if exists castdoo_server_channels_server_id_category_id_fkey;
alter table public.castdoo_server_channels
  add constraint castdoo_server_channels_category_fk
  foreign key (server_id, category_id)
  references public.castdoo_server_categories(server_id, id)
  on delete set null (category_id);

alter table public.castdoo_server_members
  drop constraint if exists castdoo_server_members_server_id_role_id_fkey;
alter table public.castdoo_server_members
  add constraint castdoo_server_members_role_fk
  foreign key (server_id, role_id)
  references public.castdoo_server_roles(server_id, id)
  on delete set null (role_id);