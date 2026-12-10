-- The 2-week challenge and its weekly quiz. Additive only: no existing table is touched, and an app that
-- does not know about them is unaffected. Read and written by the edge function alone.

-- 1. What was agreed for one person. No row, no challenge. Change a row and the phones follow.
create table if not exists public.mechabetics_challenge (
  subject text primary key,
  start_date date not null,                      -- first day of challenge 1, a Monday
  rewards jsonb not null default '{}'::jsonb,    -- {"B": 0, "B+": 0, "A": 0, "A+": 0}
  baseline_ref real,                             -- the fortnight before, when a phone cannot read it itself
  school_level text,                             -- the year and the country, as the school names them
  school_topics text,                            -- optional: the programme of the year, term by term
  school_language text,                          -- optional: a second school language
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- 2. One quiz a week and its answers.
create table if not exists public.mechabetics_quiz (
  subject text not null,
  week integer not null,                         -- 0 = the first week of challenge 1
  pack jsonb,                                    -- null while it is being written
  parts jsonb not null default '{}'::jsonb,      -- what the models have written so far, by subject
  answers jsonb not null default '{}'::jsonb,    -- question id -> the place chosen, first answer only
  source text,                                   -- a bank week, or the models that wrote and checked it
  claimed_at timestamptz,
  tries integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  primary key (subject, week)
);

-- 3. Hand-written weeks, for when the models have not delivered. They depend on the school year, so they
--    live here and not in the code. Same shape as mechabetics_quiz.pack -> questions.
create table if not exists public.mechabetics_quiz_bank (
  id text primary key,
  questions jsonb not null
);

alter table public.mechabetics_challenge enable row level security;
alter table public.mechabetics_quiz enable row level security;
alter table public.mechabetics_quiz_bank enable row level security;
revoke all on public.mechabetics_challenge, public.mechabetics_quiz, public.mechabetics_quiz_bank from anon, authenticated;
-- Nobody but the functions reads it: revoked explicitly, though row level security already answered nothing.
revoke all on public.mechabetics_voice_log from anon, authenticated;
grant select on public.mechabetics_challenge, public.mechabetics_quiz_bank to service_role;
grant select, insert, update on public.mechabetics_quiz to service_role;
