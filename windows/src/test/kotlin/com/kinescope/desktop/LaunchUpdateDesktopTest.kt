package com.kinescope.desktop

import com.kinescope.app.LaunchUpdatePolicy
import com.kinescope.app.UpdateReason
import com.kinescope.desktop.core.DesktopLaunchUpdate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Patch 79: the Windows side of the phone's update rule. */
class LaunchUpdateDesktopTest {
    private val netsh = """
        There is 1 interface on the system:

            Name                   : Wi-Fi
            State                  : connected
            SSID                   : Hotel Guest 5G
            BSSID                  : aa:bb:cc:dd:ee:ff
            Network type           : Infrastructure
    """.trimIndent()

    @Test
    fun theSsidLineIsReadAndTheBssidLineIsNot() {
        assertEquals("Hotel Guest 5G", DesktopLaunchUpdate.parseSsid(netsh))
    }

    @Test
    fun noWifiOrNoOutputGivesNoName() {
        assertNull(DesktopLaunchUpdate.parseSsid(null))
        assertNull(DesktopLaunchUpdate.parseSsid("The Wireless AutoConfig Service (wlansvc) is not running."))
        assertNull(DesktopLaunchUpdate.parseSsid("    BSSID                  : aa:bb"))
    }

    @Test
    fun theFirstLaunchAndANewNetworkUpdateAKnownOneDoesNot() {
        assertEquals(UpdateReason.FIRST_LAUNCH, LaunchUpdatePolicy.decide(emptyList(), "net1", 0L, 1_000L))
        assertEquals(UpdateReason.NEW_NETWORK, LaunchUpdatePolicy.decide(listOf("net1"), "net2", 0L, 1_000L))
        assertEquals(UpdateReason.NONE, LaunchUpdatePolicy.decide(listOf("net1"), "net1", 0L, 1_000L))
    }
}
