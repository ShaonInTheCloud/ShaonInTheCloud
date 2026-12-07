// SafeNest live detector — feature extraction shared by training (Node) and the phone (Java).
// DetectorFeatures.java must produce exactly the same feature strings and hashes; the golden
// vectors in android/app/src/test/resources/detector_golden.tsv check that on every core test run.
//
// Only names are used: a website's registrable domain, an app's package ID and launcher name.
// Page content, screen text and browsing history are never read (see README "Privacy").

/** Second-level public suffixes; same set as MirrorRules.TWO_PART_SUFFIXES plus a few common ones. */
export const TWO_PART_SUFFIXES = new Set([
  'com.bd', 'net.bd', 'org.bd', 'edu.bd', 'gov.bd', 'ac.bd', 'co.uk', 'org.uk', 'ac.uk', 'gov.uk', 'co.in', 'net.in',
  'org.in', 'gov.in', 'com.au', 'net.au', 'org.au', 'co.nz', 'com.sg', 'com.my', 'com.ph', 'co.za', 'com.br', 'com.tr',
  'com.pk', 'com.np', 'co.ke', 'com.ng', 'com.bn', 'co.jp', 'ne.jp', 'or.jp', 'com.cn', 'com.hk', 'com.tw', 'co.kr',
  'com.mx', 'com.ar', 'co.id', 'com.vn', 'co.th', 'com.ua', 'com.eg', 'com.sa']);

/** "m.jeetbuzz-bd.live" -> {label: "jeetbuzz-bd", suffix: "live"}; null for IPs and bare words. */
export function registrable(hostname) {
  if (typeof hostname !== 'string') return null;
  let host = hostname.trim().toLowerCase();
  while (host.endsWith('.')) host = host.slice(0, -1);
  if (!/^[a-z0-9.-]+$/.test(host) || host.length > 253) return null;
  const parts = host.split('.');
  if (parts.length < 2 || parts.some(p => p.length === 0)) return null;
  if (parts.every(p => /^[0-9]+$/.test(p))) return null;
  let suffixParts = 1;
  if (parts.length >= 3 && TWO_PART_SUFFIXES.has(parts.at(-2) + '.' + parts.at(-1))) suffixParts = 2;
  if (parts.length <= suffixParts) return null;
  const label = parts[parts.length - 1 - suffixParts];
  const suffix = parts.slice(parts.length - suffixParts).join('.');
  if (!label || /^[0-9]+$/.test(suffix.split('.').at(-1))) return null;
  return {label, suffix};
}

function grams(prefix, text, out) {
  const s = '^' + text + '$';
  for (let n = 3; n <= 5; n++) for (let i = 0; i + n <= s.length; i++) out.push(prefix + s.slice(i, i + n));
}

function words(text) { return text.toLowerCase().split(/[^\p{L}\p{N}]+/u).filter(w => w.length > 0); }

function count(text, re) { return (text.match(re) || []).length; }

/** Feature strings for a website, from its registrable domain only. */
export function domainFeatures(hostname) {
  const r = registrable(hostname);
  if (!r) return null;
  const {label, suffix} = r;
  const out = ['bias', 't:' + suffix];
  grams('g:', label, out);
  for (const w of label.split(/[^a-z0-9]+/)) if (w.length >= 2) out.push('w:' + w);
  out.push('len:' + Math.min(Math.floor(label.length / 4), 6));
  out.push('dig:' + Math.min(count(label, /[0-9]/g), 4));
  out.push('hy:' + Math.min(count(label, /-/g), 2));
  out.push('xn:' + (label.startsWith('xn--') ? 1 : 0));
  return out;
}

/** Package-ID parts too generic to say anything about an app. */
export const GENERIC_PACKAGE_PARTS = new Set([
  'com', 'org', 'net', 'io', 'app', 'apps', 'android', 'mobile', 'client', 'free', 'pro', 'official', 'main', 'release']);

/**
 * Feature strings for an installed app: package ID and launcher name. Install source and permissions
 * are not model features; LiveDetector uses them to lower the bar for sideloaded apps.
 */
export function appFeatures(packageName, appLabel) {
  if (typeof packageName !== 'string' || !/^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)+$/.test(packageName)) return null;
  const out = ['bias'];
  const parts = packageName.toLowerCase().split(/[._]+/).filter(p => p.length > 0);
  for (const p of parts) {
    if (GENERIC_PACKAGE_PARTS.has(p)) continue;
    out.push('pw:' + p);
    grams('pg:', p, out);
  }
  const label = typeof appLabel === 'string' ? appLabel.slice(0, 80) : '';
  for (const w of words(label)) {
    out.push('lw:' + w);
    if (w.length >= 3) grams('lg:', w, out);
  }
  return out;
}

/** FNV-1a 32 over UTF-8, folded, into a power-of-two table. */
export function bucket(feature, bits) {
  let h = 0x811c9dc5;
  for (const b of new TextEncoder().encode(feature)) { h ^= b; h = Math.imul(h, 0x01000193); }
  h >>>= 0;
  return ((h ^ (h >>> 16)) >>> 0) & ((1 << bits) - 1);
}

/** Logistic score in [0,1]. weights: Int8Array; bias and scale are float32 values; maths in double like Java. */
export function score(features, model) {
  let sum = 0;
  for (const f of features) sum += model.weights[bucket(f, model.bits)];
  const z = model.bias + model.scale * sum / Math.sqrt(features.length);
  return 1 / (1 + Math.exp(-z));
}

/** Binary model file, big-endian: "SNDM", u16 version=1, u8 kind (1 web, 2 app), u8 bits,
 * f32 scale, f32 bias, f32 block threshold, f32 review threshold, u32 revision, 2^bits int8 weights. */
export function encodeModel(m) {
  const size = 1 << m.bits, buf = Buffer.alloc(28 + size);
  buf.write('SNDM', 0, 'ascii'); buf.writeUInt16BE(1, 4); buf.writeUInt8(m.kind, 6); buf.writeUInt8(m.bits, 7);
  buf.writeFloatBE(m.scale, 8); buf.writeFloatBE(m.bias, 12); buf.writeFloatBE(m.block, 16); buf.writeFloatBE(m.review, 20);
  buf.writeUInt32BE(m.revision, 24);
  Buffer.from(m.weights.buffer, m.weights.byteOffset, size).copy(buf, 28);
  return buf;
}

export function decodeModel(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  if (view.byteLength < 28 || view.getUint32(0) !== 0x534e444d || view.getUint16(4) !== 1) {
    throw new Error('not a SafeNest detector model');
  }
  const kind = view.getUint8(6), bits = view.getUint8(7);
  const scale = view.getFloat32(8), bias = view.getFloat32(12);
  const block = view.getFloat32(16), review = view.getFloat32(20);
  if ((kind !== 1 && kind !== 2) || bits < 10 || bits > 22 || bytes.length !== 28 + (1 << bits)
      || !(scale > 0) || !(block > 0 && block < 1) || !(review > 0 && review <= block)) {
    throw new Error('corrupt detector model');
  }
  return {kind, bits, scale, bias, block, review, revision: view.getUint32(24),
    weights: new Int8Array(bytes.buffer.slice(bytes.byteOffset + 28, bytes.byteOffset + bytes.byteLength))};
}
