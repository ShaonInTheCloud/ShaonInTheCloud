# Handoff for AI coding agents (Codex, ChatGPT, Claude)

Owner: Md Humaun Kabir. Main project: **SafeNest** (`safenest/`), a self-exclusion app that blocks gambling sites and apps on Android, for Bangladesh plus a Global edition. Read `safenest/README.md` and `safenest/docs/live-detection.md` first.

## Current state (7 Dec 2026)
- Open PR #33, branch `feature/live-detection`, with all CI green:
  - On-device detector: `DetectorModel.java`, `LiveDetector.kt`, `LearnedDirectory.kt`. Models live in `android/app/src/main/assets/detector/`; trainer in `tools/detector/`.
  - Daily server hunter: `intelligence/src/hunt.mjs` and `cli.mjs hunt`, run by `deploy/oracle/safenest-hunt.timer`.
  - Report queue: migration `20261207120000_live_detection.sql` and function `supabase/functions/detection-report/`.
  - "Share → Report betting ad": `ReportLinkActivity.kt`.
  - Signed IP list: `intelligence/src/ips.mjs`, `CatalogVerifier.verifyIpList`, `IpCatalogStore.kt`.
  - Google Play uninstall dialog guard: `SystemScreenGuard.confirmationReason`.
- Not done yet:
  - Deploy the PR: apply the migration, deploy the `detection-report` function, and fill `/etc/safenest-hunt.env` with the service key and catalogue signing key on the Oracle server.
  - Mention opt-in sharing in the Google Play data-safety form.
  - Test on a real phone.
- Ideas not built:
  - SNI filtering, which needs a full-traffic tunnel and costs battery.
  - A Bangladesh proxy for the hunter.
  - An iPhone version of the web model (Core ML in the content filter).

## Rules you must keep
- Never read page content, screen text or browsing history on the phone. Only names (domain, package ID, app label) are used. Page checks happen on the server only.
- Lock contract (owner, 17 Oct 2026): SafeNest's own Settings pages (App info, Storage, VPN page) stay open. Only the destructive action bounces Home: Uninstall, Force stop, Clear storage, turning Always-on off, Forget VPN. Other VPN apps bounce Home during protection.
- Do not enable Android "Block connections without VPN" (lockdown): the VPN is DNS-only, so lockdown breaks browsing.
- Never block shared CDN IPs or IP ranges; single addresses only.
- Bangla website copy: never use the word জুয়া; write বেটিং.
- Do not scrape Meta's Ad Library website (it breaks Meta's terms). Use the official API (EU/UK ads only) and user-shared links.

## Run the checks before every push
```sh
cd safenest
sh run-core-tests.sh                      # pure Java: DNS, catalog, guard, detector, IP list
npm ci && npm test                        # Supabase functions and migrations (PGlite)
(cd intelligence && npm ci && node --test test/hunt.test.mjs test/core.test.mjs test/ips.test.mjs)
cd android && ./gradlew :app:compilePlayDebugKotlin :app:testPlayDebugUnitTest :app:lintPlayDebug
```
The emulator end-to-end test (`connectedLabDebugAndroidTest`) runs in GitHub Actions. It takes about 15 minutes.

## How to work
Small branches and PRs, tests with every change, commit messages that explain why. Ask the owner before anything that costs money, publishes, or touches payments or signing keys.
