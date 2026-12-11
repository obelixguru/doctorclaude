-- The questions asked to an AI from the app, and where the child's phone is. Additive only: no existing table
-- is touched, and an app that does not know about them is unaffected. Read and written by the edge functions alone.

-- 1. Who may ask, and how much a day. Nobody on the list, nobody answered: the app's public key is in every copy
--    of the app, so without this list the chat would be a free model for the whole internet.
create table if not exists public.mechabetics_chat_access (
  subject text primary key,
  per_day integer not null default 60,        -- questions a day
  deep_per_day integer not null default 15,   -- of which, answered by the model that thinks longer
  created_at timestamptz not null default now()
);

-- 2. How many were asked. The questions and the answers are never written here: they stay on the phone.
create table if not exists public.mechabetics_chat_use (
  subject text not null,
  day date not null,
  asked integer not null default 0,
  deep integer not null default 0,
  primary key (subject, day)
);

-- One more question (or one more long answer) for this person today. What is left after it, -1 when that person is
-- not on the list, -2 when today's share is used up.
create or replace function public.mechabetics_chat_take(p_subject text, p_deep boolean default false)
returns integer
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_cap integer;
  v_left integer;
begin
  select case when p_deep then a.deep_per_day else a.per_day end into v_cap
  from public.mechabetics_chat_access a where a.subject = p_subject;
  if v_cap is null then return -1; end if;
  if v_cap <= 0 then return -2; end if;
  insert into public.mechabetics_chat_use as u (subject, day, asked, deep)
  values (p_subject, (now() at time zone 'utc')::date, case when p_deep then 0 else 1 end, case when p_deep then 1 else 0 end)
  on conflict (subject, day) do update
    set asked = u.asked + excluded.asked, deep = u.deep + excluded.deep
    where (case when p_deep then u.deep else u.asked end) < v_cap
  returning v_cap - (case when p_deep then u.deep else u.asked end) into v_left;
  return coalesce(v_left, -2);
end;
$$;

-- 3. Where the child's phone is: ONE row, the last place, no history. The place itself is encrypted by the phone with
--    a key this database does not hold. A parent's phone never writes here.
create table if not exists public.mechabetics_place (
  subject text primary key,
  state text not null default 'on' check (state in ('on', 'no_permission', 'gps_off')),
  box text,                                    -- AES-GCM: latitude, longitude, precision, battery
  box_at timestamptz,                          -- when the phone was there
  seen_at timestamptz not null default now(),  -- when the phone last spoke
  asked_at timestamptz                         -- when a parent last looked: the phone then answers more often
);

alter table public.mechabetics_chat_access enable row level security;
alter table public.mechabetics_chat_use enable row level security;
alter table public.mechabetics_place enable row level security;
revoke all on public.mechabetics_chat_access, public.mechabetics_chat_use, public.mechabetics_place from anon, authenticated;
grant select on public.mechabetics_chat_access to service_role;
grant select, insert, update on public.mechabetics_place to service_role;
revoke all on function public.mechabetics_chat_take(text, boolean) from public, anon, authenticated;
grant execute on function public.mechabetics_chat_take(text, boolean) to service_role;
