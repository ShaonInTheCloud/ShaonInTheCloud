package com.safenest.app

import android.content.Context
import org.json.JSONObject

/**
 * Websites and apps SafeNest found on this phone with its live detector. Once something is here it is
 * blocked for good, alongside the bundled directory: it survives restarts, app updates and catalog
 * refreshes, and cannot be removed while a protection period is active.
 *
 * Each find is also queued as a report so the SafeNest team can confirm it and ship it to every user
 * in the signed catalog (sent only when the user turned on sharing; see LiveDetector.uploadReports).
 */
object LearnedDirectory {
    private const val PREFS = "safenest_learned"
    private const val DOMAINS = "domains"           // "site\tscore\trevision\tepochDay"
    private const val APPS = "apps"                 // "package\treason\tscore\trevision\tepochDay"
    private const val REPORTS = "pending_reports"   // JSON lines
    private const val SHARE = "share_reports"
    private const val MAX_REPORTS = 200

    data class Report(val kind: String, val value: String, val label: String?, val score: Double, val revision: Int, val blocked: Boolean) {
        fun toJson(): JSONObject = JSONObject().put("kind", kind).put("value", value).put("score", Math.round(score * 1000) / 1000.0)
            .put("model_revision", revision).put("blocked", blocked).apply { if (!label.isNullOrBlank()) put("label", label.take(80)) }
        companion object {
            fun parse(line: String): Report? = runCatching {
                val o = JSONObject(line)
                Report(o.getString("kind"), o.getString("value"), o.optString("label").takeIf { it.isNotBlank() },
                    o.getDouble("score"), o.getInt("model_revision"), o.getBoolean("blocked"))
            }.getOrNull()
        }
    }

    @Volatile private var domainCache: Map<String, String>? = null
    @Volatile private var appCache: Map<String, String>? = null

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun today() = System.currentTimeMillis() / 86_400_000L

    @Synchronized private fun domains(context: Context): Map<String, String> = domainCache ?: prefs(context)
        .getStringSet(DOMAINS, emptySet()).orEmpty().associateBy { it.substringBefore('\t') }.also { domainCache = it }

    @Synchronized private fun apps(context: Context): Map<String, String> = appCache ?: prefs(context)
        .getStringSet(APPS, emptySet()).orEmpty().associateBy { it.substringBefore('\t') }.also { appCache = it }

    fun hasDomain(context: Context, site: String): Boolean = site in domains(context)

    /** The saved block reason for an app, or null when the detector never flagged it. */
    fun appReason(context: Context, pkg: String): String? = apps(context)[pkg]?.split('\t')?.getOrNull(1)

    fun learnedDomains(context: Context): Set<String> = domains(context).keys
    fun learnedApps(context: Context): Set<String> = apps(context).keys

    /** Counts today's new blocks; false once the daily cap is reached. */
    @Synchronized fun allowNewBlock(context: Context, perDay: Int): Boolean {
        val p = prefs(context)
        val day = today()
        val used = if (p.getLong("block_day", -1) == day) p.getInt("block_count", 0) else 0
        return used < perDay
    }

    @Synchronized private fun countBlock(context: Context) {
        val p = prefs(context)
        val day = today()
        val used = if (p.getLong("block_day", -1) == day) p.getInt("block_count", 0) else 0
        p.edit().putLong("block_day", day).putInt("block_count", used + 1).apply()
    }

    @Synchronized fun addDomain(context: Context, site: String, score: Double, revision: Int) {
        if (hasDomain(context, site)) return
        val set = prefs(context).getStringSet(DOMAINS, emptySet()).orEmpty() + "$site\t${"%.3f".format(java.util.Locale.ROOT, score)}\t$revision\t${today()}"
        prefs(context).edit().putStringSet(DOMAINS, set).apply()
        domainCache = null
        countBlock(context)
        queueReport(context, "web", site, null, score, revision, true)
        RulesStore.catalogChanged(context)
    }

    @Synchronized fun addApp(context: Context, pkg: String, label: String?, reason: String, score: Double, revision: Int) {
        if (pkg in apps(context)) return
        val set = prefs(context).getStringSet(APPS, emptySet()).orEmpty() + "$pkg\t$reason\t${"%.3f".format(java.util.Locale.ROOT, score)}\t$revision\t${today()}"
        prefs(context).edit().putStringSet(APPS, set).apply()
        appCache = null
        countBlock(context)
        queueReport(context, if (reason == AppBlockRules.VPN_BROWSER) "vpn_app" else "app", pkg, label, score, revision, true)
    }

    /** Removing a find is allowed only outside a protection period (false-positive recovery). */
    @Synchronized fun remove(context: Context, value: String): Boolean {
        if (ProtectionCommitment.isActive(context)) return false
        val p = prefs(context)
        val d = p.getStringSet(DOMAINS, emptySet()).orEmpty().filterNot { it.substringBefore('\t') == value }.toSet()
        val a = p.getStringSet(APPS, emptySet()).orEmpty().filterNot { it.substringBefore('\t') == value }.toSet()
        p.edit().putStringSet(DOMAINS, d).putStringSet(APPS, a).apply()
        domainCache = null; appCache = null
        RulesStore.catalogChanged(context)
        return true
    }

    fun sharesReports(context: Context): Boolean = prefs(context).getBoolean(SHARE, false)
    fun setShareReports(context: Context, value: Boolean) { prefs(context).edit().putBoolean(SHARE, value).apply() }

    @Synchronized fun queueReport(context: Context, kind: String, value: String, label: String?, score: Double, revision: Int, blocked: Boolean) {
        val p = prefs(context)
        val existing = p.getString(REPORTS, "").orEmpty().lines().filter { it.isNotBlank() }
        if (existing.any { Report.parse(it)?.let { r -> r.kind == kind && r.value == value && (r.blocked || !blocked) } == true }) return
        val kept = existing.filterNot { Report.parse(it)?.value == value } + Report(kind, value, label, score, revision, blocked).toJson().toString()
        p.edit().putString(REPORTS, kept.takeLast(MAX_REPORTS).joinToString("\n")).apply()
    }

    @Synchronized fun pendingReports(context: Context): List<Report> =
        prefs(context).getString(REPORTS, "").orEmpty().lines().mapNotNull { if (it.isBlank()) null else Report.parse(it) }

    @Synchronized fun markReported(context: Context, sent: List<Report>) {
        val done = sent.map { it.kind + "|" + it.value }.toSet()
        val left = pendingReports(context).filterNot { it.kind + "|" + it.value in done }
        prefs(context).edit().putString(REPORTS, left.joinToString("\n") { it.toJson().toString() }).apply()
    }
}
