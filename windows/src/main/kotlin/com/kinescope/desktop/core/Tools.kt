package com.kinescope.desktop.core

import com.kinescope.app.AppLog
import com.kinescope.desktop.platform.AppDirs
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The external programs the app runs, all in one per-user folder ([AppDirs.tools]) so they can be updated without admin rights
 * (the installation folder is read-only): `yt-dlp.exe`, `ffmpeg.exe` + `ffprobe.exe` (+ their DLLs), `qjs.exe` (the JavaScript runtime
 * yt-dlp needs for YouTube) and `ciadpi.exe` (the bypass engine). The installer carries a copy of each; [seed] puts them in place.
 */
object Tools {
    private const val MARKER = "seed.version"
    private val ownFiles = setOf("ciadpi.exe", "qjs.exe", "ffmpeg.exe", "ffprobe.exe")

    fun ytDlp(): File = File(AppDirs.tools, "yt-dlp.exe")
    fun qjs(): File = File(AppDirs.tools, "qjs.exe")
    fun ffmpegDir(): File = AppDirs.tools

    /** The folder the installer put the bundled copies in (`compose.application.resources.dir`), or null when run from sources. */
    fun bundledDir(): File? = System.getProperty("compose.application.resources.dir")?.let(::File)?.takeIf { it.isDirectory }

    /**
     * Copies the bundled programs into the tools folder. yt-dlp.exe is copied only when missing, so a newer one it fetched itself is
     * never replaced by the older bundled one; everything else is refreshed when the app version changed.
     */
    fun seed(appVersion: String) {
        val from = bundledDir() ?: return
        val to = AppDirs.tools
        val marker = File(to, MARKER)
        val current = marker.takeIf { it.exists() }?.readText()?.trim()
        val refresh = current != appVersion
        from.listFiles()?.filter { it.isFile }?.forEach { source ->
            val target = File(to, source.name)
            val isEngineFile = source.name in ownFiles || source.extension.equals("dll", true)
            val wanted = !target.exists() || (refresh && (isEngineFile || source.name != "yt-dlp.exe"))
            if (wanted) {
                runCatching { source.copyTo(target, overwrite = true) }
                    .onFailure { AppLog.e("Tools", "Could not copy ${source.name}", it) }
            }
        }
        runCatching { marker.writeText(appVersion) }
    }

    /** What is missing, by name (empty when the app can download and bypass). */
    fun missing(): List<String> =
        listOf(ytDlp(), qjs(), File(AppDirs.tools, "ffmpeg.exe")).filterNot { it.isFile }.map { it.name }

    /** `yt-dlp --version`, or null when it cannot run. */
    fun ytDlpVersion(): String? = runOnce(listOf(ytDlp().path, "--version"), 20)?.lines()?.firstOrNull()?.trim()

    /** Updates yt-dlp in place to the nightly channel (extractor fixes land there first); the output's last line, or null on failure. */
    fun updateYtDlp(): String? {
        val out = runOnce(listOf(ytDlp().path, "--update-to", "nightly"), 120)
        AppLog.i("Tools", "yt-dlp update: ${out?.lines()?.lastOrNull { it.isNotBlank() }?.take(160)}")
        return out?.lines()?.lastOrNull { it.isNotBlank() }
    }

    private fun runOnce(command: List<String>, timeoutSeconds: Long): String? = try {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            null
        } else text
    } catch (_: Exception) {
        null
    }
}
