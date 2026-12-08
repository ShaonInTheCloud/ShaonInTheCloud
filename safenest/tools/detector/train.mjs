#!/usr/bin/env node
// Trains SafeNest's two on-device detector models and writes them to the Android assets.
//
//   node tools/detector/train.mjs --popular path/to/crux-current.csv.gz [--out android/app/src/main/assets/detector]
//
// Positives: every gambling domain SafeNest already ships or collects (data/ and data/blocklists/).
// Negatives: the Chrome UX Report top-million websites (https://github.com/zakird/crux-top-lists),
// minus anything on the gambling lists or carrying a gambling brand or word.
// The app model is trained on package IDs and app names built from the same domains, plus the
// real gambling package IDs in assets/blocked_apps/gambling_packages.txt.
//
// The output is deterministic for the same inputs (seeded shuffling).
import {readFileSync, writeFileSync, mkdirSync, readdirSync} from 'node:fs';
import {gunzipSync} from 'node:zlib';
import {dirname, join, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {registrable, domainFeatures, appFeatures, bucket, score, encodeModel} from './features.mjs';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../..');
const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => a.startsWith('--') ? [...acc, [a.slice(2), all[i + 1]]] : acc, []));
if (!args.popular) { console.error('usage: train.mjs --popular crux-current.csv.gz [--out dir] [--revision N]'); process.exit(2); }
const outDir = resolve(args.out || join(root, 'android/app/src/main/assets/detector'));
const revision = Number(args.revision || Math.floor(Date.now() / 86400000));

// ---------- deterministic randomness ----------
let seed = 0x5afe5eed;
const rand = () => { seed = (Math.imul(seed ^ (seed >>> 15), 0x2c1b3c6d) + 0x6d2b79f5) >>> 0; seed ^= seed >>> 13; return (seed >>> 0) / 4294967296; };
const pick = list => list[Math.floor(rand() * list.length)];
function shuffle(a) { for (let i = a.length - 1; i > 0; i--) { const j = Math.floor(rand() * (i + 1)); [a[i], a[j]] = [a[j], a[i]]; } return a; }

// ---------- data ----------
const listLines = file => readFileSync(file, 'utf8').split('\n').map(l => l.replace(/#.*/, '').trim()).filter(Boolean);
const hostOf = line => line.split(/\s+/).at(-1).toLowerCase();
const keyOf = host => { const r = registrable(host); return r ? r.label + '.' + r.suffix : null; };

const exclusions = new Set(listLines(join(root, 'data/blocklists/exclusions.txt')).map(hostOf).map(keyOf).filter(Boolean));
const domainFiles = [join(root, 'data/safenest-gambling-domains.txt'), join(root, 'data/blocklists/gpl3/gambling_hagezi_medium.txt'),
  ...readdirSync(join(root, 'data/blocklists/sources')).filter(f => f.endsWith('.txt')).map(f => join(root, 'data/blocklists/sources', f))];
const gambling = new Set();
for (const file of domainFiles) for (const line of listLines(file)) { const k = keyOf(hostOf(line)); if (k && !exclusions.has(k)) gambling.add(k); }

const brands = listLines(join(root, 'android/app/src/main/assets/blocked_apps/gambling_app_brands.txt'))
  .map(b => b.toLowerCase().replace(/[^a-z0-9]/g, '')).filter(b => b.length >= 5);
const STRONG = /casino|poker|slots?\d|jackpot|sportsbook|baccarat|roulette|lotto|lottery|betting|gambl|bookmaker|satta|matka|teenpatti|rummy|1xbet|22bet|melbet|mostbet|jeetbuzz|krikya|baji\d/;

const popularRank = new Map();
const csv = gunzipSync(readFileSync(resolve(args.popular))).toString('utf8').split('\n');
for (const row of csv.slice(1)) {
  const [origin, rank] = row.split(',');
  if (!origin) continue;
  let host; try { host = new URL(origin).hostname; } catch { continue; }
  const k = keyOf(host);
  if (!k || gambling.has(k)) continue;
  const label = k.slice(0, k.indexOf('.'));
  if (STRONG.test(label) || brands.some(b => label.includes(b))) continue;
  if (!popularRank.has(k) || Number(rank) < popularRank.get(k)) popularRank.set(k, Number(rank));
}
const benign = [...popularRank.keys()];
console.log(`gambling domains ${gambling.size}, popular non-gambling domains ${benign.length}`);

const isTest = k => bucket('split:' + k, 16) % 10 === 0;

// ---------- app examples built from domains ----------
const APP_TAILS = ['app', 'android', 'client', 'mobile', 'live', 'official', 'apk', 'game', 'main', 'bd', 'online', 'play', 'new'];
function appExample(key) {
  const [label, ...rest] = key.split('.');
  const tld = rest.at(-1);
  const clean = label.replace(/[^a-z0-9]/g, '');
  if (!/^[a-z]/.test(clean)) return null;
  const pkg = rand() < 0.75 ? `com.${clean}.${pick(APP_TAILS)}` : `${/^[a-z]{2,6}$/.test(tld) ? tld : 'org'}.${clean}.${pick(APP_TAILS)}`;
  const words = label.split(/[-0-9]+/).filter(Boolean).map(w => w[0].toUpperCase() + w.slice(1));
  const name = words.join(' ') + (rand() < 0.3 ? ' ' + pick(['Live', 'BD', 'App', 'Official', 'Pro', 'Lite']) : '');
  return [pkg, name || clean];
}

// ---------- training ----------
function featurize(list, fn, y) {
  const out = [];
  for (const item of list) {
    const f = fn(item);
    if (!f) continue;
    out.push({f, idx: null, y, key: item});
  }
  return out;
}

function train(examples, bits, epochs) {
  const size = 1 << bits, w = new Float64Array(size), g2 = new Float64Array(size).fill(1e-6);
  let b = 0, gb = 1e-6;
  for (const e of examples) { e.idx = Int32Array.from(e.f, f => bucket(f, bits)); e.norm = 1 / Math.sqrt(e.f.length); }
  const pos = examples.filter(e => e.y === 1).length, neg = examples.length - pos;
  const wPos = neg / pos, lr = 0.2, l2 = 1e-6;
  for (let epoch = 0; epoch < epochs; epoch++) {
    shuffle(examples);
    let loss = 0;
    for (const e of examples) {
      let z = b; for (const i of e.idx) z += w[i] * e.norm;
      const p = 1 / (1 + Math.exp(-z)), weight = e.y ? wPos : 1;
      loss += -weight * (e.y ? Math.log(p + 1e-12) : Math.log(1 - p + 1e-12));
      const grad = (p - e.y) * weight;
      for (const i of e.idx) { const gi = grad * e.norm + l2 * w[i]; g2[i] += gi * gi; w[i] -= lr * gi / Math.sqrt(g2[i]); }
      gb += grad * grad; b -= lr * grad / Math.sqrt(gb);
    }
    console.log(`  epoch ${epoch + 1}: loss ${(loss / examples.length).toFixed(4)}`);
  }
  // int8 quantization; clip the extreme 0.01% so the rest keeps resolution.
  const mags = Array.from(w, Math.abs).filter(x => x > 0).sort((x, y) => x - y);
  const clip = mags[Math.floor(mags.length * 0.9999)] || 1;
  const scale = Math.fround(clip / 127);
  const q = new Int8Array(size);
  for (let i = 0; i < size; i++) q[i] = Math.max(-127, Math.min(127, Math.round(w[i] / scale)));
  return {bits, scale, bias: Math.fround(b), weights: q};
}

/** Lowest threshold whose false-positive rate on the held-out negatives is at most `fpr`. */
function thresholdFor(negScores, fpr) {
  const sorted = [...negScores].sort((a, b) => b - a);
  const allowed = Math.floor(sorted.length * fpr);
  return Math.min(0.999, Math.max(0.5, (sorted[allowed] ?? 0.5) + 1e-6));
}

function evaluate(name, model, test, fn) {
  const pos = [], neg = [];
  for (const e of test) (e.y ? pos : neg).push(score(fn(e.key), model));
  const rate = (arr, t) => arr.filter(s => s >= t).length / arr.length;
  const block = thresholdFor(neg, Number(args.blockFpr || 0.0005)), review = thresholdFor(neg, Number(args.reviewFpr || 0.01));
  const report = {model: name, test_positives: pos.length, test_negatives: neg.length,
    block_threshold: +block.toFixed(4), block_recall: +rate(pos, block).toFixed(4), block_false_positive_rate: +rate(neg, block).toFixed(5),
    review_threshold: +review.toFixed(4), review_recall: +rate(pos, review).toFixed(4), review_false_positive_rate: +rate(neg, review).toFixed(5)};
  console.log(report);
  return {block: Math.fround(block), review: Math.fround(review), report};
}

mkdirSync(outDir, {recursive: true});
const reports = [];

// Website model
{
  const benignSample = shuffle([...benign]).slice(0, Math.min(benign.length, gambling.size * 3));
  const all = [...featurize([...gambling], domainFeatures, 1), ...featurize(benignSample, domainFeatures, 0)];
  const trainSet = all.filter(e => !isTest(e.key)), testSet = all.filter(e => isTest(e.key));
  console.log(`web model: ${trainSet.length} train, ${testSet.length} test`);
  const m = {kind: 1, revision, ...train(trainSet, 18, 4)};
  Object.assign(m, evaluate('web', m, testSet, k => domainFeatures(k)));
  writeFileSync(join(outDir, 'web_model.bin'), encodeModel(m));
  reports.push(m.report);
}

// App model
{
  const realPackages = listLines(join(root, 'android/app/src/main/assets/blocked_apps/gambling_packages.txt'));
  const mk = (keys, y) => keys.map(appExample).filter(Boolean).map(([pkg, name]) => ({f: appFeatures(pkg, name), y, key: pkg + '|' + name}));
  const benignSample = shuffle([...benign]).slice(0, Math.min(benign.length, gambling.size * 3));
  const all = [...mk([...gambling], 1), ...mk(benignSample, 0),
    ...realPackages.flatMap(p => Array.from({length: 20}, () => ({f: appFeatures(p, ''), y: 1, key: p + '|'})))].filter(e => e.f);
  const trainSet = all.filter(e => !isTest(e.key)), testSet = all.filter(e => isTest(e.key) && !e.key.endsWith('|'));
  console.log(`app model: ${trainSet.length} train, ${testSet.length} test`);
  const m = {kind: 2, revision, ...train(trainSet, 17, 4)};
  Object.assign(m, evaluate('app', m, testSet, k => { const [p, n] = k.split('|'); return appFeatures(p, n); }));
  writeFileSync(join(outDir, 'app_model.bin'), encodeModel(m));
  reports.push(m.report);
}

// Popular sites the detector must never block on its own (top 10k origins, gambling removed).
const neverBlock = [...popularRank].filter(([, r]) => r <= 10000).map(([k]) => k).sort();
writeFileSync(join(outDir, 'never_block.txt'), '# Popular sites (Chrome UX Report top 10k, gambling removed). The live detector never blocks these.\n' + neverBlock.join('\n') + '\n');
writeFileSync(join(outDir, 'model_card.json'), JSON.stringify({revision, trained_at: new Date().toISOString().slice(0, 10),
  positives: {gambling_domains: gambling.size, sources: domainFiles.map(f => f.slice(root.length + 1))},
  negatives: {source: 'Chrome UX Report top 1M origins via github.com/zakird/crux-top-lists', domains: benign.length},
  never_block_count: neverBlock.length, evaluation: reports}, null, 2) + '\n');
console.log(`wrote ${outDir}`);
