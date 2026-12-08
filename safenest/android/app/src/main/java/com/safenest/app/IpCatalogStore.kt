package com.safenest.app

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.net.URI
import java.time.Instant
import javax.net.ssl.HttpsURLConnection

/**
 * Server addresses that host several confirmed gambling sites, from the daily hunter. New mirror domains are
 * often parked on the same servers, so blocking the address catches them before anyone knows their names.
 *
 * The list is signed with the same pinned key as the domain catalog (CatalogVerifier.verifyIpList), lives next
 * to it on the server (".../catalog" -> ".../ips"), and only ever holds single public addresses, never ranges.
 * Routes apply the next time the VPN starts (reboot, Always-on reconnect or app update).
 */
object IpCatalogStore {
    private const val FILE = "signed-ip-list-v1.bin"
    @Volatile private var cached: List<BlockedIps.Range>? = null
    private val lock = Any()

    private fun file(context: Context) = AtomicFile(File(context.applicationContext.filesDir, FILE))

    /** ".../functions/v1/intelligence/catalog" -> ".../functions/v1/intelligence/ips"; null for other layouts. */
    fun ipUrl(catalogUrl: String): String? =
        if (catalogUrl.startsWith("https://") && catalogUrl.substringBefore('?').endsWith("/catalog"))
            catalogUrl.substringBefore('?').removeSuffix("/catalog") + "/ips" +
                catalogUrl.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        else null

    /** Verified addresses from the last installed list. A list that no longer verifies is ignored, not trusted. */
    fun ranges(context: Context): List<BlockedIps.Range> {
        cached?.let { return it }
        synchronized(lock) {
            cached?.let { return it }
            val key = CatalogStore.configuration(context).publicKeyPem
            val loaded = try {
                if (key.isBlank()) emptyList() else {
                    val bytes = file(context).readFully()
                    // Re-verify the signature on every load. Judge it at its own issue time, so an expired list keeps
                    // protecting until a newer one arrives instead of silently dropping its addresses.
                    val issued = Instant.parse(payloadLines(bytes)[2].removePrefix("issued-at:")).plusSeconds(1)
                    CatalogVerifier.verifyIpList(bytes, key, 0, issued).addresses
                        .map { BlockedIps.Range(java.net.InetAddress.getByAddress(it[0] as ByteArray), it[1] as Int) }
                }
            } catch (_: Exception) { emptyList() }
            cached = loaded
            return loaded
        }
    }

    /** Payload lines of a stored envelope; only read after or for signature verification. */
    private fun payloadLines(bytes: ByteArray): List<String> {
        val payloadRow = String(bytes, Charsets.US_ASCII).lines()[1].removePrefix("payload:")
        return String(java.util.Base64.getDecoder().decode(payloadRow), Charsets.US_ASCII).lines()
    }

    private fun installedRevision(context: Context): Long =
        try { payloadLines(file(context).readFully())[1].removePrefix("revision:").toLong() } catch (_: Exception) { 0L }

    /** Downloads and installs a newer signed IP list. Failures keep the last good list. */
    fun refresh(context: Context) {
        val configuration = CatalogStore.configuration(context)
        if (configuration.publicKeyPem.isBlank()) return
        val url = ipUrl(configuration.sourceUrl) ?: return
        val connection = URI(url).toURL().openConnection() as HttpsURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept-Encoding", "identity")
            if (connection.responseCode != 200) return
            if (connection.contentLengthLong > 1_000_000) return
            val bytes = connection.inputStream.use { CatalogVerifier.readBounded(it, 1_000_000) }
            synchronized(lock) {
                CatalogVerifier.verifyIpList(bytes, configuration.publicKeyPem, installedRevision(context), Instant.now())
                val target = file(context)
                val out = target.startWrite()
                try { out.write(bytes); target.finishWrite(out) } catch (e: Exception) { target.failWrite(out); throw e }
                cached = null
            }
            BlockedIps.invalidate()
        } catch (_: Exception) {
            // Offline, not published yet, or rejected: keep the last verified list.
        } finally { connection.disconnect() }
    }
}
