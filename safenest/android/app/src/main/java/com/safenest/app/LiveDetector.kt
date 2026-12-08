package com.safenest.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Live, offline detection of gambling websites and apps that are not in SafeNest's directory yet.
 *
 * Order for every website or app: the directory first (bundled lists, signed catalog, mirror rules,
 * then anything this phone learned before); only when nothing there matches does the on-device model
 * (DetectorModel, assets/detector) score the name. A confident score blocks it and saves it to the
 * learned directory for good; a borderline score only queues a report for the SafeNest team.
 *
 * Only names are scored: a site's registrable domain, an app's package ID and launcher name, plus the
 * app's install source and whether it can install other apps. Page content is never read.
 */
object LiveDetector {
    const val DETECTED_APP = "detected_app"
    private const val DIR = "detector"
    /** Bounds the damage of a bad model: after this many new blocks in a day, the rest are only reported. */
    private const val MAX_NEW_BLOCKS_PER_DAY = 40

    private data class Models(val web: DetectorModel?, val app: DetectorModel?, val neverBlock: Set<String>)
    @Volatile private var models: Models? = null

    /** Shared infrastructure behind CNAMEs and app traffic: never judged by name. */
    private val infrastructure = setOf(
        "akamaiedge.net", "akamai.net", "akamaihd.net", "akadns.net", "edgekey.net", "edgesuite.net", "cloudfront.net",
        "amazonaws.com", "fastly.net", "fastlylb.net", "cloudflare.net", "cloudflare.com", "azureedge.net", "azurefd.net",
        "trafficmanager.net", "windows.net", "googlevideo.com", "gvt1.com", "gvt2.com", "googleapis.com", "gstatic.com",
        "googleusercontent.com", "googlesyndication.com", "doubleclick.net", "app-measurement.com", "fbcdn.net",
        "facebook.net", "whatsapp.net", "cdninstagram.com", "tiktokcdn.com", "ytimg.com", "apple.com", "icloud.com",
        "mzstatic.com", "samsung.com", "samsungcloud.com", "xiaomi.com", "miui.com", "jsdelivr.net", "unpkg.com", "bkash.com")

    private val storeInstallers = setOf(
        "com.android.vending", "com.google.android.feedback", "com.sec.android.app.samsungapps", "com.huawei.appmarket",
        "com.xiaomi.mipicks", "com.xiaomi.market", "com.oppo.market", "com.heytap.market", "com.vivo.appstore",
        "com.amazon.venezia", "com.transsion.phonemaster", "com.transsnet.store")

    /** Gambling words in Bangla app names; the model only knows Latin script. Detection only, never shown. */
    private val banglaTerms = listOf("ক্যাসিনো", "বাজি", "বেটিং", "জুয়া", "স্লট", "জ্যাকপট", "তিন পাত্তি", "লটারি")
    private val vpnWords = Regex("(^|[^a-z])(vpn|proxy|unblock|unblocker|v2ray|shadowsocks|psiphon|tunnel|wireguard|openvpn|tor)([^a-z]|$)")

    private fun models(context: Context): Models {
        models?.let { return it }
        return synchronized(this) {
            models ?: run {
                fun load(name: String) = runCatching { context.assets.open("$DIR/$name").use { DetectorModel.read(it) } }.getOrNull()
                val never = runCatching {
                    context.assets.open("$DIR/never_block.txt").bufferedReader().useLines { lines ->
                        lines.map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }.toHashSet()
                    }
                }.getOrDefault(hashSetOf())
                Models(load("web_model.bin"), load("app_model.bin"), never).also { models = it }
            }
        }
    }

    private val decisions = object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?) = size > 2048
    }

    /**
     * True when a website not on any list should be blocked. Called by RulesStore.isBlocked after every
     * list has said no, so it only ever sees unknown names.
     */
    fun blocksDomain(context: Context, host: String): Boolean = try { judgeDomain(context, host) } catch (_: Throwable) {
        // The detector must never take the DNS filter or the app guard down with it.
        false
    }

    private fun judgeDomain(context: Context, host: String): Boolean {
        val site = DetectorModel.registrableDomain(host) ?: return false
        if (LearnedDirectory.hasDomain(context, site)) return true
        val m = models(context)
        val model = m.web ?: return false
        if (site in m.neverBlock || site in infrastructure || site.endsWith(".local") || site.endsWith(".arpa")) return false
        synchronized(decisions) { decisions["w:$site"]?.let { return it } }
        val score = model.score(DetectorModel.domainFeatures(site) ?: return false)
        val block = score >= model.blockThreshold && LearnedDirectory.allowNewBlock(context, MAX_NEW_BLOCKS_PER_DAY)
        when {
            block -> LearnedDirectory.addDomain(context, site, score, model.revision)
            score >= model.reviewThreshold -> LearnedDirectory.queueReport(context, "web", site, null, score, model.revision, false)
        }
        synchronized(decisions) { decisions["w:$site"] = block }
        return block
    }

    /**
     * An AppBlockRules-style reason for an installed app no list knows, or "". Called by BlockedAppCatalog
     * after its own rules said no and the app is not an essential system app.
     */
    fun appReason(context: Context, pkg: String, label: String?): String = try { judgeApp(context, pkg, label) } catch (_: Throwable) { "" }

    private fun judgeApp(context: Context, pkg: String, label: String?): String {
        LearnedDirectory.appReason(context, pkg)?.let { return it }
        val text = (pkg + " " + label.orEmpty()).lowercase()
        if (label != null && banglaTerms.any { label.contains(it) }) return learnApp(context, pkg, label, DETECTED_APP, 1.0, 0)
        // A browser that brings its own VPN or proxy moves traffic out of the DNS filter (see vpn_browsers.txt).
        if (vpnWords.containsMatchIn(text) && handlesWebLinks(context, pkg)) return learnApp(context, pkg, label, AppBlockRules.VPN_BROWSER, 1.0, 0)
        val model = models(context).app ?: return ""
        val score = model.score(DetectorModel.appFeatures(pkg, label) ?: return "")
        // Gambling apps in Bangladesh mostly arrive as APK files from the operator's site, then update themselves.
        val risky = isSideloaded(context, pkg) || canInstallApps(context, pkg)
        val threshold = if (risky) model.reviewThreshold else model.blockThreshold
        return when {
            score >= threshold && LearnedDirectory.allowNewBlock(context, MAX_NEW_BLOCKS_PER_DAY) ->
                learnApp(context, pkg, label, DETECTED_APP, score, model.revision)
            score >= model.reviewThreshold -> { LearnedDirectory.queueReport(context, "app", pkg, label, score, model.revision, false); "" }
            else -> ""
        }
    }

    private fun learnApp(context: Context, pkg: String, label: String?, reason: String, score: Double, revision: Int): String {
        LearnedDirectory.addApp(context, pkg, label, reason, score, revision)
        return reason
    }

    private fun handlesWebLinks(context: Context, pkg: String): Boolean = try {
        context.packageManager.queryIntentActivities(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com/")).setPackage(pkg), 0).isNotEmpty()
    } catch (_: Exception) { false }

    private fun isSideloaded(context: Context, pkg: String): Boolean = try {
        val installer = if (Build.VERSION.SDK_INT >= 30) context.packageManager.getInstallSourceInfo(pkg).installingPackageName
        else @Suppress("DEPRECATION") context.packageManager.getInstallerPackageName(pkg)
        installer == null || installer !in storeInstallers
    } catch (_: Exception) { false }

    private fun canInstallApps(context: Context, pkg: String): Boolean = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS).requestedPermissions
            ?.contains("android.permission.REQUEST_INSTALL_PACKAGES") == true
    } catch (_: Exception) { false }

    /**
     * Sends queued finds to the SafeNest review queue, only when the user turned on sharing.
     * A report is a name the detector flagged (a site's registrable domain or an app's package ID and
     * name) with its score; never a browsing history. Called from CatalogUpdateJob.
     */
    fun uploadReports(context: Context) {
        // Links the user shared on purpose always go; automatic finds only when sharing is on.
        val shares = LearnedDirectory.sharesReports(context)
        val pending = LearnedDirectory.pendingReports(context).filter { shares || it.kind == "link" }
        if (pending.isEmpty()) return
        val batch = pending.take(25)
        val body = JSONObject().put("reports", JSONArray(batch.map { it.toJson() }))
        val connection = URL(BuildConfig.SUPABASE_URL + "/functions/v1/detection-report").openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 12_000; connection.readTimeout = 12_000
            connection.instanceFollowRedirects = false
            connection.requestMethod = "POST"; connection.doOutput = true
            connection.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (connection.responseCode in 200..299) LearnedDirectory.markReported(context, batch)
        } catch (_: Exception) {
            // Offline: keep the queue for the next run.
        } finally { connection.disconnect() }
    }
}
