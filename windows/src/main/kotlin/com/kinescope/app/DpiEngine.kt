package com.kinescope.app

import android.content.Context
import com.kinescope.desktop.platform.EngineBinary
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** A running bypass engine: a local SOCKS5 proxy on [port] that stays up until [close]. */
interface BypassSession : AutoCloseable {
    val port: Int
}

/**
 * Windows build of the engine host. Same public API and the same two gates as the Android `DpiEngine` (one regular engine at a time
 * for downloads and strategy tests, one long-lived engine for the YouTube browser route), so every shared caller (DpiBypass,
 * DpiSearch, the router) behaves the same. The difference is only the mechanism: the Android build loads ByeDPI into a service
 * process through JNI; here the engine is `ciadpi.exe`, started as a child process listening on a free 127.0.0.1 port, which is
 * its own OS process anyway, so no process-global state can leak between runs.
 *
 * It needs no administrator rights and no driver: ByeDPI on Windows works through Winsock only.
 */
class DpiEngineSession internal constructor(
    private val process: Process,
    private val output: EngineOutput,
    private val gate: Semaphore,
    override val port: Int
) : BypassSession {
    private val closed = AtomicBoolean(false)

    val isAlive: Boolean get() = !closed.get() && process.isAlive

    /** The last lines the engine printed (for the log when it dies by itself). */
    fun tail(): String = output.tail()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        try {
            DpiEngine.stopProcess(process, port)
        } finally {
            DpiEngine.forget(this)
            gate.release()
        }
    }
}

/** Keeps the last few lines of an engine's output; the engine writes errors there and nowhere else. */
internal class EngineOutput(process: Process) {
    private val lines = ArrayDeque<String>()

    init {
        Thread({
            try {
                process.inputStream.bufferedReader().forEachLine { line ->
                    synchronized(lines) {
                        lines.addLast(line.take(200))
                        while (lines.size > 12) lines.removeFirst()
                    }
                }
            } catch (_: IOException) {
                // The pipe closes when the process ends.
            }
        }, "engine-output").apply { isDaemon = true }.start()
    }

    fun tail(): String = synchronized(lines) { lines.joinToString(" | ") }
}

object DpiEngine {
    const val HOST = "127.0.0.1"

    private const val READY_TIMEOUT_MS = 6_000L
    private const val START_ATTEMPTS = 2
    private const val VPN_START_ATTEMPTS = 3
    private const val POLL_INTERVAL_MS = 80L
    private const val PORT_CLOSE_WAIT_MS = 2_000L
    private const val SETTLE_MS = 100L
    private const val VPN_GATE_WAIT_MS = 3_000L

    private val regularGate = Semaphore(1, true)
    private val vpnGate = Semaphore(1, true)
    private val vpnHolder = AtomicReference<DpiEngineSession?>(null)
    private val live = java.util.concurrent.ConcurrentHashMap.newKeySet<Process>()

    init {
        // A closed window must never leave engines behind.
        Runtime.getRuntime().addShutdownHook(Thread { stopAll() })
    }

    /** Closes the session that holds the tunnel gate when nobody owns it any more (a stop raced a start). */
    fun reclaimVpn() {
        vpnHolder.getAndSet(null)?.close()
    }

    internal fun forget(session: DpiEngineSession) {
        vpnHolder.compareAndSet(session, null)
    }

    fun start(
        context: Context,
        strategyArgs: List<String>,
        readyTimeoutMs: Long = READY_TIMEOUT_MS,
        ipv4Only: Boolean? = null
    ): DpiEngineSession? = startIsolated(context, strategyArgs, readyTimeoutMs, regularGate, ipv4Only, "reg", 0L, START_ATTEMPTS)

    fun startForVpn(
        context: Context,
        strategyArgs: List<String>,
        readyTimeoutMs: Long = READY_TIMEOUT_MS,
        ipv4Only: Boolean? = null,
        preferredPort: Int? = null
    ): DpiEngineSession? =
        startIsolated(context, strategyArgs, readyTimeoutMs, vpnGate, ipv4Only, "vpn", VPN_GATE_WAIT_MS, VPN_START_ATTEMPTS, preferredPort)
            ?.also { vpnHolder.set(it) }

    fun regularBusy(): Boolean = regularGate.availablePermits() == 0

    /** Kills every engine this app started (shutdown hook and the "refresh everything" action). */
    fun stopAll() {
        for (process in live.toList()) runCatching { process.destroyForcibly() }
        live.clear()
    }

    private fun startIsolated(
        context: Context,
        strategyArgs: List<String>,
        readyTimeoutMs: Long,
        gate: Semaphore,
        ipv4Only: Boolean?,
        svc: String,
        gateWaitMs: Long,
        attempts: Int,
        preferredPort: Int? = null
    ): DpiEngineSession? {
        if (!gate.tryAcquire(gateWaitMs, TimeUnit.MILLISECONDS)) {
            AppLog.w("Engine", "start refused svc=$svc why=gate")
            return null
        }
        var handedOff = false
        try {
            val appContext = context.applicationContext
            val v4Only = ipv4Only ?: DpiPrefs.ipv4Only(appContext, NetClassWatcher.current(appContext))
            for (attempt in 1..attempts) {
                // The browser window is pointed at one fixed port, so a restart of the tunnel engine asks for the same one first.
                val port = preferredPort?.takeIf { attempt == 1 && isFree(it) } ?: freePort() ?: return null
                val began = System.nanoTime()
                val result = startOnce(port, strategyArgs, readyTimeoutMs, gate, v4Only)
                if (result.session != null) {
                    handedOff = true
                    return result.session
                }
                val ms = (System.nanoTime() - began) / 1_000_000L
                AppLog.w("Engine", "start failed svc=$svc why=${result.why} try=$attempt/$attempts ms=$ms")
                if (result.why == WHY_MISSING) return null
                if (attempt < attempts) Thread.sleep(300)
            }
            return null
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return null
        } finally {
            if (!handedOff) gate.release()
        }
    }

    private class StartAttempt(val session: DpiEngineSession?, val why: String)

    private const val WHY_MISSING = "missing"

    private fun startOnce(port: Int, strategyArgs: List<String>, readyTimeoutMs: Long, gate: Semaphore, ipv4Only: Boolean): StartAttempt {
        val exe = EngineBinary.file()
        if (!exe.isFile) return StartAttempt(null, WHY_MISSING)
        val command = listOf(exe.path) + dpiLaunchArguments(HOST, port, strategyArgs, ipv4Only)
        val process = try {
            ProcessBuilder(command).directory(exe.parentFile).redirectErrorStream(true).start()
        } catch (e: IOException) {
            return StartAttempt(null, "spawn")
        }
        live += process
        val output = EngineOutput(process)
        var session: DpiEngineSession? = null
        try {
            val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(readyTimeoutMs)
            val endpoint = SocksEndpoint(HOST, port)
            while (process.isAlive && System.nanoTime() < deadline) {
                if (isSocksReady(endpoint)) {
                    session = DpiEngineSession(process, output, gate, port)
                    return StartAttempt(session, "ok")
                }
                Thread.sleep(POLL_INTERVAL_MS)
            }
            val why = if (process.isAlive) "notready" else "exit${runCatching { process.exitValue() }.getOrDefault(-1)}"
            if (!process.isAlive) AppLog.w("Engine", "engine ended: ${output.tail()}")
            return StartAttempt(null, why)
        } finally {
            if (session == null) stopProcess(process, port)
        }
    }

    internal fun stopProcess(process: Process, port: Int) {
        runCatching { process.destroy() }
        if (!runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }.getOrDefault(false)) {
            runCatching { process.destroyForcibly() }
            runCatching { process.waitFor(1_500, TimeUnit.MILLISECONDS) }
        }
        live -= process
        awaitPortClosed(port)
    }

    private fun awaitPortClosed(port: Int) {
        val endpoint = SocksEndpoint(HOST, port)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(PORT_CLOSE_WAIT_MS)
        try {
            while (isPortOpen(endpoint) && System.nanoTime() < deadline) Thread.sleep(50)
            Thread.sleep(SETTLE_MS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    private fun isFree(port: Int): Boolean = try {
        ServerSocket(port, 1, InetAddress.getByName(HOST)).use { true }
    } catch (_: IOException) {
        false
    }

    private fun freePort(): Int? = try {
        ServerSocket(0, 1, InetAddress.getByName(HOST)).use { it.localPort }
    } catch (_: IOException) {
        null
    }
}
