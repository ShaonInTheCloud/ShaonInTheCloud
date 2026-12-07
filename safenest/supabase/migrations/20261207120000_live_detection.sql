-- Live detection: finds from phones and the daily hunter feed the review queue; strong finds are promoted
-- automatically (confidence HIGH with a verified 'detector' source) and ship to every phone in the signed catalog.

-- New evidence kinds for gambling_domains sources.
alter table public.domain_sources drop constraint if exists domain_sources_source_type_check;
alter table public.domain_sources add constraint domain_sources_source_type_check check (source_type in
  ('regulator','government','reporting','operator','discovery','user','detector','certificate','social','community'));

-- What phones send: names their detector flagged, and links users shared from ads or posts.
-- No account, IP address or device identifier is stored.
create table public.detection_reports (
  id bigint generated always as identity primary key,
  kind text not null check (kind in ('web','app','vpn_app','link')),
  value text not null check (
    (kind = 'web' and length(value) <= 253 and value ~ '^[a-z0-9-]+(\.[a-z0-9-]+)+$') or
    (kind in ('app','vpn_app') and length(value) <= 255 and value ~ '^[a-z_][a-z0-9_]*(\.[a-z_][a-z0-9_]*)+$') or
    (kind = 'link' and length(value) <= 512 and value ~ '^https?://[^[:space:]]+$')),
  label text check (label is null or length(label) <= 80),
  max_score real not null default 0 check (max_score between 0 and 1),
  model_revision integer not null default 0 check (model_revision >= 0),
  report_count integer not null default 1 check (report_count >= 1),
  blocked_count integer not null default 0 check (blocked_count >= 0),
  status text not null default 'new' check (status in ('new','probed','promoted','rejected')),
  result jsonb not null default '{}',
  first_seen timestamptz not null default now(),
  last_seen timestamptz not null default now(),
  unique (kind, value));
create index detection_reports_queue on public.detection_reports (status, last_seen desc);

alter table public.detection_reports enable row level security;
revoke all on public.detection_reports from anon, authenticated;
grant all on public.detection_reports to service_role;
grant select, update on public.detection_reports to authenticated;
create policy admin_read on public.detection_reports for select to authenticated
  using ((select auth.jwt()->'app_metadata'->>'safenest_admin') = 'true');
create policy admin_write on public.detection_reports for update to authenticated
  using ((select auth.jwt()->'app_metadata'->>'safenest_admin') = 'true')
  with check ((select auth.jwt()->'app_metadata'->>'safenest_admin') = 'true');

-- Called only by the detection-report Edge Function (service role). Validates every row; one bad row rejects the batch.
create function public.record_detection_reports(p_reports jsonb) returns jsonb
language plpgsql security definer set search_path = '' as $$
declare r jsonb; n integer := 0;
begin
  if jsonb_typeof(p_reports) <> 'array' or jsonb_array_length(p_reports) not between 1 and 25 then
    raise exception 'invalid_reports';
  end if;
  for r in select * from jsonb_array_elements(p_reports) loop
    insert into public.detection_reports as d (kind, value, label, max_score, model_revision, blocked_count)
    values (r->>'kind', r->>'value', nullif(r->>'label',''), coalesce((r->>'score')::real, 0),
            coalesce((r->>'model_revision')::integer, 0), case when (r->>'blocked')::boolean then 1 else 0 end)
    on conflict (kind, value) do update set
      report_count = d.report_count + 1,
      blocked_count = d.blocked_count + excluded.blocked_count,
      max_score = greatest(d.max_score, excluded.max_score),
      model_revision = greatest(d.model_revision, excluded.model_revision),
      label = coalesce(d.label, excluded.label),
      last_seen = now(),
      -- A rejected name that keeps being reported goes back for another look, at most once a week.
      status = case when d.status = 'rejected' and d.last_seen < now() - interval '7 days' then 'new' else d.status end;
    n := n + 1;
  end loop;
  return jsonb_build_object('accepted', n);
end $$;
revoke all on function public.record_detection_reports(jsonb) from public, anon, authenticated;
grant execute on function public.record_detection_reports(jsonb) to service_role;

-- Signed IP list releases: single server addresses that host several confirmed gambling domains (see intelligence/src/ips.mjs).
create table public.ip_blocklist_versions (
  id uuid primary key default gen_random_uuid(),
  version bigint unique not null check (version > 0),
  generated_at timestamptz not null,
  expires_at timestamptz not null check (expires_at > generated_at),
  ip_count integer not null check (ip_count between 0 and 3000),
  checksum text not null check (checksum ~ '^[0-9a-f]{64}$'),
  ips jsonb not null check (jsonb_typeof(ips) = 'array'),
  envelope text not null check (length(envelope) < 1000000),
  public_key text not null);
alter table public.ip_blocklist_versions enable row level security;
revoke all on public.ip_blocklist_versions from anon, authenticated;
grant all on public.ip_blocklist_versions to service_role;
grant select on public.ip_blocklist_versions to authenticated;
create policy admin_read on public.ip_blocklist_versions for select to authenticated
  using ((select auth.jwt()->'app_metadata'->>'safenest_admin') = 'true');
