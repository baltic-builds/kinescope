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

    @Test
    fun everySupportedBrowserGetsTheRightKindOfCommand() {
        for (kind in BrowserLauncher.Kind.entries) {
            val cmd = BrowserLauncher.command(kind, File(kind.exeName), 6000, File("prof"))
            if (kind.chromium) assertTrue(kind.key, cmd.contains("--proxy-server=socks5://127.0.0.1:6000")) else assertTrue(kind.key, cmd.contains("-no-remote"))
            assertTrue(kind.key, cmd.any { it.contains("prof") && it.contains(kind.key) })
        }
    }

    @Test
    fun theDefaultBrowserIsTheSystemsWhenInstalledElseTheFirstInstalled() {
        val installed = { f: File -> f.path.endsWith("brave.exe") || f.path.endsWith("chrome.exe") }
        assertEquals(BrowserLauncher.Kind.BRAVE, BrowserLauncher.resolve("default", installed, listOf("C:\\p"), { BrowserLauncher.Kind.BRAVE })?.first)
        // the default browser is not installed in a known folder: fall back
        assertEquals(BrowserLauncher.Kind.CHROME, BrowserLauncher.resolve("default", installed, listOf("C:\\p"), { BrowserLauncher.Kind.OPERA })?.first)
        assertEquals(BrowserLauncher.Kind.BRAVE, BrowserLauncher.resolve("brave", installed, listOf("C:\\p"))?.first)
        assertNull(BrowserLauncher.resolve("opera", installed, listOf("C:\\p")))
    }

    @Test
    fun progIdsMapToBrowsers() {
        assertEquals(BrowserLauncher.Kind.CHROME, BrowserLauncher.kindForProgId("ChromeHTML"))
        assertEquals(BrowserLauncher.Kind.EDGE, BrowserLauncher.kindForProgId("MSEdgeHTM"))
        assertEquals(BrowserLauncher.Kind.FIREFOX, BrowserLauncher.kindForProgId("FirefoxURL-308046B0AF4A39CB"))
        assertEquals(BrowserLauncher.Kind.YANDEX, BrowserLauncher.kindForProgId("YandexHTML.ABC123"))
        assertEquals(BrowserLauncher.Kind.OPERA, BrowserLauncher.kindForProgId("OperaStable"))
        assertEquals(BrowserLauncher.Kind.BRAVE, BrowserLauncher.kindForProgId("BraveHTML"))
        assertNull(BrowserLauncher.kindForProgId("AppX1234567"))
        assertNull(BrowserLauncher.kindForProgId(null))
    }

    @Test
    fun aRegQueryLineIsParsed() {
        val out = "\r\nHKEY_CURRENT_USER\\Software\\X\\UserChoice\r\n    ProgId    REG_SZ    ChromeHTML\r\n"
        assertEquals("ChromeHTML", BrowserLauncher.parseRegValue(out))
        assertEquals("C:\\Program Files\\Brave\\brave.exe", BrowserLauncher.parseRegValue("    (Default)    REG_SZ    C:\\Program Files\\Brave\\brave.exe"))
        assertNull(BrowserLauncher.parseRegValue("ERROR: The system was unable to find the specified registry key or value."))
    }
}
