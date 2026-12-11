package com.kinescope.app

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 93: is the phone's own name lookup telling the truth (`DnsCompare`, `DnsFallback.publicAddresses`)? */
class DnsCompareTest {
    private fun ip(text: String) = InetAddress.getByName(text) as Inet4Address

    @Test
    fun addressesNoPublicServiceHasAreBogus() {
        listOf("0.0.0.0", "127.0.0.1", "10.1.2.3", "192.168.0.1", "172.16.5.5", "169.254.1.1", "100.64.0.1", "100.127.255.255", "224.0.0.1")
            .forEach { assertTrue(it, DnsCompare.isBogus(ip(it))) }
        listOf("8.8.8.8", "142.250.74.14", "100.63.0.1", "100.128.0.1").forEach { assertFalse(it, DnsCompare.isBogus(ip(it))) }
    }

    @Test
    fun theVerdictFollowsTheTwoAnswers() {
        val google = listOf(ip("142.250.74.14"))
        assertEquals(DnsVerdict.SAME, DnsCompare.classify(listOf(ip("142.250.74.14"), ip("1.2.3.4")), google))
        assertEquals(DnsVerdict.DIFFERENT, DnsCompare.classify(listOf(ip("142.250.1.1")), google))
        assertEquals(DnsVerdict.BOGUS, DnsCompare.classify(listOf(ip("10.0.0.1")), google))
        assertEquals(DnsVerdict.BOGUS, DnsCompare.classify(listOf(ip("127.0.0.1")), emptyList()))
        assertEquals(DnsVerdict.NO_SYSTEM, DnsCompare.classify(emptyList(), google))
        assertEquals(DnsVerdict.NO_PUBLIC, DnsCompare.classify(listOf(ip("142.250.74.14")), emptyList()))
    }

    @Test
    fun aPublicResolverIsAskedInOrderAndAFailureMovesOn() {
        val asked = mutableListOf<String>()
        val answer = DnsFallback.publicAddresses("www.youtube.com") { _, server, _ ->
            asked += server
            if (server == "1.1.1.1") throw IOException("timeout") else listOf(ip("142.250.74.14"))
        }
        assertEquals(listOf("1.1.1.1", "8.8.8.8"), asked)
        assertEquals(listOf(ip("142.250.74.14")), answer)
        assertEquals(emptyList<Inet4Address>(), DnsFallback.publicAddresses("x.example") { _, _, _ -> emptyList() })
    }
}
