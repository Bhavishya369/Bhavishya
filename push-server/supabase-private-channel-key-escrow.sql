-- Run in the Supabase SQL Editor for the project used by the push server.
-- The Render service encrypts room keys before writing them here.
create table if not exists public.private_channel_key_escrow (
  channel_id text primary key check (channel_id ~ '^p-[0-9]{3}$'),
  encrypted_key text not null,
  nonce text not null,
  auth_tag text not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

alter table public.private_channel_key_escrow enable row level security;
revoke all on table public.private_channel_key_escrow from anon, authenticated;
grant select, insert, update, delete on table public.private_channel_key_escrow to service_role;
