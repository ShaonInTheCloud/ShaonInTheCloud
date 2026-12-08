# Closing bypasses 4–6

Status on `feature/live-detection`, December 2026. What an ordinary Play app can do without device-owner mode, and what is left.

## 4. Another user, guest mode or a second space

SafeNest's VPN and guard only run in the user or profile where SafeNest is installed. Android gives ordinary apps no way to list, block or remove other users. Only a device owner can set `DISALLOW_ADD_USER` / `DISALLOW_USER_SWITCH` ([Android: manage multiple users](https://developer.android.com/work/dpc/dedicated-devices/multiple-users)), and SafeNest's owner-lab build already uses device-owner restrictions.

**Built:**
- During a paid period, Settings pages that hold the controls now bounce Home: *Add user*, *Add guest*, *Allow multiple users*, Xiaomi *Create second space*, and Android 15 *Private space → Set up* (`SystemScreenGuard.isUserSpaceScreen`). Lists that only link to those pages, such as System or Special features, stay usable.
- Apps that open a separate profile or space now bounce Home like gambling apps (`AppBlockRules.PROFILE_TOOL`): Samsung Secure Folder, Island, Shelter, MIUI Second space, Huawei PrivateSpace and ColorOS private space.

**Limits:** A guest or user created *before* the paid period can still be switched to from the lock screen or Quick Settings, because SafeNest does not watch System UI. On most phones multiple users are off by default. For families, device-owner setup (`StrongLockProvisioning`) blocks it completely.

## 5. The guard switched off, or killed by battery savers

Xiaomi, Huawei, Oppo and others often stop Accessibility services after a restart or in battery saver ([dontkillmyapp.com](https://dontkillmyapp.com/oppo); [AppBlock's notes](https://appblock.app/my-accessibility-keeps-turning-off-what-can-i-do-2/)). A stopped guard can't send anyone Home, so the VPN now acts as a watchdog.

**Built: guard watchdog** (`SafeNestVpnService.watchGuard`, rules in `GuardWatchRules`):
- If the guard is off or disconnected for 45 seconds during a paid period, the VPN routes all traffic into the tunnel and drops it. Calls, SMS and SafeNest itself keep working.
- A high-priority notice opens Accessibility settings ("SafeNest guard is off: internet paused").
- As soon as the guard runs again, internet comes back by itself.
- It only arms after the guard has run once in the period, so first-time setup is never cut off. The 45-second grace covers app updates and quick rebinds.

**Built: battery-saver hardening**
1. **Battery exemption.** Setup shows the status and opens Android's battery optimisation list. It uses the settings list rather than the direct exemption prompt, which Google Play limits to approved use cases.
2. **Foreground service.** The VPN runs as a foreground service with its own notification.
3. **Phone-maker killers.** Setup detects the brand and opens that maker's own page, with a one-line instruction (`OemBackgroundSettings`): Xiaomi/Redmi/Poco Autostart and battery saver, Oppo/Realme/OnePlus startup manager, Vivo/iQOO background start, Huawei/Honor app launch, Samsung sleeping apps, Tecno/Infinix/itel Phone Master, and Asus. If the page has moved, it falls back to SafeNest's App info.
4. **Locked once set.** During a paid period, SafeNest's own battery choice page (Unrestricted / Optimized / Restricted, or MIUI's equivalents) bounces Home once SafeNest is already unrestricted. It stays reachable during setup, the same contract as the VPN page.
5. **If it is changed anyway.** A high-priority alert asks the user to set Unrestricted again. If the guard is then stopped, the watchdog above pauses internet.

**Limit:** No app can fully stop a maker's killer. These steps make it rare, and the watchdog keeps it from becoming a way to gamble.

## 6. Another device

No app can control a phone, laptop or cybercafé PC it isn't installed on. What works in practice:

1. **One subscription, many devices.** Gamban covers up to 15 devices per account ([Gamban KB](https://kb.gamban.com/en-gb/11-/6-gamban)). SafeNest already has Android, the iPhone DNS profile, and the DNS-over-HTTPS filter, which Windows 11, macOS and every major browser can use. Offering that across devices on one account and setting it up on the user's own laptop is the next product step.
2. **Accountability partner (not built yet).** Apps like Covenant Eyes and Accountable2You tell a trusted person about tampering and uninstall attempts. For SafeNest, the guard-down, VPN-revoked and uninstall-blocked events would be sent to a partner the user chose. It needs a small server table, a notification and partner consent.
3. **Home Wi-Fi.** A family can point the home router's DNS at a filtering resolver so every device at home is covered. SafeNest would need a plain-DNS endpoint for routers; today it serves DNS-over-HTTPS.
