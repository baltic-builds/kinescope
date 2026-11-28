package com.kinescope.desktop.core

import com.kinescope.desktop.platform.AppDirs
import java.io.File

/**
 * Opens YouTube in a browser window whose traffic goes through the local bypass engine, and ONLY that window's: the browser gets
 * its own profile folder and the proxy is given on its command line (Chromium) or in that profile's `user.js` (Firefox), so the
 * rest of the system keeps its normal connection. This is the Windows counterpart of the phone's YouTube-only tunnel: nothing
 * to install, no driver, no administrator rights.
 */
object BrowserLauncher {
    enum class Kind(val key: String) { EDGE("edge"), CHROME("chrome"), FIREFOX("firefox") }

    const val URL = "https://www.youtube.com/"

    private val roots: List<String> by lazy {
        listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA"))
    }

    private fun candidates(kind: Kind): List<String> = when (kind) {
        Kind.EDGE -> listOf("Microsoft\\Edge\\Application\\msedge.exe")
        Kind.CHROME -> listOf("Google\\Chrome\\Application\\chrome.exe")
        Kind.FIREFOX -> listOf("Mozilla Firefox\\firefox.exe")
    }

    /** The installed executable of [kind], or null. */
    fun find(kind: Kind, exists: (File) -> Boolean = { it.isFile }, roots: List<String> = this.roots): File? =
        roots.flatMap { root -> candidates(kind).map { File(root, it) } }.firstOrNull(exists)

    /** The browser to use for a setting value ("default", "edge", "chrome", "firefox"): the first one installed, Edge first. */
    fun resolve(setting: String, exists: (File) -> Boolean = { it.isFile }, roots: List<String> = this.roots): Pair<Kind, File>? {
        val order = when (setting) {
            "edge" -> listOf(Kind.EDGE)
            "chrome" -> listOf(Kind.CHROME)
            "firefox" -> listOf(Kind.FIREFOX)
            else -> listOf(Kind.EDGE, Kind.CHROME, Kind.FIREFOX)
        }
        for (kind in order) find(kind, exists, roots)?.let { return kind to it }
        return null
    }

    /** The command line for [kind] with the proxy on [port]. Pure, unit-tested. */
    fun command(kind: Kind, exe: File, port: Int, profileRoot: File = File(AppDirs.root, "browser")): List<String> = when (kind) {
        Kind.EDGE, Kind.CHROME -> listOf(
            exe.path,
            "--proxy-server=socks5://127.0.0.1:$port",
            "--user-data-dir=${File(profileRoot, kind.key).path}",
            "--no-first-run",
            "--no-default-browser-check",
            URL
        )
        Kind.FIREFOX -> listOf(exe.path, "-no-remote", "-profile", File(profileRoot, kind.key).path, URL)
    }

    /** `user.js` for the Firefox profile: SOCKS5 on the port, with the name lookups going through the proxy too. */
    fun firefoxUserJs(port: Int): String = """
        user_pref("network.proxy.type", 1);
        user_pref("network.proxy.socks", "127.0.0.1");
        user_pref("network.proxy.socks_port", $port);
        user_pref("network.proxy.socks_version", 5);
        user_pref("network.proxy.socks_remote_dns", true);
        user_pref("network.proxy.no_proxies_on", "localhost, 127.0.0.1");
        user_pref("browser.shell.checkDefaultBrowser", false);
    """.trimIndent() + "\n"

    /** Starts the browser; false when none is installed or it could not be launched. */
    fun launch(setting: String, port: Int): Boolean {
        val (kind, exe) = resolve(setting) ?: return false
        val profile = File(File(AppDirs.root, "browser"), kind.key).also { it.mkdirs() }
        if (kind == Kind.FIREFOX) runCatching { File(profile, "user.js").writeText(firefoxUserJs(port)) }
        return runCatching { ProcessBuilder(command(kind, exe, port)).start(); true }.getOrDefault(false)
    }
}
