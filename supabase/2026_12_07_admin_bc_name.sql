-- Store each admin's one-time BC Name in public.profiles and mirror it in app_settings.
-- Safe to run repeatedly on existing Supabase projects.

alter table if exists public.profiles
    add column if not exists bc_name text not null default '';

alter table if exists public.app_settings
    add column if not exists audit_bc_name text not null default '';
