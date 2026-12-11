package com.kinescope.app

import java.net.Inet4Address
import java.net.InetAddress

// Patch 93: is the phone's own name lookup telling the truth? Reported: strategies work on Wi-Fi and every one fails on mobile data, and
// changing the DNS was suggested. Nothing in the report says why they fail, so the next outage check writes ONE line comparing the
// system lookup with a public resolver (`dns-cmp`); nothing changes behaviour yet. If the lines show private or empty answers, the name
// lookup is the cause and the checks should connect by address (`DnsFallback`, patch 63); if they match, DNS is not the cause.

internal enum class DnsVerdict { SAME, DIFFERENT, BOGUS, NO_SYSTEM, NO_PUBLIC }

internal object DnsCompare {
    /** An address no public service has: unspecified, loopback, private, link-local, multicast or carrier-grade NAT (100.64.0.0/10). */
    fun isBogus(address: Inet4Address): Boolean {
        val b = address.address
        val second = b[1].toInt() and 0xFF
        val cgnat = (b[0].toInt() and 0xFF) == 100 && second in 64..127
        return address.isAnyLocalAddress || address.isLoopbackAddress || address.isSiteLocalAddress ||
            address.isLinkLocalAddress || address.isMulticastAddress || cgnat
    }

    /**
     * [system] is what the phone's resolver answered, [public] what a public resolver answered. DIFFERENT only means "no common address":
     * a CDN gives different addresses to different resolvers, so it is not proof of anything. BOGUS is.
     */
    fun classify(system: List<Inet4Address>, public: List<Inet4Address>): DnsVerdict = when {
        system.isEmpty() -> DnsVerdict.NO_SYSTEM
        system.any { isBogus(it) } -> DnsVerdict.BOGUS
        public.isEmpty() -> DnsVerdict.NO_PUBLIC
        system.any { it in public } -> DnsVerdict.SAME
        else -> DnsVerdict.DIFFERENT
    }

    /** One line for the log; blocking (a lookup and up to two UDP queries), call it from a background thread. */
    fun probe(host: String, cls: NetClass) {
        val system = try {
            InetAddress.getAllByName(host).filterIsInstance<Inet4Address>()
        } catch (e: Exception) {
            emptyList()
        }
        val public = DnsFallback.publicAddresses(host)
        val verdict = classify(system, public)
        AppLog.i("DnsCompare", "dns-cmp net=${cls.key} host=$host verdict=$verdict sys=${format(system)} pub=${format(public)}")
    }

    private fun format(list: List<Inet4Address>): String = if (list.isEmpty()) "-" else list.take(3).joinToString(",") { it.hostAddress.orEmpty() }
}
