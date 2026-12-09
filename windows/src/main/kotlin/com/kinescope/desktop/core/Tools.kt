package com.kinescope.desktop.core

import com.kinescope.app.AppLog
import com.kinescope.desktop.platform.AppDirs
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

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

    private val seeded = CountDownLatch(1)
    @Volatile private var started = false
    private val seedingMutable = MutableStateFlow(false)

    /** Patch 87: true while the bundled programs are being copied (the first start copies about 200 MB); Home says so. */
    val seeding: StateFlow<Boolean> = seedingMutable

    /**
     * Patch 87: [seed] off the interface thread. The first start copies ffmpeg and the other programs, which on a PC with a real-time
     * virus scanner can take a minute; done before the window opened, that looked like an app that does not start. Everything that
     * needs a program ([missing], the engine file) waits for it with [awaitReady].
     */
    fun seedInBackground(appVersion: String) {
        started = true
        seedingMutable.value = true
        Thread({
            try {
                seed(appVersion)
            } catch (e: Throwable) {
                AppLog.e("Tools", "Seeding the tools failed", e)
            } finally {
                seedingMutable.value = false
                seeded.countDown()
            }
        }, "tools-seed").apply { isDaemon = true }.start()
    }

    /** Waits for [seedInBackground] to finish; true at once when none was started. False when [timeoutMs] passed first. */
    fun awaitReady(timeoutMs: Long = 180_000L): Boolean = !started || seeded.await(timeoutMs, TimeUnit.MILLISECONDS)

    /** Copy needed? A missing file, a different size, or (for the small programs) different bytes. Big files are compared by size only. */
    internal fun needsCopy(source: File, target: File): Boolean {
        if (!target.isFile) return true
        if (target.length() != source.length()) return true
        if (source.length() > SMALL_FILE_BYTES) return false
        return sha256(source) != sha256(target)
    }

    private const val SMALL_FILE_BYTES = 8L * 1024 * 1024

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Copies the bundled programs into the tools folder. yt-dlp.exe is copied only when missing, so a newer one it fetched itself is
     * never replaced by the older bundled one; everything else is refreshed when the app version changed and the copy differs (patch 87:
     * a file that is already the same is left alone, and a copy is written under a temporary name first so a half-written program is
     * never started).
     */
    fun seed(appVersion: String) {
        val from = bundledDir() ?: return
        val to = AppDirs.tools
        val marker = File(to, MARKER)
        val current = marker.takeIf { it.exists() }?.readText()?.trim()
        val refresh = current != appVersion
        // The small programs first (the engine and the JavaScript runtime are what Home needs), the big ones after.
        val files = from.listFiles()?.filter { it.isFile }?.sortedBy { it.length() }.orEmpty()
        for (source in files) {
            val target = File(to, source.name)
            val isEngineFile = source.name in ownFiles || source.extension.equals("dll", true)
            val wanted = !target.exists() || (refresh && (isEngineFile || source.name != "yt-dlp.exe") && needsCopy(source, target))
            if (!wanted) continue
            val part = File(to, source.name + ".part")
            runCatching {
                source.copyTo(part, overwrite = true)
                Files.move(part.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }.onFailure {
                runCatching { part.delete() }
                AppLog.e("Tools", "Could not copy ${source.name}", it)
            }
        }
        runCatching { marker.writeText(appVersion) }
    }

    /** What is missing, by name (empty when the app can download and bypass). */
    fun missing(): List<String> {
        awaitReady()
        return listOf(ytDlp(), qjs(), File(AppDirs.tools, "ffmpeg.exe")).filterNot { it.isFile }.map { it.name }
    }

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
