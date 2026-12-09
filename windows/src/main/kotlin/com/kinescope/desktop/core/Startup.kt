package com.kinescope.desktop.core

import com.kinescope.desktop.platform.AppDirs
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Patch 87: the first launches on Windows 10 ended with no window and no message at all (the launcher has no console, and nothing
 * caught what went wrong before the first window). Everything here exists so that a launch can never be silent again:
 *  - [StartupLog] keeps `startup.log` (what the launch did, step by step) and `crash.log` (every uncaught error) in
 *    `%LOCALAPPDATA%\Kinescope`, next to the data folder;
 *  - [CrashGuard] turns an uncaught error into a window with the path of that file;
 *  - [InstanceSignal] lets a second launch ask the running copy to show its window, and tells the person when the running copy does not
 *    answer, instead of exiting without a word.
 * The only texts outside `strings.xml` are the two dialogs below: the string table may not be loaded yet when they are needed.
 */
object StartupLog {
    private const val MAX_BYTES = 256 * 1024
    private val lock = Any()

    fun file(dir: File = AppDirs.root): File = File(dir, "startup.log")
    fun crashFile(dir: File = AppDirs.root): File = File(dir, "crash.log")

    /** Starts a new launch: the old log is kept only while it is small, so the file never grows without bound. */
    fun begin(dir: File = AppDirs.root) {
        runCatching {
            synchronized(lock) {
                val log = file(dir)
                if (log.isFile && log.length() > MAX_BYTES) log.delete()
                val crash = crashFile(dir)
                if (crash.isFile && crash.length() > MAX_BYTES) crash.delete()
            }
        }
    }

    fun note(message: String, dir: File = AppDirs.root, now: Long = System.currentTimeMillis()) {
        runCatching {
            synchronized(lock) {
                file(dir).appendText("${stamp(now)} ${message.take(500)}\n")
            }
        }
    }

    /** Appends [text] to `crash.log`; the file, or null when even that could not be written. */
    fun writeCrash(text: String, dir: File = AppDirs.root): File? = runCatching {
        synchronized(lock) {
            crashFile(dir).also { it.appendText(text) }
        }
    }.getOrNull()

    private fun stamp(now: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date(now))
}

/** The text of one `crash.log` entry. Pure, unit-tested: it names the build, the system and the Java the error happened on. */
fun formatCrash(version: String, where: String, error: Throwable, now: Long): String {
    val utc = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(now))
    val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString().take(12_000)
    return buildString {
        append("=== ").append(utc).append(" kinescope=").append(version).append(" thread=").append(where).append('\n')
        append("os=").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
        append(' ').append(System.getProperty("os.arch")).append(" java=").append(System.getProperty("java.version"))
        append(" vendor=").append(System.getProperty("java.vendor")).append('\n')
        append(trace.trimEnd()).append("\n\n")
    }
}

object CrashGuard {
    private val shown = AtomicBoolean(false)

    /** Every uncaught error of every thread goes to `crash.log`; a fatal one also gets a window. */
    fun install(version: String) {
        Thread.setDefaultUncaughtExceptionHandler { thread, error -> report(version, thread.name, error) }
    }

    /** True for the errors that leave the app unusable: anything on the main or the interface thread, and every `Error` (a missing native library, no memory). */
    fun isFatal(threadName: String, error: Throwable): Boolean =
        error is Error || threadName == "main" || threadName.startsWith("AWT-EventQueue")

    fun report(version: String, where: String, error: Throwable, dir: File = AppDirs.root, showWindow: Boolean = true): File? {
        val file = StartupLog.writeCrash(formatCrash(version, where, error, System.currentTimeMillis()), dir)
        StartupLog.note("uncaught error in $where: ${error.javaClass.simpleName}: ${error.message?.take(200)}", dir)
        if (showWindow && isFatal(where, error) && shown.compareAndSet(false, true)) {
            message(crashText(file), error = true, wait = false)
        }
        return file
    }

    /** A launch that cannot continue: reports, shows the window and waits for it to be closed. */
    fun fatal(version: String, where: String, error: Throwable) {
        val file = report(version, where, error, showWindow = false)
        shown.set(true)
        message(crashText(file), error = true, wait = true)
    }

    private fun russian(): Boolean = Locale.getDefault().language == "ru"

    fun crashText(file: File?): String {
        val path = file?.path ?: "%LOCALAPPDATA%\\Kinescope\\crash.log"
        return if (russian()) "Kinescope столкнулся с ошибкой.\nПодробности сохранены в файле:\n$path\nОтправьте этот файл, когда будете сообщать о проблеме."
        else "Kinescope ran into an error.\nThe details were saved to:\n$path\nSend that file when you report the problem."
    }

    fun alreadyRunningText(): String =
        if (russian()) "Kinescope уже запущен, но не отвечает.\nЗакройте процесс «Kinescope» в диспетчере задач и запустите программу снова."
        else "Kinescope is already running but does not answer.\nEnd the \"Kinescope\" process in Task Manager and start the app again."

    /** A plain message window; nothing happens when the PC has no display. */
    fun message(text: String, error: Boolean, wait: Boolean) {
        if (java.awt.GraphicsEnvironment.isHeadless()) return
        val show = Runnable {
            runCatching {
                javax.swing.JOptionPane.showMessageDialog(
                    null, text, "Kinescope",
                    if (error) javax.swing.JOptionPane.ERROR_MESSAGE else javax.swing.JOptionPane.INFORMATION_MESSAGE
                )
            }
        }
        val thread = Thread(show, "message-window")
        thread.start()
        if (wait) runCatching { thread.join() }
    }
}

/** A second launch asks the running copy to come to the front through a file in the data folder (no sockets, no firewall prompt). */
object InstanceSignal {
    private fun request(dir: File) = File(dir, "show.request")

    /** Asks and waits up to [timeoutMs] for the running copy to take the request; false when it did not answer. */
    fun ask(
        dir: File = AppDirs.root,
        timeoutMs: Long = 3_000L,
        pollMs: Long = 100L,
        sleep: (Long) -> Unit = { Thread.sleep(it) }
    ): Boolean {
        val file = request(dir)
        val wrote = runCatching { file.writeText(System.currentTimeMillis().toString()) }.isSuccess
        if (!wrote) return false
        var waited = 0L
        while (waited < timeoutMs) {
            sleep(pollMs)
            waited += pollMs
            if (!file.exists()) return true
        }
        runCatching { file.delete() }
        return false
    }

    /** The running copy: true once when a second launch asked (the request is consumed). */
    fun take(dir: File = AppDirs.root): Boolean {
        val file = request(dir)
        return file.isFile && runCatching { file.delete() }.getOrDefault(false)
    }
}
