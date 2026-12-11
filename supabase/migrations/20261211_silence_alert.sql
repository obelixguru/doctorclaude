-- The monitor says once on Telegram that a person's readings have stopped, and quietly when they are back.
-- This is the mark of the one already said, cleared when the readings come back.
alter table public.mechabetics_monitor_state add column if not exists silent_notified_at timestamptz;
