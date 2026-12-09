package com.kinescope.desktop.core

import com.kinescope.app.DpiEngine
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference

/** What one yt-dlp run needs besides the link. */
data class RunSpec(
    val url: String,
    val workspace: File,
    val qualityArgs: List<String>,
    val proxyPort: Int? = null,
    val extractorArgs: String? = null,
    val forceIpv4: Boolean = false,
    val cookiesFile: String = "",
    val cookiesBrowser: String = "",
    val useCookies: Boolean = true,
    val playlistFirstOnly: Boolean = false
)

/** The result of a run: the exit code and the last output lines (the classifier reads them for the failure kind). */
class RunResult(val exitCode: Int, val tail: String, val cancelled: Boolean)

/**
 * Runs `yt-dlp.exe` as a child process and streams its output line by line. Extraction stays entirely inside yt-dlp (nothing here
 * knows how YouTube works): this class only builds the same option set the phone app uses and reads the progress lines.
 */
class YtDlpRunner {
    private val current = AtomicReference<Process?>(null)
    @Volatile private var cancelled = false

    /** Kills the running process (pause and stop both end this way; the caller decides what the job becomes). */
    fun cancel() {
        cancelled = true
        current.get()?.let { runCatching { it.destroy() } }
        current.get()?.let { runCatching { it.destroyForcibly() } }
    }

    fun run(spec: RunSpec, onLine: (String) -> Unit): RunResult {
        spec.workspace.mkdirs()
        val command = buildCommand(spec)
        val process = try {
            ProcessBuilder(command).directory(spec.workspace).redirectErrorStream(true).also {
                it.environment()["PYTHONIOENCODING"] = "utf-8"
            }.start()
        } catch (e: IOException) {
            return RunResult(-1, "The download tool could not start: ${e.message}", false)
        }
        current.set(process)
        if (cancelled) process.destroyForcibly()
        val tail = ArrayDeque<String>()
        try {
            process.inputStream.bufferedReader(Charsets.UTF_8).forEachLine { line ->
                synchronized(tail) {
                    tail.addLast(line.take(300))
                    while (tail.size > 14) tail.removeFirst()
                }
                onLine(line)
            }
        } catch (_: IOException) {
            // Killed while reading.
        }
        val code = runCatching { process.waitFor() }.getOrDefault(-1)
        current.set(null)
        return RunResult(code, synchronized(tail) { tail.joinToString("\n") }, cancelled)
    }

    companion object {
        /** The full command line. Pure, so the tests can check it. */
        fun buildCommand(spec: RunSpec, ytDlp: File = Tools.ytDlp(), qjs: File = Tools.qjs(), ffmpegDir: File = Tools.ffmpegDir()): List<String> {
            val args = mutableListOf(ytDlp.path)
            args += listOf("--newline", "--no-colors", "--no-playlist", "--continue")
            args += listOf("-o", "%(title).120B [%(id)s].%(ext)s")
            args += listOf("--retries", "5", "--fragment-retries", "5", "--extractor-retries", "3")
            args += listOf("--socket-timeout", "15", "--retry-sleep", "http:exp=1:8", "--sleep-requests", "0.75")
            args += listOf("--ffmpeg-location", ffmpegDir.path)
            // YouTube needs an external JavaScript runtime for its player challenges; the standalone yt-dlp.exe has none built in.
            if (qjs.isFile) args += listOf("--js-runtimes", "quickjs:${qjs.path}")
            if (spec.playlistFirstOnly) args += listOf("--playlist-items", "1")
            if (spec.useCookies) {
                when {
                    spec.cookiesFile.isNotBlank() && File(spec.cookiesFile).isFile -> args += listOf("--cookies", spec.cookiesFile)
                    spec.cookiesBrowser.isNotBlank() -> args += listOf("--cookies-from-browser", spec.cookiesBrowser)
                }
            }
            spec.extractorArgs?.let { args += listOf("--extractor-args", it) }
            if (spec.forceIpv4) args += "--force-ipv4"
            spec.proxyPort?.let { args += listOf("--proxy", "socks5h://${DpiEngine.HOST}:$it") }
            args += spec.qualityArgs
            args += spec.url
            return args
        }
    }
}
