package com.safenest.app

import android.content.Context
import java.net.InetAddress

/** Curated gambling IP ranges (assets/blocked_apps/blocked_ips.txt), validated by IpRules. */
object BlockedIps {
    data class Range(val address: InetAddress, val prefix: Int)
    @Volatile private var ranges: List<Range>? = null

    fun ranges(context: Context): List<Range> {
        ranges?.let { return it }
        return synchronized(this) {
            ranges ?: try {
                context.assets.open("blocked_apps/blocked_ips.txt").bufferedReader().useLines { lines ->
                    lines.mapNotNull { IpRules.parseBlockEntry(it) }
                        .map { Range(InetAddress.getByAddress(it[0] as ByteArray), it[1] as Int) }
                        .take(2000).toList()
                }
            } catch (_: Exception) { emptyList<Range>() }
                // Plus the signed list of servers hosting several confirmed gambling sites (daily hunter).
                .plus(IpCatalogStore.ranges(context)).distinct().also { ranges = it }
        }
    }

    /** A newer signed IP list was installed; the next VPN start routes it. */
    fun invalidate() { ranges = null }
}
