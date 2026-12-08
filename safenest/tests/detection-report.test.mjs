import test from 'node:test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {PGlite} from '@electric-sql/pglite';
import {handleDetectionReport, validReport} from '../supabase/functions/detection-report/handler.mjs';

const env = {SAFENEST_PUBLISHABLE_KEY: 'sb_publishable_test'};
const post = (body, key = 'sb_publishable_test') => new Request('https://x.test/functions/v1/detection-report', {
  method: 'POST', headers: {apikey: key, 'content-type': 'application/json'}, body: typeof body === 'string' ? body : JSON.stringify(body)});

test('report validation accepts flagged names and shared links only', () => {
  assert.ok(validReport({kind: 'web', value: 'jeetbuzz-bd.live', score: 0.99, model_revision: 1, blocked: true}));
  assert.ok(validReport({kind: 'app', value: 'com.jeetbuzz.app', label: 'JeetBuzz', score: 0.9}));
  assert.ok(validReport({kind: 'link', value: 'https://l.facebook.com/l.php?u=https%3A%2F%2Fbaji.live'}));
  for (const bad of [null, [], {kind: 'web', value: 'Not A Host'}, {kind: 'web', value: 'a.com', history: ['x']},
    {kind: 'app', value: 'com.x', label: 'a\nb'}, {kind: 'web', value: 'a.com', score: 2}, {kind: 'link', value: 'javascript:alert(1)'},
    {kind: 'link', value: 'https://user:pw@a.com/'}, {kind: 'other', value: 'a.com'}, {kind: 'web', value: 'a.com', blocked: 'yes'}])
    assert.equal(validReport(bad), null, JSON.stringify(bad));
});

test('handler requires the app key, bounds batches and never forwards invalid rows', async () => {
  const calls = [];
  const rpc = async (name, args) => { calls.push([name, args]); return {accepted: args.p_reports.length}; };
  assert.equal((await handleDetectionReport(post({reports: [{kind: 'web', value: 'a.com'}]}, 'wrong'), env, {rpc})).status, 401);
  assert.equal((await handleDetectionReport(new Request('https://x.test', {method: 'GET'}), env, {rpc})).status, 405);
  assert.equal((await handleDetectionReport(post('not json'), env, {rpc})).status, 400);
  assert.equal((await handleDetectionReport(post({reports: []}), env, {rpc})).status, 400);
  assert.equal((await handleDetectionReport(post({reports: Array(26).fill({kind: 'web', value: 'a.com'})}), env, {rpc})).status, 400);
  assert.equal((await handleDetectionReport(post({reports: [{kind: 'web', value: 'a.com'}, {kind: 'web', value: 'bad host'}]}), env, {rpc})).status, 400);
  assert.equal(calls.length, 0);
  const ok = await handleDetectionReport(post({reports: [{kind: 'web', value: 'babu88a.com', score: 0.995, model_revision: 1, blocked: true}]}), env, {rpc});
  assert.equal(ok.status, 200);
  assert.deepEqual(await ok.json(), {accepted: 1});
  assert.equal(calls[0][0], 'record_detection_reports');
});

test('review queue counts repeat reports, is private and only the service role can write', async () => {
  const db = new PGlite();
  try {
    await db.exec(`create role anon;create role authenticated;create role service_role bypassrls;create schema auth;
      create function auth.uid() returns uuid language sql as $$select nullif(current_setting('request.jwt.claim.sub',true),'')::uuid$$;
      create function auth.jwt() returns jsonb language sql as $$select coalesce(nullif(current_setting('request.jwt.claims',true),''),'{}')::jsonb$$;
      grant usage on schema auth to authenticated,anon,service_role;grant usage on schema public to anon,authenticated,service_role;`);
    await db.exec(await readFile(new URL('../supabase/migrations/20260929092635_gambling_intelligence.sql', import.meta.url), 'utf8'));
    await db.exec(await readFile(new URL('../supabase/migrations/20261207120000_live_detection.sql', import.meta.url), 'utf8'));
    await db.exec('set role service_role');
    const send = reports => db.query('select public.record_detection_reports($1::jsonb) r', [JSON.stringify(reports)]);
    await send([{kind: 'web', value: 'babu88a.com', score: 0.91, model_revision: 1, blocked: false}]);
    await send([{kind: 'web', value: 'babu88a.com', score: 0.995, model_revision: 2, blocked: true}, {kind: 'link', value: 'https://fb.me/abc'}]);
    const row = (await db.query("select * from detection_reports where value='babu88a.com'")).rows[0];
    assert.equal(row.report_count, 2); assert.equal(row.blocked_count, 1); assert.equal(row.model_revision, 2);
    assert.ok(Math.abs(row.max_score - 0.995) < 1e-6); assert.equal(row.status, 'new');
    await assert.rejects(send([{kind: 'web', value: 'Bad Host'}]));
    await assert.rejects(send([]));
    // Detector evidence is now a valid source kind for promoted domains.
    await db.exec(`insert into gambling_domains(domain,registrable_domain) values('babu88a.com','babu88a.com');
      insert into domain_sources(domain_id,source_name,source_url,source_type,verified,evidence_summary)
      select id,'SafeNest hunter','https://babu88a.com','detector',true,'model 0.995; page shows casino and deposit wording' from gambling_domains;`);
    await db.exec(`reset role;set role anon`);
    await assert.rejects(db.query('select * from detection_reports'));
    await assert.rejects(db.query(`select public.record_detection_reports('[{"kind":"web","value":"x.com"}]'::jsonb)`));
    await db.exec(`reset role;set role authenticated;select set_config('request.jwt.claims','{}',false)`);
    assert.equal((await db.query('select * from detection_reports')).rows.length, 0);
    await assert.rejects(db.query(`select public.record_detection_reports('[{"kind":"web","value":"x.com"}]'::jsonb)`));
  } finally { await db.close(); }
});
