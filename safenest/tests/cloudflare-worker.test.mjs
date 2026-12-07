import test from 'node:test';
import assert from 'node:assert/strict';
import { securityHeaders } from '../scripts/security-headers.mjs';
import { workerSource, parseHeaders } from '../scripts/cloudflare-worker.mjs';

async function load() {
  const source = workerSource(securityHeaders('https://example.supabase.co'));
  return (await import('data:text/javascript;base64,' + Buffer.from(source).toString('base64'))).default;
}
async function run(worker, path) {
  globalThis.fetch = async () => new Response('<html></html>', { status: 200, headers: { 'cache-control': 'public, max-age=0', 'content-type': 'text/html' } });
  return worker.fetch(new Request('https://mysafenestbd.com' + path));
}

test('every page gets HSTS, nosniff, frame protection and an enforced CSP', async () => {
  const worker = await load();
  for (const path of ['/', '/pricing.html', '/account']) {
    const r = await run(worker, path);
    assert.equal(r.status, 200);
    assert.match(r.headers.get('strict-transport-security'), /max-age=31536000/);
    assert.equal(r.headers.get('x-content-type-options'), 'nosniff');
    assert.match(r.headers.get('content-security-policy'), /frame-ancestors 'none'/);
    assert.match(r.headers.get('content-security-policy'), /object-src 'none'/);
    assert.equal(r.headers.get('content-type'), 'text/html');
  }
});

test('account and deletion pages are never cached and send no referrer', async () => {
  const worker = await load();
  for (const path of ['/account', '/account/', '/account.html', '/delete-account', '/delete-account.html']) {
    const r = await run(worker, path);
    assert.equal(r.headers.get('cache-control'), 'no-store', path);
    assert.equal(r.headers.get('referrer-policy'), 'no-referrer', path);
  }
  const home = await run(worker, '/');
  assert.equal(home.headers.get('cache-control'), 'public, max-age=0');
  assert.equal(home.headers.get('referrer-policy'), 'strict-origin-when-cross-origin');
});

test('body and status pass through and malformed policy is rejected', async () => {
  const worker = await load();
  assert.equal(await (await run(worker, '/')).text(), '<html></html>');
  assert.throws(() => parseHeaders('  Orphan: header'));
});

test('the DNS Worker blocks unlisted high scores and forwards ordinary names without caching', async t => {
  const {default: worker} = await import('../cloudflare/dns/worker.mjs');
  const upstream = t.mock.method(globalThis, 'fetch', async (_url, init) => {
    const reply = new Uint8Array(init.body);
    reply[2] |= 0x80;
    return new Response(reply, {headers: {'content-type': 'application/dns-message'}});
  });
  async function resolve(name) {
    const labels = name.split('.').flatMap(label => [label.length, ...Buffer.from(label)]);
    const wire = Buffer.from([0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, ...labels, 0, 0, 65, 0, 1]);
    const response = await worker.fetch(new Request('https://dns.example/dns-query?dns=' + wire.toString('base64url')));
    assert.equal(response.status, 200);
    assert.equal(response.headers.get('cache-control'), 'no-store');
    return new DataView(await response.arrayBuffer());
  }
  const blocked = await resolve('m.casino-slot-bonus777.com.bd');
  assert.equal(blocked.getUint16(2) & 15, 3);
  assert.equal(blocked.getUint16(6), 0);
  assert.equal(upstream.mock.callCount(), 0);
  assert.equal((await resolve('wikipedia.org')).getUint16(2) & 15, 0);
  assert.equal(upstream.mock.callCount(), 1);
});
