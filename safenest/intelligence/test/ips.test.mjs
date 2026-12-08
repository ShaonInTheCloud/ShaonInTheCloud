import {test} from 'node:test';
import assert from 'node:assert/strict';
import {generateKeyPairSync, verify} from 'node:crypto';
import {selectBlockIps, makeIpSnapshot, canonicalIp, isShared} from '../src/ips.mjs';
import {signSnapshot} from '../src/core.mjs';

test('only dedicated public servers hosting several gambling domains are chosen', () => {
  const obs = [
    {domain: 'baji1.com', resolved_ips: ['45.76.10.20', '104.21.5.5']},
    {domain: 'baji2.com', resolved_ips: ['45.76.10.20', '104.21.5.5']},
    {domain: 'baji3.com', resolved_ips: ['45.76.10.20', '10.0.0.5']},
    {domain: 'baji3.com', resolved_ips: ['45.76.10.20']},
    {domain: 'jeet1.live', resolved_ips: ['5.9.100.1']},
    {domain: 'jeet2.live', resolved_ips: ['5.9.100.1']},
    {domain: 'x1.bet', resolved_ips: ['2a01:4f8:0:0:0:0:0:3', '151.101.1.1']},
    {domain: 'x2.bet', resolved_ips: ['2a01:4f8::3', '151.101.1.1']},
    {domain: 'x3.bet', resolved_ips: ['2a01:4f8::3', '151.101.1.1']},
  ];
  const chosen = selectBlockIps(obs);
  assert.deepEqual(chosen.map(c => c.ip).sort(), ['2a01:4f8::3', '45.76.10.20']);
  assert.deepEqual(chosen.find(c => c.ip === '45.76.10.20').domains, ['baji1.com', 'baji2.com', 'baji3.com']);
  assert.deepEqual(selectBlockIps(obs, {exclusions: ['45.76.10.0/24 # a shared host']}).map(c => c.ip), ['2a01:4f8::3']);
  assert.ok(isShared('104.21.5.5') && isShared('151.101.1.1') && isShared('2606:4700::1'));
  for (const bad of ['10.0.0.5', '127.0.0.1', '192.168.1.1', 'fe80::1', 'not an ip', '::ffff:10.0.0.1']) assert.equal(canonicalIp(bad), null, bad);
  assert.equal(canonicalIp('::ffff:45.76.10.20'), '45.76.10.20');
});

test('the signed IP list is canonical and verifies with the catalogue key', () => {
  const {privateKey} = generateKeyPairSync('ec', {namedCurve: 'prime256v1'});
  const pem = privateKey.export({type: 'pkcs8', format: 'pem'});
  const snap = makeIpSnapshot([{ip: '5.9.100.1'}, {ip: '45.76.10.20'}, {ip: '2a01:4f8::3'}, {ip: '45.76.10.20'}], 4, new Date('2026-12-07T00:00:00Z'));
  assert.equal(snap.payload, 'SAFENEST-IPS/1\nrevision:4\nissued-at:2026-12-07T00:00:00Z\nexpires-at:2027-01-06T00:00:00Z\nip:2a01:4f8::3\nip:45.76.10.20\nip:5.9.100.1\n');
  const signed = signSnapshot(snap, pem);
  const [, payloadRow, sigRow] = signed.envelope.trimEnd().split('\n');
  assert.ok(verify('sha256', Buffer.from(payloadRow.slice(8), 'base64'), signed.public_key, Buffer.from(sigRow.slice(10), 'base64')));
  assert.match(makeIpSnapshot([], 5).payload, /^SAFENEST-IPS\/1\nrevision:5\n.*\n.*\n$/);
  assert.throws(() => makeIpSnapshot([], 0));
});
