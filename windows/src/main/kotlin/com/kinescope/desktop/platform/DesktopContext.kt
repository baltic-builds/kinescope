package com.kinescope.desktop.platform

import android.content.Context
import android.content.SharedPreferences
import android.content.res.AssetManager
import android.content.res.Resources
import com.kinescope.app.R
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * The one [Context] of the desktop app: [filesDir] is the per-user data directory, [cacheDir] the per-user cache. Both default to
 * `%LOCALAPPDATA%\Kinescope` (data in `data`, scratch in `cache`) and can be redirected, which the tests do.
 */
class DesktopContext(
    override val filesDir: File = AppDirs.data,
    override val cacheDir: File = AppDirs.cache
) : Context() {
    private val stores = ConcurrentHashMap<String, FileSharedPreferences>()

    override val resources: Resources = Resources { id ->
        when (id) {
            R.array.strategy_flowers -> StringTable.array("strategy_flowers").toTypedArray()
            else -> emptyArray()
        }
    }
    override val assets: AssetManager = AssetManager()

    init {
        filesDir.mkdirs()
        cacheDir.mkdirs()
    }

    override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
        stores.getOrPut(name) { FileSharedPreferences(File(File(filesDir, "prefs"), "$name.json")) }
}

/** Where the desktop app keeps things. `LOCALAPPDATA` is set on Windows; elsewhere (tests, a Linux CI run) the user's home is used. */
object AppDirs {
    val root: File by lazy {
        val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
            ?: File(System.getProperty("user.home"), ".local/share").path
        File(base, "Kinescope").also { it.mkdirs() }
    }
    val data: File get() = File(root, "data").also { it.mkdirs() }
    val cache: File get() = File(root, "cache").also { it.mkdirs() }

    /** Tools the app downloads or updates at run time (yt-dlp, ffmpeg, the JavaScript runtime, the engine). */
    val tools: File get() = File(root, "tools").also { it.mkdirs() }
}
