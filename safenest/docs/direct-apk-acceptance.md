# Consumer Direct APK acceptance

A green debug build is not a release. Record evidence against the exact APK intended for customers. Use a spare, personally owned or authorized test phone. Start with Honor for the reported issue; record any other model separately rather than treating it as an Honor pass.

## Before testing

- Record commit, workflow run, APK SHA-256, package, Android device and OS version. Verify the APK with `apksigner`; compare its signer to a verified previous Direct distribution, not the Play upload certificate. Confirm an incremented version code. If same-package Play and Direct signers differ, do not claim a seamless upgrade between them.
- Use only an approved test entitlement and synthetic test destinations. Never use a customer's credentials, place a live payment, enroll a primary device, or reset a phone. Keep personal account and DNS data out of evidence.
- Keep a verified previous Direct APK available for the test. On the spare phone, test a clean download through the intended browser and installer, and separately test an in-place update with the matching signer. Do not uninstall to make a failed upgrade pass.

For an exact earlier Direct APK, run the signed-pair preflight before using a test phone (Android SDK `apksigner` and `apkanalyzer` must be on PATH):

```sh
python3 -I scripts/verify-direct-signing.py --previous-apk previous-direct.apk \
  --apk candidate-direct.apk --apksigner "$(command -v apksigner)" \
  --apkanalyzer "$(command -v apkanalyzer)"
```

This checks both signatures against the pinned Direct certificate, both application IDs, and a strictly increasing version code. It does not install anything or demonstrate data preservation. If no earlier customer APK exists, document first distribution independently and use the exact signed candidate for the clean-install test; do not describe that as upgrade coverage.

## Acceptance checks

| Scenario | Expected result |
| --- | --- |
| New install, no verified access | App explains the next step without claiming active protection. |
| Confirmed account without active access, in English and Bangla | App says protection hasn’t started. The APK does not offer a new trial or purchase, and its website link is informational. |
| Pending or expired test entitlement | Pending is not shown as active; expired access does not leave a stale active status. Verify a later valid entitlement can recover the setup. |
| Paid test entitlement, VPN permission declined | Home explains that website filtering is not active and provides a way to retry. |
| VPN granted, App Guard not granted or unavailable on this installer | Known synthetic blocked domain fails, benign control works, and the app explains that App Guard is not active. |
| Optional App Guard granted after disclosure | A recognized harmless test fixture is blocked as expected; an ordinary app remains usable. |
| Accessibility or VPN revoked in Android Settings | SafeNest does not bounce the system controls. Status reflects the actual change and ordinary browsing works after VPN disconnect. |
| Ordinary Settings and recovery | A clean unmanaged install shows no enrollment, reset, or new Device Administrator prompt. Existing Android permissions can be removed normally. |
| Android removal | App info and uninstall remain accessible; normal browsing continues after removal. |
| Matching-signer update and restart | Before updating the spare phone, save a throwaway support-note marker, a synthetic rule and language choice. Update without uninstalling; verify all three values survive and protection status is accurate after restart. Record the checks, not the note. |
| English and Bangla | Key screens, disclosure, errors and recovery actions are readable; Android Back works; reduced motion does not prevent setup. |

Support notes are stored on-device. If installers use different signers, stop the update test. Do not treat sign-in as a backup or advise uninstalling from a primary phone to make the installation work.

If Android limits Accessibility for a browser-installed APK, record the exact message and expected supported behavior without bypassing the operating system safeguard. No private device identifiers or secrets belong in the evidence.

Keep signing, device acceptance, payment readiness, and publication as distinct gates. Do not publish a debug build or describe this checklist as a completed test.
