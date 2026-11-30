package com.kinescope.desktop.core

import com.kinescope.desktop.platform.AppDirs
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Opens YouTube in a browser window whose traffic goes through the local bypass engine, and ONLY that window's: the browser gets
 * its own profile folder and the proxy is given on its command line (Chromium family) or in that profile's `user.js` (Firefox family),
 * so the rest of the system keeps its normal connection. This is the Windows counterpart of the phone's YouTube-only tunnel: nothing
 * to install, no driver, no administrator rights.
 *
 * Patch 80: every common browser is supported, not only Edge: Chromium family (Edge, Chrome, Brave, Opera, Yandex Browser, Vivaldi) and
 * Firefox family (Firefox, Zen). "Automatic" uses the system's default browser when it is one of them. A browser outside both families
 * (DuckDuckGo for Windows is a WebView2 app without a proxy switch) cannot be pointed at the engine from outside.
 */
object BrowserLauncher {
    enum class Kind(val key: String, val label: String, val chromium: Boolean) {
        EDGE("edge", "Microsoft Edge", true),
        CHROME("chrome", "Google Chrome", true),
        BRAVE("brave", "Brave", true),
        OPERA("opera", "Opera", true),
        YANDEX("yandex", "Yandex Browser", true),
        VIVALDI("vivaldi", "Vivaldi", true),
        FIREFOX("firefox", "Mozilla Firefox", false),
        ZEN("zen", "Zen Browser", false);

        val exeName: String
            get() = when (this) {
                EDGE -> "msedge.exe"
                CHROME -> "chrome.exe"
                BRAVE -> "brave.exe"
                OPERA -> "opera.exe"
                YANDEX -> "browser.exe"
                VIVALDI -> "vivaldi.exe"
                FIREFOX -> "firefox.exe"
                ZEN -> "zen.exe"
            }
    }

    const val URL = "https://www.youtube.com/"

    /** Used when "Automatic" finds no default browser it knows: the first installed of these. */
    private val fallbackOrder = listOf(Kind.EDGE, Kind.CHROME, Kind.BRAVE, Kind.FIREFOX, Kind.ZEN, Kind.YANDEX, Kind.OPERA, Kind.VIVALDI)

    private val roots: List<String> by lazy {
        listOfNotNull(System.getenv("ProgramFiles"), System.getenv("ProgramFiles(x86)"), System.getenv("LOCALAPPDATA"))
    }

    private fun candidates(kind: Kind): List<String> = when (kind) {
        Kind.EDGE -> listOf("Microsoft\\Edge\\Application\\msedge.exe")
        Kind.CHROME -> listOf("Google\\Chrome\\Application\\chrome.exe")
        Kind.BRAVE -> listOf("BraveSoftware\\Brave-Browser\\Application\\brave.exe")
        Kind.OPERA -> listOf("Programs\\Opera\\opera.exe", "Opera\\opera.exe", "Programs\\Opera GX\\opera.exe")
        Kind.YANDEX -> listOf("Yandex\\YandexBrowser\\Application\\browser.exe")
        Kind.VIVALDI -> listOf("Vivaldi\\Application\\vivaldi.exe")
        Kind.FIREFOX -> listOf("Mozilla Firefox\\firefox.exe")
        Kind.ZEN -> listOf("Zen Browser\\zen.exe")
    }

    /** The installed executable of [kind] in the usual folders, or null. */
    fun find(kind: Kind, exists: (File) -> Boolean = { it.isFile }, roots: List<String> = this.roots): File? =
        roots.flatMap { root -> candidates(kind).map { File(root, it) } }.firstOrNull(exists)

    /** The kind a Windows `ProgId` of the https handler stands for (`ChromeHTML`, `MSEdgeHTM`, `FirefoxURL-...`), or null. Pure, tested. */
    fun kindForProgId(progId: String?): Kind? {
        val id = progId?.trim().orEmpty()
        return when {
            id.isEmpty() -> null
            id.startsWith("ChromeHTML", true) -> Kind.CHROME
            id.startsWith("MSEdgeHTM", true) || id.startsWith("MSEdgeMHT", true) -> Kind.EDGE
            id.startsWith("BraveHTML", true) -> Kind.BRAVE
            id.startsWith("FirefoxURL", true) -> Kind.FIREFOX
            id.startsWith("Opera", true) -> Kind.OPERA
            id.startsWith("YandexHTML", true) -> Kind.YANDEX
            id.startsWith("VivaldiHTM", true) -> Kind.VIVALDI
            id.startsWith("Zen", true) -> Kind.ZEN
            else -> null
        }
    }

    /** The value of a `reg query` line `    Name    REG_SZ    value`, or null. Pure, tested. */
    fun parseRegValue(output: String?): String? {
        for (line in output.orEmpty().lineSequence()) {
            val match = Regex("""^\s*\S+(?:\s+\S+)*?\s+REG_(?:EXPAND_)?SZ\s+(.+?)\s*$""").find(line) ?: continue
            return match.groupValues[1].trim('"').ifEmpty { null }
        }
        return null
    }

    private fun reg(args: List<String>): String? = try {
        val process = ProcessBuilder(listOf("reg", "query") + args).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        if (process.waitFor(5, TimeUnit.SECONDS)) text else { process.destroyForcibly(); null }
    } catch (_: Exception) {
        null
    }

    /** The system's default browser when it is one of the supported ones (read from the registry; no administrator rights). */
    fun defaultKind(): Kind? = kindForProgId(
        parseRegValue(reg(listOf("HKCU\\Software\\Microsoft\\Windows\\Shell\\Associations\\UrlAssociations\\https\\UserChoice", "/v", "ProgId")))
    )

    /** `App Paths` of the executable in the registry (installers of every browser register it): a fallback for a non-standard folder. */
    private fun registeredPath(kind: Kind): File? {
        for (hive in listOf("HKCU", "HKLM")) {
            val value = parseRegValue(reg(listOf("$hive\\SOFTWARE\\Microsoft\\Windows\\CurrentVersion\\App Paths\\${kind.exeName}", "/ve")))
            if (value != null && File(value).isFile) return File(value)
        }
        return null
    }

    private fun locate(kind: Kind, exists: (File) -> Boolean, roots: List<String>, registry: Boolean): File? =
        find(kind, exists, roots) ?: if (registry) registeredPath(kind) else null

    /** Every supported browser that is installed, in the order Settings lists them. */
    fun installed(): List<Kind> = Kind.entries.filter { locate(it, { f -> f.isFile }, roots, registry = true) != null }

    /**
     * The browser to use for a setting value ("default" or a [Kind.key]). "default" is the system's default browser when supported and
     * installed, else the first installed of the fallback order. [defaultKind] is injected by the tests; [registry] turns the registry
     * lookups off for them.
     */
    fun resolve(
        setting: String,
        exists: (File) -> Boolean = { it.isFile },
        roots: List<String> = this.roots,
        defaultKind: () -> Kind? = { null },
        registry: Boolean = false
    ): Pair<Kind, File>? {
        val chosen = Kind.entries.firstOrNull { it.key == setting }
        val order = if (chosen != null) listOf(chosen) else listOfNotNull(defaultKind()) + fallbackOrder
        for (kind in order.distinct()) locate(kind, exists, roots, registry)?.let { return kind to it }
        return null
    }

    /** The command line for [kind] with the proxy on [port]. Pure, unit-tested. */
    fun command(kind: Kind, exe: File, port: Int, profileRoot: File = File(AppDirs.root, "browser")): List<String> =
        if (kind.chromium) listOf(
            exe.path,
            "--proxy-server=socks5://127.0.0.1:$port",
            "--user-data-dir=${File(profileRoot, kind.key).path}",
            "--no-first-run",
            "--no-default-browser-check",
            "--disable-quic",
            URL
        ) else listOf(exe.path, "-no-remote", "-profile", File(profileRoot, kind.key).path, URL)

    /** `user.js` for the Firefox-family profile: SOCKS5 on the port, with the name lookups going through the proxy too. */
    fun firefoxUserJs(port: Int): String = """
        user_pref("network.proxy.type", 1);
        user_pref("network.proxy.socks", "127.0.0.1");
        user_pref("network.proxy.socks_port", $port);
        user_pref("network.proxy.socks_version", 5);
        user_pref("network.proxy.socks_remote_dns", true);
        user_pref("network.proxy.no_proxies_on", "localhost, 127.0.0.1");
        user_pref("network.http.http3.enable", false);
        user_pref("browser.shell.checkDefaultBrowser", false);
    """.trimIndent() + "\n"

    /** Starts the browser; false when none is installed or it could not be launched. */
    fun launch(setting: String, port: Int): Boolean {
        val (kind, exe) = resolve(setting, defaultKind = ::defaultKind, registry = true) ?: return false
        val profile = File(File(AppDirs.root, "browser"), kind.key).also { it.mkdirs() }
        if (!kind.chromium) runCatching { File(profile, "user.js").writeText(firefoxUserJs(port)) }
        return runCatching { ProcessBuilder(command(kind, exe, port)).start(); true }.getOrDefault(false)
    }
}
