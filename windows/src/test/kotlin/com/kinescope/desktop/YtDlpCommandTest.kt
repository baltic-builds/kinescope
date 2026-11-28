package com.kinescope.desktop

import com.kinescope.desktop.core.RunSpec
import com.kinescope.desktop.core.YtDlpRunner
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YtDlpCommandTest {
    private fun spec(extra: RunSpec.() -> RunSpec = { this }) =
        RunSpec(url = "https://youtu.be/x", workspace = File("ws"), qualityArgs = listOf("-f", "best")).extra()

    @Test
    fun commandHasTheCoreOptionsAndTheLinkLast() {
        val qjs = File.createTempFile("qjs", ".exe")
        val cmd = YtDlpRunner.buildCommand(spec(), File("yt-dlp.exe"), qjs, File("tools"))
        assertEquals("yt-dlp.exe", cmd.first())
        assertEquals("https://youtu.be/x", cmd.last())
        assertTrue(cmd.containsAll(listOf("--newline", "--no-playlist", "--continue", "--ffmpeg-location")))
        assertTrue(cmd.zipWithNext().contains("--js-runtimes" to "quickjs:${qjs.path}"))
        assertFalse(cmd.contains("--proxy"))
    }

    @Test
    fun proxyAndProfileOptionsAreAdded() {
        val cmd = YtDlpRunner.buildCommand(
            spec { copy(proxyPort = 4242, extractorArgs = "youtube:player_client=web_safari", forceIpv4 = true, cookiesBrowser = "firefox") },
            File("yt-dlp.exe"), File("missing-qjs"), File("tools")
        )
        assertTrue(cmd.zipWithNext().contains("--proxy" to "socks5h://127.0.0.1:4242"))
        assertTrue(cmd.zipWithNext().contains("--extractor-args" to "youtube:player_client=web_safari"))
        assertTrue(cmd.contains("--force-ipv4"))
        assertTrue(cmd.zipWithNext().contains("--cookies-from-browser" to "firefox"))
        assertFalse("no js runtime option when qjs is absent", cmd.contains("--js-runtimes"))
    }

    @Test
    fun cookiesAreLeftOutWhenTheProfileSaysSo() {
        val cmd = YtDlpRunner.buildCommand(spec { copy(cookiesBrowser = "edge", useCookies = false) }, File("y"), File("q"), File("t"))
        assertFalse(cmd.contains("--cookies-from-browser"))
    }

}
