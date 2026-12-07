# Live detection

Gambling operators in Bangladesh open new mirror domains and APK builds every day, so no fixed list keeps up. SafeNest catches what the list doesn't know yet in three places.

| Where | What it does | When |
| --- | --- | --- |
| **On Android** (offline) | A small trained model scores every website and app that is **not** in the directory. Confident finds are blocked at once and saved to the phone's learned directory for good. | Live, on every DNS lookup and every app opened |
| **On iPhone** (DNS profile) | The DoH filter scores unlisted domains and blocks confident matches. | Live, on DNS lookups through the profile |
| **On the server** (daily) | The hunter collects new candidate sites, opens each one on the server, and promotes the clear cases into the signed catalogue. Every phone gets them on its next update. | Every day at 00:30 UTC |

```mermaid
flowchart LR
    A[Website or app] --> B{In the directory?<br/>bundled list, signed catalogue,<br/>mirror rules, learned finds}
    B -- yes --> X[Blocked / sent Home]
    B -- no --> C[On-device model]
    C -- score ≥ block --> L[Learned directory<br/>permanent] --> X
    C -- score ≥ review --> R[Report queue]
    C -- low --> OK[Allowed]
    L --> R
    R -. opt-in .-> S[(detection_reports)]
    U[User shares a Facebook ad<br/>or post to SafeNest] --> S
    S --> H[Daily hunter]
    T[New HTTPS certificates<br/>crt.sh] --> H
    M[Meta Ad Library<br/>EU/UK ads] --> H
    G[Public Telegram channels] --> H
    H -- model + page check --> P[Promoted HIGH] --> Cat[Signed catalogue] --> All[Every phone]
```

## On the phone

**Order of checks.** The directory always comes first: the bundled 540k-domain list, the signed catalogue, mirror rules (`babu88a.com`), the app lists, then anything this phone learned before. Only a name none of these know reaches the model (`RulesStore.isBlocked` → `LiveDetector.blocksDomain`; `BlockedAppCatalog.reason` → `LiveDetector.appReason`).

**What it looks at.** Only names: a website's registrable domain (`jeetbuzz-bd.live`), an app's package ID and launcher name, the app's install source (sideloaded or a store) and whether it asks to install other apps. It never reads page content, screen text or browsing history. That keeps SafeNest's privacy promise and the Accessibility use Google Play approved.

**Websites.** `web_model.bin`, 256 KB. Scores above the block threshold are blocked and saved; scores in the review band are only queued as reports.

**Apps.** `app_model.bin`, 128 KB. An app installed from an APK file, or one that can install other apps, is blocked from the review threshold; a store-installed app needs the block threshold. App names with Bangla gambling words are blocked directly, because the model was trained on Latin-script names.

**VPN apps.** Every real VPN app declares Android's VPN service, and SafeNest already finds all of them that way, whatever they are called. The detector adds browsers that bring their own VPN or proxy (a name with VPN, proxy, Tor, v2ray and similar, on an app that opens web links). These are blocked like the listed VPN browsers.

**Safety rails.**
- `never_block.txt`: the 7,700 most popular websites (Chrome UX Report top 10k, gambling removed) are never blocked by the model.
- Shared infrastructure (CDNs, Google, Apple, Meta, bKash) is never judged, and CNAME targets skip the model.
- At most 40 new blocks a day per phone; after that, finds are only reported.
- System apps, launchers and the dialer are never judged.
- A corrupt or truncated model file is refused, and detection simply stays off.
- Learned finds cannot be removed during a protection period. Afterwards, `LearnedDirectory.remove` recovers from a wrong block.

**Sharing.** Setup → *Live detection* → *Share new betting sites SafeNest finds* (off by default). When on, the phone sends only flagged names and scores. Links a user shares from Facebook, Messenger, Telegram or a browser (*Share → Report betting ad*) are always sent, because sharing is the user's own choice.

## iPhone DNS profile

The Supabase and Cloudflare DNS-over-HTTPS endpoints use the Android web model and exclusions
after their blocklists and mirror rules. The model scores only the query's registrable domain.
It returns NXDOMAIN at the block threshold. Each running instance can issue up to 40 model
blocks per UTC day. It retains only the day and count, so repeated model blocks use the budget
too, and a fresh instance starts with a fresh budget. The filter keeps no learned directory or
reports and does not log query names. Allowed queries still go to the upstream DNS resolver.

## The daily hunter

`node intelligence/src/cli.mjs hunt`, run by `deploy/oracle/safenest-hunt.timer`, then `publish` signs the new catalogue.

**Sources:**
1. **Phone reports**: detector finds and shared ad links, most-reported first. Facebook redirect links (`l.facebook.com/l.php?u=…`) and URL shorteners are followed to the real site.
2. **Certificate Transparency (crt.sh)**: every new HTTPS site appears in public certificate logs within minutes. The hunter searches 40 known brands a day (rotating) for certificates from the last 3 days, which catches mirrors like `jeetbuzz-bd7.live` the day they launch.
3. **Meta Ad Library API** (`META_AD_LIBRARY_TOKEN`): link captions of active gambling ads. **Limit:** Meta's API only returns commercial ads that reached the EU or UK, so it serves the Global edition. Bangladesh-only Facebook ads reach SafeNest through users sharing them (source 1). Scraping the Ad Library website would break Meta's terms, so SafeNest doesn't.
4. **Public Telegram channels** (`TELEGRAM_CHANNELS`): promoters post the day's mirror links in channel previews (`t.me/s/<channel>`).

**Judging.** Each candidate is scored by the same web model, then `probe.mjs` opens the site on the server and looks for betting, casino, deposit/withdraw and bonus wording in English and Bangla, redirects and APK links.

| Verdict | Rule |
| --- | --- |
| **Promote** (HIGH, active, ships to everyone) | Redirects into a confirmed gambling site; **or** ≥2 kinds of gambling wording on the page and (model ≥ review **or** a known brand in the name); **or** model ≥ block and ≥1 kind of wording |
| **Review** (a person decides in the admin) | Anything in between, or the site didn't load |
| **Reject** | Page loaded, no gambling wording, low model score, no brand |

Nothing is ever promoted on the name alone, and a domain a person already marked (CONFIRMED, FALSE_POSITIVE, DEAD…) is never touched. Promoted domains carry a verified `detector` source with the evidence, which `eligible()` accepts for HIGH entries.

## Blocking gambling servers by address

Mirrors are often parked on the same servers, so the daily `publish` also signs an **IP list**. It holds the addresses that at least 3 different active gambling domains resolved to in the last 30 days of probes (`intelligence/src/ips.mjs`). Phones fetch it next to the catalogue (`.../intelligence/ips`), verify it with the same pinned key (`CatalogVerifier.verifyIpList`, a separate `SAFENEST-IPS/1` header so a domain catalogue can never pass as an IP list), and route those addresses into the tunnel, where traffic is dropped. A new mirror on a known server is blocked even when it is opened by a link, an app or a raw address.

Because blocking an address blocks every site on it:
- only single public addresses are allowed, never ranges (rejected on the phone too);
- shared CDN and proxy networks (Cloudflare, Fastly, Akamai, Google, CloudFront, Azure Front Door, DDoS-Guard, Sucuri) are never chosen;
- `data/blocklists/ip-exclusions.txt` takes any address an ordinary site turns out to share;
- the list is capped at 3,000 addresses and expires after 30 days unless re-published.

New addresses take effect the next time the VPN starts (reboot, Always-on reconnect or app update).

## Retraining the model

```sh
curl -LO https://raw.githubusercontent.com/zakird/crux-top-lists/main/data/global/current.csv.gz
node --max-old-space-size=6000 tools/detector/train.mjs --popular current.csv.gz --revision <N>
node tools/detector/golden.mjs   # refresh the Java parity vectors
node scripts/build-dns-detector.mjs   # refresh the DoH assets
sh run-core-tests.sh              # DetectorRegression proves Java scores match the trainer
```

Training takes about 5 minutes. Positives are every gambling domain in `data/` (535k registrable domains). Negatives are the Chrome UX Report top-million websites (707k), minus anything listed or carrying a gambling brand or word. Thresholds are picked on a held-out 10% so that 0.05% of popular sites would be blocked and 1% would be reviewed. As the hunter and users confirm new sites, they join the lists and the next retrain learns from them.

**Current model (revision 1), on held-out data:**

| Model | Blocks (no list needed) | Flags for review | Popular sites wrongly blocked |
| --- | --- | --- | --- |
| Websites | 55% of unseen gambling domains | 80% | 0.05% (then `never_block` covers the top 7,700) |
| Apps | 53% | 77% | 0.05% |

The app figures are measured on package IDs and names built from gambling and popular domains, because there is no public dataset of real gambling APK names. Real reports from phones should replace that before the next retrain.

## Files

| File | Role |
| --- | --- |
| `tools/detector/features.mjs` | Feature spec, hashing, model file format (shared with Java) |
| `tools/detector/train.mjs`, `golden.mjs` | Trainer and Java parity vectors |
| `android/.../DetectorModel.java` | Model reader and scorer, pure Java |
| `android/.../LiveDetector.kt`, `LearnedDirectory.kt` | Phone-side decisions, permanent learned directory, opt-in reports |
| `android/.../ReportLinkActivity.kt` | *Share → Report betting ad* |
| `android/app/src/main/assets/detector/` | Models, `never_block.txt`, `model_card.json` |
| `supabase/migrations/20261207120000_live_detection.sql` | `detection_reports` queue, new source types |
| `supabase/functions/detection-report/` | Anonymous report intake (no account, IP or device ID stored) |
| `intelligence/src/hunt.mjs` | Daily hunter |
