-- =====================================================================
--  TAXI CONTI — database
--  Da incollare UNA VOLTA SOLA in Supabase → SQL Editor → Run
--  PRIMA crea l'utente del titolare: Authentication → Users → Add user
-- =====================================================================

create extension if not exists pgcrypto;

-- ---------- Tabelle ----------
create table if not exists public.owners (
  user_id uuid primary key references auth.users on delete cascade
);

create table if not exists public.settings (
  id           int primary key default 1 check (id = 1),
  rate         numeric(10,2) not null default 15,      -- € ogni 100 km
  cassa_on     boolean not null default false,
  cassa_start  numeric(10,2) not null default 0,
  cassa_since  timestamptz,
  updated_at   timestamptz not null default now()
);
insert into public.settings (id) values (1) on conflict do nothing;

create table if not exists public.drivers (
  id         bigint generated always as identity primary key,
  name       text not null check (length(trim(name)) between 1 and 60),
  active     boolean not null default true,
  created_at timestamptz not null default now()
);
insert into public.drivers (name)
  select 'Conducente 1' where not exists (select 1 from public.drivers);

create table if not exists public.entries (
  id          uuid primary key,
  created_at  timestamptz not null default now(),
  driver_id   bigint references public.drivers on delete set null,
  driver_name text not null,
  km          numeric(10,1) not null check (km > 0 and km < 5000),
  rate        numeric(10,2) not null,
  amount      numeric(10,2) not null
);
create index if not exists entries_created_idx on public.entries (created_at desc);

create table if not exists public.fuel (
  id         bigint generated always as identity primary key,
  created_at timestamptz not null default now(),
  amount     numeric(10,2) not null check (amount > 0),
  note       text
);

-- Chiave segreta del tablet (va nel link del tablet)
create table if not exists public.devices (
  token      text primary key default encode(gen_random_bytes(18), 'hex'),
  name       text not null default 'Tablet taxi',
  created_at timestamptz not null default now()
);
insert into public.devices (name)
  select 'Tablet taxi' where not exists (select 1 from public.devices);

-- ---------- Chi è il titolare ----------
create or replace function public.is_owner() returns boolean
language sql stable security definer set search_path = public as $$
  select exists (select 1 from public.owners where user_id = auth.uid());
$$;

-- ---------- Sicurezza: solo il titolare legge/scrive le tabelle ----------
alter table public.owners   enable row level security;
alter table public.settings enable row level security;
alter table public.drivers  enable row level security;
alter table public.entries  enable row level security;
alter table public.fuel     enable row level security;
alter table public.devices  enable row level security;

drop policy if exists owner_self on public.owners;
create policy owner_self on public.owners for select to authenticated using (user_id = auth.uid());

do $$
declare t text;
begin
  foreach t in array array['settings','drivers','entries','fuel','devices'] loop
    execute format('drop policy if exists owner_all on public.%I', t);
    execute format('create policy owner_all on public.%I for all to authenticated using (public.is_owner()) with check (public.is_owner())', t);
  end loop;
end $$;

-- ---------- Funzioni del tablet (senza login, solo con la chiave) ----------
-- Il tablet può SOLO: leggere prezzo/conducenti/ultime 5 righe e segnare i km.
create or replace function public.tablet_config(p_token text) returns json
language plpgsql stable security definer set search_path = public as $$
begin
  if not exists (select 1 from devices where token = p_token) then
    raise exception 'invalid_token';
  end if;
  return json_build_object(
    'rate', (select rate from settings where id = 1),
    'drivers', coalesce((select json_agg(json_build_object('id', id, 'name', name) order by name)
                         from drivers where active), '[]'::json),
    'last', coalesce((select json_agg(x) from (
               select created_at, driver_name, km, amount
               from entries order by created_at desc limit 5) x), '[]'::json)
  );
end $$;

create or replace function public.tablet_add_entry(
  p_token text, p_id uuid, p_driver bigint, p_km numeric, p_at timestamptz default now()
) returns json
language plpgsql security definer set search_path = public as $$
declare v_rate numeric; v_name text; v_at timestamptz; v_amount numeric;
begin
  if not exists (select 1 from devices where token = p_token) then
    raise exception 'invalid_token';
  end if;
  if p_km is null or p_km <= 0 or p_km >= 5000 then
    raise exception 'invalid_km';
  end if;
  select name into v_name from drivers where id = p_driver;
  if v_name is null then raise exception 'invalid_driver'; end if;

  -- registrazioni fatte offline: si accetta l'ora del tablet (max 7 giorni indietro)
  v_at := greatest(least(coalesce(p_at, now()), now()), now() - interval '7 days');
  select rate into v_rate from settings where id = 1;
  v_amount := round(p_km * v_rate / 100, 2);

  insert into entries (id, created_at, driver_id, driver_name, km, rate, amount)
  values (p_id, v_at, p_driver, v_name, round(p_km, 1), v_rate, v_amount)
  on conflict (id) do nothing;

  return json_build_object('amount', v_amount, 'rate', v_rate);
end $$;

revoke all on function public.tablet_config(text) from public;
revoke all on function public.tablet_add_entry(text, uuid, bigint, numeric, timestamptz) from public;
grant execute on function public.tablet_config(text) to anon, authenticated;
grant execute on function public.tablet_add_entry(text, uuid, bigint, numeric, timestamptz) to anon, authenticated;
revoke all on function public.is_owner() from public;
grant execute on function public.is_owner() to authenticated;

-- ---------- Permessi per l'app (i progetti nuovi non li danno in automatico) ----------
grant usage on schema public to anon, authenticated;
grant select on public.owners to authenticated;
grant select, insert, update, delete on public.settings, public.drivers, public.entries, public.fuel, public.devices to authenticated;

-- ---------- Collega il titolare ----------
-- Registra come titolare l'utente creato in Authentication → Users
insert into public.owners (user_id)
  select id from auth.users where email = 'taxi.conti.app@gmail.com'
  on conflict do nothing;

-- Controllo finale: deve uscire 1 riga con l'email del titolare
select u.email as titolare from public.owners o join auth.users u on u.id = o.user_id;
