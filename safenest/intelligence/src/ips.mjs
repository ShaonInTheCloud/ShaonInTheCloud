// Signed IP list: server addresses that host several confirmed gambling sites. New mirror domains are often
// parked on the same servers, so phones that drop traffic to these addresses also stop mirrors no list has yet.
//
// Blocking an address blocks every site on it, so the rules are strict:
//   - only single public addresses, never ranges;
//   - only addresses seen for at least MIN_DOMAINS different active gambling domains (recent probes);
//   - never shared CDN or proxy networks (Cloudflare, Fastly, Akamai...), where one address serves thousands of
//     ordinary sites; listed below and in data/blocklists/ip-exclusions.txt.
import ipaddr from 'ipaddr.js';
import {createHash} from 'node:crypto';

export const MIN_DOMAINS = 3;
export const MAX_IPS = 3000;

/** Published ranges of shared CDNs and reverse proxies. Addresses inside are never blocked. */
export const SHARED_NETWORKS = [
  // Cloudflare (https://www.cloudflare.com/ips/)
  '173.245.48.0/20', '103.21.244.0/22', '103.22.200.0/22', '103.31.4.0/22', '141.101.64.0/18', '108.162.192.0/18',
  '190.93.240.0/20', '188.114.96.0/20', '197.234.240.0/22', '198.41.128.0/17', '162.158.0.0/15', '104.16.0.0/13',
  '104.24.0.0/14', '172.64.0.0/13', '131.0.72.0/22', '2400:cb00::/32', '2606:4700::/32', '2803:f800::/32',
  '2405:b500::/32', '2405:8100::/32', '2a06:98c0::/29', '2c0f:f248::/32',
  // Fastly
  '151.101.0.0/16', '199.232.0.0/16', '2a04:4e40::/32',
  // Akamai (main announced blocks)
  '23.32.0.0/11', '23.192.0.0/11', '2.16.0.0/13', '104.64.0.0/10', '184.24.0.0/13', '2600:1400::/24',
  // Google front ends, Amazon CloudFront, Azure Front Door, DDoS-Guard, Sucuri
  '142.250.0.0/15', '172.217.0.0/16', '216.58.192.0/19', '13.32.0.0/15', '13.224.0.0/14', '18.64.0.0/14',
  '52.84.0.0/15', '54.230.0.0/16', '54.239.128.0/18', '99.84.0.0/16', '13.107.246.0/24', '186.2.160.0/20',
  '190.115.16.0/20', '192.88.134.0/23', '185.93.228.0/22',
].map(c => ipaddr.parseCIDR(c));

export function canonicalIp(raw) {
  try {
    const parsed = ipaddr.parse(String(raw).trim());
    const ip = parsed.kind() === 'ipv6' && parsed.isIPv4MappedAddress() ? parsed.toIPv4Address() : parsed;
    if (ip.range() !== 'unicast') return null;
    return ip.toString();
  } catch { return null; }
}

export function isShared(ip, extra = []) {
  const parsed = ipaddr.parse(ip);
  return [...SHARED_NETWORKS, ...extra].some(([net, bits]) => net.kind() === parsed.kind() && parsed.match(net, bits));
}

/**
 * observations: [{domain, resolved_ips: [...]}] from recent probes of active gambling domains.
 * Returns addresses with at least MIN_DOMAINS distinct gambling domains, most-shared first, capped at MAX_IPS.
 */
export function selectBlockIps(observations, {exclusions = [], minDomains = MIN_DOMAINS} = {}) {
  const extra = exclusions.map(line => line.replace(/#.*/, '').trim()).filter(Boolean).flatMap(c => {
    try { return [c.includes('/') ? ipaddr.parseCIDR(c) : [ipaddr.parse(c), ipaddr.parse(c).kind() === 'ipv4' ? 32 : 128]]; } catch { return []; }
  });
  const byIp = new Map();
  for (const o of observations) {
    for (const raw of o.resolved_ips || []) {
      const ip = canonicalIp(raw);
      if (!ip || isShared(ip, extra)) continue;
      if (!byIp.has(ip)) byIp.set(ip, new Set());
      byIp.get(ip).add(o.domain);
    }
  }
  return [...byIp].filter(([, d]) => d.size >= minDomains).sort((a, b) => b[1].size - a[1].size || (a[0] < b[0] ? -1 : 1))
    .slice(0, MAX_IPS).map(([ip, d]) => ({ip, domains: [...d].sort()}));
}

/** Canonical payload checked by CatalogVerifier.verifyIpList on the phone. */
export function makeIpSnapshot(ips, revision, now = new Date()) {
  if (!Number.isSafeInteger(revision) || revision <= 0) throw Error('Invalid revision');
  const rows = [...new Set(ips.map(i => canonicalIp(i.ip ?? i)).filter(Boolean))].map(ip => 'ip:' + ip).sort();
  if (rows.length > MAX_IPS) throw Error('IP list too large');
  const issued = now.toISOString().replace(/\.\d{3}Z$/, 'Z'), expires = new Date(+now + 30 * 86400000).toISOString().replace(/\.\d{3}Z$/, 'Z');
  const payload = `SAFENEST-IPS/1\nrevision:${revision}\nissued-at:${issued}\nexpires-at:${expires}\n` + rows.map(r => r + '\n').join('');
  return {version: revision, generated_at: issued, expires_at: expires, ips: rows.map(r => r.slice(3)), payload,
    checksum: createHash('sha256').update(payload).digest('hex')};
}
