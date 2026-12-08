package com.safenest.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Phone makers' own background killers (Xiaomi Autostart, Oppo/Realme startup manager, Vivo background
 * start, Huawei app launch, Samsung sleeping apps, Tecno/Infinix Phone Master). Android's battery exemption
 * alone does not stop them, so setup opens the right page for this phone with a short instruction.
 * Component names follow the community lists at dontkillmyapp.com; the first one that resolves is used.
 */
object OemBackgroundSettings {
    data class Page(val intent: Intent, val english: String, val bangla: String)

    private data class Brand(val makers: Set<String>, val components: List<Pair<String, String>>, val english: String, val bangla: String)

    private val brands = listOf(
        Brand(setOf("xiaomi", "redmi", "poco"), listOf(
            "com.miui.securitycenter" to "com.miui.permcenter.autostart.AutoStartManagementActivity",
            "com.miui.securitycenter" to "com.miui.powercenter.PowerSettings"),
            "Turn on Autostart for SafeNest. Then in Battery saver choose “No restrictions”.",
            "SafeNest-এর জন্য Autostart চালু করুন। তারপর Battery saver-এ “No restrictions” বেছে নিন।"),
        Brand(setOf("oppo", "realme", "oneplus"), listOf(
            "com.coloros.safecenter" to "com.coloros.safecenter.permission.startup.StartupAppListActivity",
            "com.coloros.safecenter" to "com.coloros.safecenter.startupapp.StartupAppListActivity",
            "com.oplus.safecenter" to "com.oplus.safecenter.permission.startup.StartupAppListActivity",
            "com.oppo.safe" to "com.oppo.safe.permission.startup.StartupAppListActivity",
            "com.oneplus.security" to "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
            "Allow SafeNest to auto-launch and run in the background.",
            "SafeNest-কে auto-launch ও background-এ চলার অনুমতি দিন।"),
        Brand(setOf("vivo", "iqoo"), listOf(
            "com.vivo.permissionmanager" to "com.vivo.permissionmanager.activity.BgStartUpManagerActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity",
            "com.iqoo.secure" to "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
            "Allow SafeNest to start in the background, and allow high background power use.",
            "SafeNest-কে background-এ চালু হতে দিন এবং high background power use অনুমতি দিন।"),
        Brand(setOf("huawei", "honor"), listOf(
            "com.huawei.systemmanager" to "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
            "com.huawei.systemmanager" to "com.huawei.systemmanager.optimize.process.ProtectActivity",
            "com.hihonor.systemmanager" to "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            "In App launch, set SafeNest to “Manage manually” and turn on all three switches.",
            "App launch-এ SafeNest-কে “Manage manually” করে তিনটি সুইচই চালু করুন।"),
        Brand(setOf("samsung"), listOf(
            "com.samsung.android.lool" to "com.samsung.android.sm.battery.ui.BatteryActivity",
            "com.samsung.android.lool" to "com.samsung.android.sm.ui.battery.BatteryActivity"),
            "In Background usage limits, make sure SafeNest is not in Sleeping or Deep sleeping apps.",
            "Background usage limits-এ দেখুন SafeNest যেন Sleeping বা Deep sleeping apps-এ না থাকে।"),
        Brand(setOf("tecno", "infinix", "itel"), listOf(
            "com.transsion.phonemaster" to "com.cyin.himgr.autostart.AutoStartActivity"),
            "In Phone Master, turn on Auto-start for SafeNest.",
            "Phone Master-এ SafeNest-এর জন্য Auto-start চালু করুন।"),
        Brand(setOf("asus"), listOf(
            "com.asus.mobilemanager" to "com.asus.mobilemanager.powersaver.PowerSaverSettings"),
            "Allow SafeNest to auto-start and exclude it from power saving.",
            "SafeNest-কে auto-start করতে দিন এবং power saving থেকে বাদ দিন।"),
    )

    /** Packages whose activities setup may open; listed in the manifest's <queries> so they resolve on Android 11+. */
    val packages: Set<String> = brands.flatMap { b -> b.components.map { it.first } }.toSet()

    /** The maker-specific page for this phone, or null on phones without an extra background killer. */
    fun page(context: Context): Page? {
        val maker = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()
        val brand = brands.firstOrNull { b -> b.makers.any { maker.contains(it) } } ?: return null
        for ((pkg, cls) in brand.components) {
            val intent = Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (resolves(context, intent)) return Page(intent, brand.english, brand.bangla)
        }
        // The page moved in this OS version: fall back to SafeNest's own App info, where the maker's
        // battery and autostart options usually live too.
        val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return Page(details, brand.english, brand.bangla)
    }

    private fun resolves(context: Context, intent: Intent): Boolean = try {
        context.packageManager.resolveActivity(intent, 0)?.activityInfo?.exported == true
    } catch (_: Exception) { false }
}
