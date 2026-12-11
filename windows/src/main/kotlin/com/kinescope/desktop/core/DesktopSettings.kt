package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.DownloadJobStore
import com.kinescope.app.QualityId
import com.kinescope.desktop.platform.StringTable
import java.io.File

/** The desktop app's own preferences (one JSON-backed store). The strategy, ledger and router state live in the shared stores. */
object DesktopSettings {
    private const val FILE = "settings"
    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun quality(context: Context): QualityId =
        QualityId.fromPersisted(prefs(context).getString("quality", null)) ?: QualityId.VIDEO_1080

    fun setQuality(context: Context, id: QualityId) = prefs(context).edit().putString("quality", id.persistedValue).apply()

    /** The folder finished downloads are moved to. Default: `Videos\Kinescope` in the user's profile. */
    fun downloadDir(context: Context): File {
        val saved = prefs(context).getString("download_dir", null)?.takeIf { it.isNotBlank() }
        return File(saved ?: File(File(System.getProperty("user.home"), "Videos"), DownloadJobStore.DEFAULT_SUBFOLDER).path)
    }

    fun setDownloadDir(context: Context, dir: File) = prefs(context).edit().putString("download_dir", dir.path).apply()

    /** "auto", "en" or "ru". */
    fun language(context: Context): String = prefs(context).getString("language", "auto") ?: "auto"

    fun setLanguage(context: Context, value: String) {
        prefs(context).edit().putString("language", value).apply()
        applyLanguage(context)
    }

    fun applyLanguage(context: Context) {
        val value = language(context)
        StringTable.language = when (value) {
            "en", "ru" -> value
            else -> if (java.util.Locale.getDefault().language == "ru") "ru" else "en"
        }
    }

    /** Use the bypass for downloads. On by default, as on the phone. */
    fun bypassForDownloads(context: Context): Boolean = prefs(context).getBoolean("bypass_downloads", true)
    fun setBypassForDownloads(context: Context, on: Boolean) = prefs(context).edit().putBoolean("bypass_downloads", on).apply()

    /** Keep running in the tray when the window is closed. */
    fun closeToTray(context: Context): Boolean = prefs(context).getBoolean("close_to_tray", true)
    fun setCloseToTray(context: Context, on: Boolean) = prefs(context).edit().putBoolean("close_to_tray", on).apply()

    /** Patch 80: open a browser window when "Watch YouTube" is pressed. Off by default: the person watches in their own browser. */
    fun watchOpenBrowser(context: Context): Boolean = prefs(context).getBoolean("watch_open_browser", false)
    fun setWatchOpenBrowser(context: Context, on: Boolean) = prefs(context).edit().putBoolean("watch_open_browser", on).apply()

    /** Which browser the window opens: "default" (the system's default browser when supported) or a `BrowserLauncher.Kind.key`. */
    fun watchBrowser(context: Context): String = prefs(context).getString("watch_browser", "default") ?: "default"
    fun setWatchBrowser(context: Context, value: String) = prefs(context).edit().putString("watch_browser", value).apply()

    /** Browser whose cookies yt-dlp may read (age-restricted and login-only videos); empty = none. */
    fun cookiesBrowser(context: Context): String = prefs(context).getString("cookies_browser", "") ?: ""
    fun setCookiesBrowser(context: Context, value: String) = prefs(context).edit().putString("cookies_browser", value).apply()

    /** An exported cookies.txt (Netscape format), or empty. */
    fun cookiesFile(context: Context): String = prefs(context).getString("cookies_file", "") ?: ""
    fun setCookiesFile(context: Context, path: String) = prefs(context).edit().putString("cookies_file", path).apply()

    /** Patch 81: the interface zoom in percent: 70..130 in steps of 10 (a stored value is rounded into that range); 100 by default. */
    /** Patch 94: Settings -> Application -> Simple graphics (fewer effects, plain drawing); read once at start (`GraphicsMode`). */
    fun simpleGraphics(context: Context): Boolean = prefs(context).getBoolean("simple_graphics", false)
    fun setSimpleGraphics(context: Context, on: Boolean) = prefs(context).edit().putBoolean("simple_graphics", on).apply()

    fun zoomPercent(context: Context): Int = clampZoom(prefs(context).getInt("zoom_percent", 100))
    fun setZoomPercent(context: Context, percent: Int) = prefs(context).edit().putInt("zoom_percent", clampZoom(percent)).apply()
    fun clampZoom(percent: Int): Int = (Math.round(percent / 10.0).toInt() * 10).coerceIn(70, 130)

    fun lastToolsUpdate(context: Context): Long = prefs(context).getLong("tools_updated_at", 0L)
    fun setLastToolsUpdate(context: Context, at: Long) = prefs(context).edit().putLong("tools_updated_at", at).apply()
}
