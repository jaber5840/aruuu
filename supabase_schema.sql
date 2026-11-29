-- ============================================================
-- Zoya Assistant — Supabase Database Schema & Row Level Security
-- Run this once in your Supabase Dashboard -> SQL Editor
-- Also enable "Allow anonymous sign-ins" in:
--   Authentication -> Providers -> Anonymous Sign-Ins (for seamless Zoya Brain sync without sign-in screen)
-- ============================================================

-- 1. Zoya Brain Memories (per-user likes, dislikes, and personal notes)
create table if not exists public.brain_memories (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  category text not null check (category in ('LIKE', 'DISLIKE', 'MEMORY')),
  content text not null check (char_length(content) >= 1 and char_length(content) <= 240),
  source text not null default 'MANUAL' check (source in ('MANUAL', 'VOICE')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create index if not exists idx_brain_memories_user_updated
  on public.brain_memories (user_id, updated_at desc);

alter table public.brain_memories enable row level security;

drop policy if exists "Users can read own brain memories" on public.brain_memories;
create policy "Users can read own brain memories"
  on public.brain_memories for select
  using (auth.uid() = user_id);

drop policy if exists "Users can insert own brain memories" on public.brain_memories;
create policy "Users can insert own brain memories"
  on public.brain_memories for insert
  with check (auth.uid() = user_id);

drop policy if exists "Users can update own brain memories" on public.brain_memories;
create policy "Users can update own brain memories"
  on public.brain_memories for update
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "Users can delete own brain memories" on public.brain_memories;
create policy "Users can delete own brain memories"
  on public.brain_memories for delete
  using (auth.uid() = user_id);

-- 2. Global Update Announcements (readable by all users, write/delete by Admin only)
create table if not exists public.announcements (
  id uuid primary key default gen_random_uuid(),
  title text not null check (char_length(title) >= 1 and char_length(title) <= 100),
  message text not null check (char_length(message) >= 1 and char_length(message) <= 500),
  category text not null default 'UPDATE' check (category in ('UPDATE', 'ANNOUNCEMENT', 'ALERT')),
  author_uid uuid not null references auth.users(id) on delete cascade,
  author_email text not null,
  created_at timestamptz not null default now()
);

create index if not exists idx_announcements_created_at
  on public.announcements (created_at desc);

alter table public.announcements enable row level security;

-- Everyone with the app can receive broadcast updates without signing in
drop policy if exists "Anyone can read announcements" on public.announcements;
create policy "Anyone can read announcements"
  on public.announcements for select
  using (true);

-- Only verified Admin accounts can publish announcements
drop policy if exists "Admins can insert announcements" on public.announcements;
create policy "Admins can insert announcements"
  on public.announcements for insert
  to authenticated
  with check (
    author_uid = auth.uid()
    and lower(coalesce(auth.jwt() ->> 'email', '')) in (
      'jabervai1013@gmail.com',
      'freefirejaber076@gmail.com'
    )
    and lower(author_email) = lower(coalesce(auth.jwt() ->> 'email', ''))
  );

-- Only verified Admin accounts can delete announcements
drop policy if exists "Admins can delete announcements" on public.announcements;
create policy "Admins can delete announcements"
  on public.announcements for delete
  to authenticated
  using (
    lower(coalesce(auth.jwt() ->> 'email', '')) in (
      'jabervai1013@gmail.com',
      'freefirejaber076@gmail.com'
    )
  );

-- Ensure PostgREST roles can access tables (RLS still enforces all permissions above)
grant usage on schema public to anon, authenticated;
grant select, insert, update, delete on table public.brain_memories to authenticated;
grant select on table public.announcements to anon, authenticated;
grant insert, delete on table public.announcements to authenticated;

-- Immediately refresh Supabase PostgREST schema cache
notify pgrst, 'reload schema';
