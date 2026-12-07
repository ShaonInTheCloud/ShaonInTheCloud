import {decodeModel, domainFeatures, registrable, score} from '../../../tools/detector/features.mjs';
import {NEVER_BLOCK, WEB_MODEL_BASE64} from './dns-detector.generated.mjs';

const MAX_NEW_BLOCKS_PER_DAY = 40;
const DAY_MS = 86_400_000;

// Keep in sync with LiveDetector.kt.
const infrastructure = new Set([
  'akamaiedge.net', 'akamai.net', 'akamaihd.net', 'akadns.net', 'edgekey.net', 'edgesuite.net', 'cloudfront.net',
  'amazonaws.com', 'fastly.net', 'fastlylb.net', 'cloudflare.net', 'cloudflare.com', 'azureedge.net', 'azurefd.net',
  'trafficmanager.net', 'windows.net', 'googlevideo.com', 'gvt1.com', 'gvt2.com', 'googleapis.com', 'gstatic.com',
  'googleusercontent.com', 'googlesyndication.com', 'doubleclick.net', 'app-measurement.com', 'fbcdn.net',
  'facebook.net', 'whatsapp.net', 'cdninstagram.com', 'tiktokcdn.com', 'ytimg.com', 'apple.com', 'icloud.com',
  'mzstatic.com', 'samsung.com', 'samsungcloud.com', 'xiaomi.com', 'miui.com', 'jsdelivr.net', 'unpkg.com', 'bkash.com',
]);

/** Every instance keeps only its UTC day and block count. No names, hashes, or decisions are retained. */
export function createDomainDetector({modelBase64 = WEB_MODEL_BASE64, neverBlockText = NEVER_BLOCK, now = Date.now} = {}) {
  let model;
  try {
    model = decodeModel(Uint8Array.from(atob(modelBase64), char => char.charCodeAt(0)));
  } catch {
    return () => false; // A malformed model must leave list filtering and forwarding available.
  }
  if (model.kind !== 1) return () => false;

  const neverBlock = new Set(neverBlockText.split(/\r?\n/).map(line => line.split('#')[0].trim()).filter(Boolean));
  let day = -1;
  let blocks = 0;
  return hostname => {
    const domain = registrable(hostname);
    if (!domain) return false;
    const site = `${domain.label}.${domain.suffix}`;
    if (neverBlock.has(site) || infrastructure.has(site) || site.endsWith('.local') || site.endsWith('.arpa')) return false;

    const today = Math.floor(now() / DAY_MS);
    if (today !== day) {
      day = today;
      blocks = 0;
    }
    if (blocks >= MAX_NEW_BLOCKS_PER_DAY) return false;
    const features = domainFeatures(site);
    if (!features || !(score(features, model) >= model.block)) return false;
    blocks++;
    return true;
  };
}

export const blocksDomain = createDomainDetector();
