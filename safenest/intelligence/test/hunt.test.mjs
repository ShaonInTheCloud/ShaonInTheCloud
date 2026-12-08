import {test} from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {unwrapLink, candidateDomain, certificateDomains, adDomains, pageLinks, decide, runHunt, modelScore} from '../src/hunt.mjs';
import {decodeModel} from '../../tools/detector/features.mjs';
import {eligible} from '../src/core.mjs';

const model = decodeModel(readFileSync(new URL('../../android/app/src/main/assets/detector/web_model.bin', import.meta.url)));

test('platform redirect links unwrap to the advertised site', () => {
  assert.equal(unwrapLink('https://l.facebook.com/l.php?u=https%3A%2F%2Fjeetbuzz-bd.live%2Fpromo&h=AT0'), 'https://jeetbuzz-bd.live/promo');
  assert.equal(unwrapLink('https://www.youtube.com/redirect?q=https://baji.live/&v=1'), 'https://baji.live/');
  assert.equal(unwrapLink('https://www.google.com/url?q=https://krikya77.com'), 'https://krikya77.com/');
  assert.equal(unwrapLink('javascript:alert(1)'), null);
  assert.equal(unwrapLink('https://u:p@x.com/'), null);
});

test('social platforms and junk never become candidates', () => {
  for (const host of ['facebook.com', 'm.facebook.com', 't.me', 'youtube.com', 'fbcdn.net', '1.2.3.4', 'localhost']) assert.equal(candidateDomain(host), null, host);
  assert.equal(candidateDomain('*.mbaji999.com.bd'), 'mbaji999.com.bd');
});

test('certificate, ad and channel sources extract only fresh, relevant domains', () => {
  const now = Date.parse('2026-12-07T00:00:00Z');
  const rows = [{name_value: 'jeetbuzz-bd7.live\n*.jeetbuzz-bd7.live', entry_timestamp: '2026-12-06T10:00:00'},
    {name_value: 'old.jeetbuzz99.com', entry_timestamp: '2026-01-01T00:00:00'}, {name_value: 'unrelated.org', entry_timestamp: '2026-12-06T10:00:00'}];
  assert.deepEqual(certificateDomains(rows, ['jeetbuzz'], now - 3 * 86400000), ['jeetbuzz-bd7.live']);
  assert.deepEqual(adDomains([{ad_creative_link_captions: ['JEETBUZZ-BD.LIVE'], ad_creative_link_titles: ['Bonus at baji.live/vip']}]).sort(), ['baji.live', 'jeetbuzz-bd.live']);
  const html = '<a href="https://bit.ly/3xyz">x</a><a href="https://t.me/other">y</a><a href="https://l.facebook.com/l.php?u=https%3A%2F%2Fmcw-bd.com%2F&amp;h=1">z</a>';
  assert.deepEqual(pageLinks(html).sort(), ['https://bit.ly/3xyz', 'https://mcw-bd.com/']);
});

test('nothing is promoted without gambling wording on the page, except a redirect into a confirmed site', () => {
  const m = {block: model.block, review: model.review};
  assert.equal(decide({modelScore: 0.999, model: m, classification: {signal_groups: []}}), 'review');
  assert.equal(decide({modelScore: 0.999, model: m, classification: {signal_groups: [3]}}), 'promote');
  assert.equal(decide({modelScore: 0.1, model: m, classification: {signal_groups: [0, 3]}, mirror: true}), 'promote');
  assert.equal(decide({modelScore: 0.1, model: m, classification: {signal_groups: [0, 3]}}), 'review');
  assert.equal(decide({modelScore: 0.1, model: m, classification: {signal_groups: [], redirect_to_known: true}}), 'promote');
  assert.equal(decide({modelScore: 0.1, model: m, classification: {signal_groups: []}}), 'reject');
  assert.equal(decide({modelScore: 0.1, model: m, reachable: false}), 'review');
});

test('a hunt promotes clear cases, respects human decisions and closes reports', async () => {
  const writes = [], reports = {};
  const decided = {'oldfalse.com': 'FALSE_POSITIVE'};
  const store = {
    existing: async d => decided[d] ? {id: d, confidence: decided[d]} : null,
    candidate: async d => { writes.push(['candidate', d]); return d; },
    promote: async (id, d, mirror) => writes.push(['promote', d, mirror]),
    markReport: async (id, status, result) => { reports[id] = {status, ...result}; },
  };
  const pages = {'jeetbuzz-bd7.live': [0, 3, 4], 'cricketnews-daily.com': [], 'oldfalse.com': [2, 3]};
  const summary = await runHunt({
    model, brands: ['jeetbuzz'], known: new Set(['baji.live']), store,
    candidates: [
      {domain: 'jeetbuzz-bd7.live', source: 'crt', source_type: 'certificate', source_url: 'https://crt.sh/'},
      {domain: 'cricketnews-daily.com', source: 'phone', source_type: 'detector', source_url: 'https://cricketnews-daily.com', report_id: 1},
      {domain: 'oldfalse.com', source: 'phone', source_type: 'detector', source_url: 'https://oldfalse.com', report_id: 2},
      {link: 'https://bit.ly/abc', source: 'shared', source_type: 'community', source_url: 'https://bit.ly/abc', report_id: 3},
      {link: 'https://l.facebook.com/l.php?u=https%3A%2F%2Fbaji.live', source: 'shared', source_type: 'community', source_url: 'https://x', report_id: 4},
    ],
    resolveLink: async () => 'jeetbuzz-bd7.live',
    probe: async d => ({dns_status: 'resolved', classification: {signal_groups: pages[d] || []}}),
  });
  assert.deepEqual(summary.promoted, ['jeetbuzz-bd7.live']);
  assert.deepEqual(summary.rejected, ['cricketnews-daily.com']);
  assert.ok(!writes.some(w => w[1] === 'oldfalse.com'), 'a FALSE_POSITIVE decision is never overruled');
  assert.equal(reports[1].status, 'rejected'); assert.equal(reports[2].status, 'rejected');
  assert.equal(reports[3].status, 'probed'); assert.equal(reports[3].duplicate, true);
  assert.equal(reports[4].already_listed, true);
  assert.ok(modelScore('jeetbuzz-bd7.live', model) > modelScore('cricketnews-daily.com', model));
});

test('hunter-promoted domains with detector evidence reach the signed catalog', () => {
  const now = new Date('2026-12-07T09:00:00Z');
  const row = (confidence, source_type) => ({domain: 'jeetbuzz-bd7.live', active: true, confidence, last_verified: now.toISOString(),
    sources: [{verified: true, source_type, source_url: 'https://jeetbuzz-bd7.live', evidence_summary: 'Detector score 0.995; page shows casino and deposit wording'}]});
  assert.equal(eligible([row('HIGH', 'detector')], now).length, 1);
  assert.equal(eligible([row('SUSPECTED', 'detector')], now).length, 0);
  assert.equal(eligible([{...row('HIGH', 'detector'), sources: [{...row('HIGH', 'detector').sources[0], verified: false}]}], now).length, 0);
});

test('local text model only settles borderline pages and never sees its excerpt stored', async () => {
  const {localJudge, runHunt: run} = await import('../src/hunt.mjs');
  const replies = {a: 'Yes', b: '<think>hmm</think> no.', c: 'maybe'};
  const fakeFetch = async (url, init) => {
    const body = JSON.parse(init.body);
    assert.equal(url, 'http://localhost:1234/v1/chat/completions');
    assert.equal(body.temperature, 0);
    const key = body.messages[1].content.match(/Domain: (\w)/)[1];
    return {ok: true, json: async () => ({choices: [{message: {content: replies[key]}}]})};
  };
  const judge = localJudge({url: 'http://localhost:1234/v1/', fetchFn: fakeFetch});
  assert.equal(await judge({domain: 'a.com', excerpt: 'x'}), 'yes');
  assert.equal(await judge({domain: 'b.com', excerpt: 'x'}), 'no');
  assert.equal(await judge({domain: 'c.com', excerpt: 'x'}), null);
  assert.equal(await localJudge({url: 'http://x/v1', fetchFn: async () => { throw Error('down'); }})({domain: 'a', excerpt: ''}), null);

  const stored = [], promoted = [];
  const store = {existing: async () => null, candidate: async (d, c, t, obs) => { stored.push(obs); return d; },
    promote: async (id, d) => promoted.push(d), markReport: async () => {}};
  const m = {block: 0.99, review: 0.5};
  const pages = {'one-signal-yes.xyz': [3], 'no-signal-yes.xyz': [], 'no-signal-no.xyz': []};
  const opinions = {'one-signal-yes.xyz': 'yes', 'no-signal-yes.xyz': 'yes', 'no-signal-no.xyz': 'no'};
  const summary = await run({model: {...model, ...m}, brands: [], known: new Set(), store,
    candidates: Object.keys(pages).map(domain => ({domain, source: 's', source_type: 'certificate', source_url: 'https://crt.sh/'})),
    probe: async d => ({dns_status: 'resolved', classification: {signal_groups: pages[d]}, page_excerpt: 'Bet now ' + d}),
    judge: async ({domain}) => opinions[domain], resolveLink: async () => null});
  const verdicts = Object.fromEntries([...summary.promoted.map(d => [d, 'promote']), ...summary.review.map(d => [d, 'review']), ...summary.rejected.map(d => [d, 'reject'])]);
  assert.equal(verdicts['one-signal-yes.xyz'], 'promote', 'borderline page with gambling wording plus a yes is promoted');
  assert.equal(verdicts['no-signal-no.xyz'], 'reject');
  assert.notEqual(verdicts['no-signal-yes.xyz'], 'promote', 'a "yes" with no gambling wording never blocks');
  assert.ok(stored.every(o => !('page_excerpt' in o)), 'excerpt is never stored');
});
