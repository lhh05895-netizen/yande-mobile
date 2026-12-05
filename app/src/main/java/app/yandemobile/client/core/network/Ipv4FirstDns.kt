package app.yandemobile.client.core.network

import android.util.Log
import okhttp3.Dns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.UnknownHostException

/**
 * Resolves hosts with IPv4 addresses first.
 *
 * Why this exists: `yande.re` publishes both `A` and `AAAA` records. On Wi-Fi, Android
 * hands the app a global IPv6 address, so the platform resolver returns AAAA entries
 * first and OkHttp happily dials them. On networks where the IPv6 route to the host is
 * dead (common on home routers that advertise a prefix without a working uplink), the
 * connection sits until `connectTimeout` and never falls back to the working IPv4 route
 * -- the app just reports a timeout.
 *
 * Sorting is used rather than filtering: a genuinely IPv6-only network still works,
 * because the IPv6 entries are kept, just tried last.
 */
object Ipv4FirstDns : Dns {

    override fun lookup(hostname: String): List<InetAddress> {
        val resolved: List<InetAddress> = try {
            Dns.SYSTEM.lookup(hostname)
        } catch (e: UnknownHostException) {
            throw e
        }
        if (resolved.size <= 1) return resolved

        // Stable sort: keeps the system's preference order within each address family.
        val sorted = resolved.sortedBy { preference(it) }
        if (sorted != resolved) {
            Log.d(
                TAG,
                "IPv4-first reorder for $hostname: " +
                    "${resolved.map { it.hostAddress }} -> ${sorted.map { it.hostAddress }}",
            )
        }
        return sorted
    }

    /** 0 = IPv4, 1 = IPv6, 2 = anything else. */
    private fun preference(address: InetAddress): Int = when (address) {
        is Inet4Address -> 0
        is Inet6Address -> 1
        else -> 2
    }

    private const val TAG = "Ipv4FirstDns"
}
