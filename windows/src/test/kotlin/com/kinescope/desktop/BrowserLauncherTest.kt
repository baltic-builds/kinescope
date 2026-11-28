package com.kinescope.desktop

import com.kinescope.desktop.core.BrowserLauncher
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserLauncherTest {
    @Test
    fun chromiumGetsAProxyAndItsOwnProfile() {
        val cmd = BrowserLauncher.command(BrowserLauncher.Kind.EDGE, File("msedge.exe"), 5555, File("prof"))
        assertTrue(cmd.contains("--proxy-server=socks5://127.0.0.1:5555"))
        assertTrue(cmd.any { it.startsWith("--user-data-dir=") && it.contains("edge") })
        assertEquals(BrowserLauncher.URL, cmd.last())
    }

    @Test
    fun firefoxProfileRoutesDnsThroughTheProxy() {
        val js = BrowserLauncher.firefoxUserJs(5555)
        assertTrue(js.contains("\"network.proxy.socks_port\", 5555"))
        assertTrue(js.contains("socks_remote_dns\", true"))
    }

    @Test
    fun browserChoiceFollowsTheSettingAndWhatIsInstalled() {
        assertNull(BrowserLauncher.resolve("chrome", { false }, listOf("C:\\p")))
        val onlyChrome = BrowserLauncher.resolve("default", { it.path.endsWith("chrome.exe") }, listOf("C:\\p"))
        assertEquals(BrowserLauncher.Kind.CHROME, onlyChrome?.first)
        assertNull(BrowserLauncher.resolve("edge", { it.path.endsWith("chrome.exe") }, listOf("C:\\p")))
    }

}
