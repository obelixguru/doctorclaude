-- Dr Claude v4.0. Run this BEFORE deploying the functions: they read these columns.
-- Additive only. Nothing is deleted.

-- 1. Where each reading comes from, and which ones are not to be trusted.
alter table public.mechabetics_readings
  add column if not exists source text,
  add column if not exists suspect boolean not null default false;

-- 2. What the decision has to remember between two analyses.
alter table public.mechabetics_profiles
  add column if not exists no_insulin_confirmed_at timestamptz,
  add column if not exists pending_action jsonb,
  add column if not exists basal_changed_at timestamptz,
  add column if not exists tz_offset_min integer;

alter table public.mechabetics_coach_log add column if not exists decision jsonb;
alter table public.mechabetics_voice_log add column if not exists action text;

-- 3. What the app learns from each person's history. Service role only.
create table if not exists public.mechabetics_models (
  subject text primary key,
  model jsonb not null,
  fitted_at timestamptz not null default now()
);
alter table public.mechabetics_models enable row level security;
revoke all on table public.mechabetics_models from anon, authenticated;

-- 4. Five-minute series for the learner, as ONE value: PostgREST caps a response at 1000 rows and a
-- few months of buckets is far more.
create or replace function public.mechabetics_series5(p_subject text, p_since timestamptz)
returns jsonb language sql security definer set search_path to 'public' as $fn$
  select coalesce(jsonb_agg(jsonb_build_array(b, v) order by b), '[]'::jsonb)
  from (
    select (floor(extract(epoch from ts) / 300) * 300)::bigint as b, round(avg(value_mgdl))::int as v
    from public.mechabetics_readings
    where subject = p_subject and ts >= p_since and not suspect and value_mgdl > 0
    group by 1
  ) q;
$fn$;
-- A new SECURITY DEFINER function is executable by PUBLIC until told otherwise.
revoke all on function public.mechabetics_series5(text, timestamptz) from public, anon, authenticated;
grant execute on function public.mechabetics_series5(text, timestamptz) to service_role;

-- 5. Stats and GMI stop counting suspect rows. CREATE OR REPLACE keeps the existing grants.
do $$
declare d text;
begin
  select pg_get_functiondef('public.mechabetics_stats(text,integer)'::regprocedure) into d;
  if position('NOT suspect' in d) = 0 then
    d := replace(d, 'FROM public.mechabetics_readings WHERE subject = p_subject',
                    'FROM public.mechabetics_readings WHERE subject = p_subject AND NOT suspect');
    execute d;
  end if;
  select pg_get_functiondef('public.mechabetics_gmi(text,integer)'::regprocedure) into d;
  if position('not suspect' in d) = 0 then
    d := replace(d, 'where subject = p_subject', 'where subject = p_subject and not suspect');
    execute d;
  end if;
end $$;
