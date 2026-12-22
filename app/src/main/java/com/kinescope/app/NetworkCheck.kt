package com.kinescope.app

import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** Where a SOCKS5 proxy listens. The bundled engine always listens on loopback. */
internal data class SocksEndpoint(val host: String, val port: Int)

internal data class ConnectResult(val ok: Boolean, val replyCode: Int?, val detail: String)

/** Minimal RFC 1928 SOCKS5 client (no authentication), used only for readiness and reachability checks. */
internal object Socks5 {
    private const val VERSION = 5
    private const val ATYP_IPV4 = 1
    private const val ATYP_DOMAIN = 3
    private const val ATYP_IPV6 = 4

    /** Patch 54: the reply codes that say the proxy could not reach the host at all (RFC 1928, section 6). */
    const val REPLY_NET_UNREACHABLE = 0x03
    const val REPLY_HOST_UNREACHABLE = 0x04

    /** Returns null when the peer accepts the no-auth greeting, otherwise a short technical reason. */
    fun greet(input: InputStream, output: OutputStream): String? {
        output.write(byteArrayOf(0x05, 0x01, 0x00))
        output.flush()
        val reply = readFully(input, 2)
        return when {
            reply[0].toInt() != VERSION -> "not a SOCKS5 server"
            reply[1].toInt() == 0 -> null
            (reply[1].toInt() and 0xFF) == 0xFF -> "proxy requires authentication"
            else -> "unsupported authentication method"
        }
    }

    /** SOCKS5 CONNECT by host name, so the proxy does the name resolution (what `socks5h` means). */
    fun connectByName(input: InputStream, output: OutputStream, host: String, port: Int): ConnectResult {
        val name = host.toByteArray(Charsets.US_ASCII)
        require(name.size in 1..255) { "host name length" }
        val request = ByteArray(7 + name.size)
        request[0] = 0x05
        request[1] = 0x01
        request[2] = 0x00
        request[3] = 0x03
        request[4] = name.size.toByte()
        System.arraycopy(name, 0, request, 5, name.size)
        request[5 + name.size] = (port shr 8).toByte()
        request[6 + name.size] = port.toByte()
        output.write(request)
        output.flush()
        return readConnectReply(input)
    }

    /**
     * Patch 63: SOCKS5 CONNECT to an IPv4 address, so the engine does no name lookup at all: what the YouTube app's own connections
     * through the tunnel look like. Used when the system lookup is dead (see [DnsFallback]).
     */
    fun connectByAddress(input: InputStream, output: OutputStream, address: java.net.Inet4Address, port: Int): ConnectResult {
        val request = ByteArray(10)
        request[0] = 0x05
        request[1] = 0x01
        request[2] = 0x00
        request[3] = ATYP_IPV4.toByte()
        System.arraycopy(address.address, 0, request, 4, 4)
        request[8] = (port shr 8).toByte()
        request[9] = port.toByte()
        output.write(request)
        output.flush()
        return readConnectReply(input)
    }

    private fun readConnectReply(input: InputStream): ConnectResult {
        val head = readFully(input, 4)
        if (head[0].toInt() != VERSION) return ConnectResult(false, null, "bad SOCKS5 reply")
        val code = head[1].toInt() and 0xFF
        if (code != 0) return ConnectResult(false, code, "reply 0x%02x (%s)".format(code, describeReply(code)))

        // Consume the bound address so nothing stands in front of the TLS stream that follows.
        val remaining = when (head[3].toInt()) {
            ATYP_IPV4 -> 4 + 2
            ATYP_IPV6 -> 16 + 2
            ATYP_DOMAIN -> (readFully(input, 1)[0].toInt() and 0xFF) + 2
            else -> return ConnectResult(false, null, "bad SOCKS5 address type")
        }
        readFully(input, remaining)
        return ConnectResult(true, 0, "connected")
    }

    private fun describeReply(code: Int): String = when (code) {
        0x01 -> "general failure"
        0x02 -> "not allowed by ruleset"
        0x03 -> "network unreachable"
        0x04 -> "host unreachable"
        0x05 -> "connection refused"
        0x06 -> "TTL expired"
        0x07 -> "command not supported"
        0x08 -> "address type not supported"
        else -> "unknown"
    }

    private fun readFully(input: InputStream, size: Int): ByteArray {
        val buffer = ByteArray(size)
        var read = 0
        while (read < size) {
            val count = input.read(buffer, read, size - read)
            if (count < 0) throw EOFException("connection closed by peer")
            read += count
        }
        return buffer
    }
}

/**
 * Patch 63: the SOCKS5 CONNECT of every check. By name, as always, so the engine resolves it; but while the system lookup is known to be
 * dead ([DnsFallback.active]) by an IPv4 address from [DnsFallback.ipv4], and by name again when no address can be found.
 */
internal fun connectToHost(input: InputStream, output: OutputStream, host: String, port: Int): ConnectResult {
    if (DnsFallback.active()) {
        val address = DnsFallback.ipv4(host)
        if (address != null) return Socks5.connectByAddress(input, output, address, port)
    }
    return Socks5.connectByName(input, output, host, port)
}

/** Bounded name lookup: InetAddress has no timeout of its own, so it runs on a daemon thread. */
internal fun resolveBounded(host: String, timeoutMs: Int): List<InetAddress> {
    val task = FutureTask(Callable { InetAddress.getAllByName(host).toList() })
    Thread(task, "kinescope-check-dns").apply {
        isDaemon = true
        start()
    }
    try {
        return task.get(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
    } catch (e: TimeoutException) {
        task.cancel(true)
        throw IOException("timeout after ${timeoutMs}ms")
    } catch (e: ExecutionException) {
        throw (e.cause as? IOException) ?: IOException(e.cause?.javaClass?.simpleName ?: "lookup failed")
    }
}

/** True when a SOCKS5 server answers the no-auth greeting at [endpoint]. Never throws. */
internal fun isSocksReady(endpoint: SocksEndpoint, timeoutMs: Int = 300): Boolean {
    val socket = Socket()
    return try {
        socket.connect(InetSocketAddress(endpoint.host, endpoint.port), timeoutMs)
        socket.soTimeout = timeoutMs
        Socks5.greet(socket.getInputStream(), socket.getOutputStream()) == null
    } catch (e: IOException) {
        false
    } finally {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}

/** True while something accepts TCP connections at [endpoint]. Never throws. */
internal fun isPortOpen(endpoint: SocksEndpoint, timeoutMs: Int = 200): Boolean {
    val socket = Socket()
    return try {
        socket.connect(InetSocketAddress(endpoint.host, endpoint.port), timeoutMs)
        true
    } catch (e: IOException) {
        false
    } finally {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }
}

/** Patch 35: outcome of one fetch made by [NetworkCheck.fetchViaBypass]. */
internal data class Fetch(val bytes: Int, val handshakeMs: Int, val elapsedMs: Long)

/** Patch 35: outcome of [NetworkCheck.loadViaBypass]; [medianHandshakeMs] is 0 when nothing completed. */
internal data class LoadResult(val total: Int, val passed: Int, val medianHandshakeMs: Int, val kbps: Int) {
    /** At least four in five connections completed. */
    val ok: Boolean get() = total > 0 && passed * 5 >= total * 4
}

/**
 * Patch 57: outcome of [NetworkCheck.coverageViaBypass]: how many of the real hosts answered IN FULL (see [HttpBodyJudge]), and how
 * many of those are video-server nodes. [failures] is the commonest reasons, as `why=count` (log-sized).
 */
internal data class CoverageResult(val total: Int, val passed: Int, val edgeTotal: Int, val edgePassed: Int, val failures: String)

internal enum class CheckStage { DNS, TCP, PROXY, CONNECT, TLS, HTTP }

internal data class StageResult(
    val stage: CheckStage,
    val ok: Boolean,
    val detail: String,
    val replyCode: Int? = null
) {
    /**
     * Patch 54: the engine could not reach the host at all: the SOCKS CONNECT came back "network unreachable" or "host
     * unreachable". That happens before a strategy has touched a single byte, so it says nothing about the strategy: it is a
     * fault of the route (an IPv6 address that does not work, a failed name lookup, no connection).
     */
    val isReachFault: Boolean
        get() = !ok && stage == CheckStage.CONNECT &&
            (replyCode == Socks5.REPLY_NET_UNREACHABLE || replyCode == Socks5.REPLY_HOST_UNREACHABLE)
}

internal data class PathResult(val viaBypass: Boolean, val stages: List<StageResult>) {
    val ok: Boolean get() = stages.isNotEmpty() && stages.all { it.ok }
    val failed: StageResult? get() = stages.firstOrNull { !it.ok }
    val failedStage: CheckStage? get() = failed?.stage
}

/**
 * Patch 54: how one host is reached directly (no engine) over each IP family: the evidence behind an engine that cannot connect.
 * [dns] is "ok" or a short reason; [tcp4] and [tcp6] are "ok", a short reason, or "none" when the name has no address of that family.
 */
internal data class FamilyReport(val dns: String, val a4: Int, val a6: Int, val tcp4: String, val tcp6: String) {
    fun format(): String = "dns=$dns a4=$a4 a6=$a6 tcp4=$tcp4 tcp6=$tcp6"
}

internal fun interface SecureProbe {
    /** TLS handshake with SNI [host] over the already-connected [base] socket, then one HTTP request. */
    fun probe(base: Socket, host: String, port: Int, timeoutMs: Int): List<StageResult>
}

internal class DefaultSecureProbe(
    private val factory: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory
) : SecureProbe {
    override fun probe(base: Socket, host: String, port: Int, timeoutMs: Int): List<StageResult> {
        val ssl: SSLSocket
        try {
            // autoClose=false: the caller owns and closes the base socket.
            ssl = factory.createSocket(base, host, port, false) as SSLSocket
            ssl.soTimeout = timeoutMs
            ssl.sslParameters = ssl.sslParameters.also { it.endpointIdentificationAlgorithm = "HTTPS" }
            ssl.startHandshake()
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            return listOf(StageResult(CheckStage.TLS, false, describe(e)))
        }
        val tls = StageResult(CheckStage.TLS, true, ssl.session.protocol)
        // A handshake proves the ClientHello got through. One real request proves data flows after it.
        val http = try {
            val request = "HEAD / HTTP/1.1\r\nHost: $host\r\nUser-Agent: Kinescope\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(request.toByteArray(Charsets.US_ASCII))
            ssl.outputStream.flush()
            val line = ssl.inputStream.bufferedReader(Charsets.ISO_8859_1).readLine().orEmpty()
            if (line.startsWith("HTTP/")) {
                StageResult(CheckStage.HTTP, true, line.take(32))
            } else {
                StageResult(CheckStage.HTTP, false, "unexpected reply")
            }
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            StageResult(CheckStage.HTTP, false, describe(e))
        }
        return listOf(tls, http)
    }
}

internal fun describe(error: Throwable): String {
    val name = error.javaClass.simpleName
    val message = error.message?.replace('\n', ' ')?.trim().orEmpty()
    return if (message.isEmpty()) name else "$name: ${message.take(80)}"
}

/**
 * Layer-by-layer reachability check of one host: DNS, TCP, TLS with SNI, then an HTTP request.
 * The same steps run through the bypass engine when an endpoint is given, so the result says
 * which layer a network interferes with and whether the engine gets around it.
 *
 * It checks one host at a time. Video servers (*.googlevideo.com) are many and can behave
 * differently, so a real download remains the final test.
 */
internal class NetworkCheck(
    private val stageTimeoutMs: Int = 3_000,
    private val secure: SecureProbe = DefaultSecureProbe()
) {
    fun checkDirect(host: String, port: Int = HTTPS_PORT): PathResult {
        val stages = mutableListOf<StageResult>()
        val addresses = try {
            resolveBounded(host, stageTimeoutMs)
        } catch (e: IOException) {
            stages += StageResult(CheckStage.DNS, false, describe(e))
            return PathResult(false, stages)
        }
        stages += StageResult(CheckStage.DNS, true, "${addresses.size} address(es)")
        DnsFallback.remember(host, addresses)

        // Kinescope 001: a failed Socket.connect can invalidate that socket.
        var lastError: IOException? = null
        for (address in addresses.take(MAX_ADDRESS_ATTEMPTS)) {
            val socket = Socket()
            try {
                try {
                    socket.connect(InetSocketAddress(address, port), stageTimeoutMs)
                    socket.soTimeout = stageTimeoutMs
                } catch (e: IOException) {
                    lastError = e
                    continue
                }

                stages += StageResult(CheckStage.TCP, true, "connected")
                stages += secure.probe(socket, host, port, stageTimeoutMs)
                return PathResult(false, stages)
            } finally {
                closeQuietly(socket)
            }
        }

        stages += StageResult(
            CheckStage.TCP,
            false,
            lastError?.let { describe(it) } ?: "no address"
        )
        return PathResult(false, stages)
    }

    /**
     * Patch 54: resolves [host] and tries one TCP connection to its first IPv4 and its first IPv6 address, without the engine.
     * Never throws. The engine takes only the first address its resolver returns, so whether that family connects on this
     * network is exactly what decides whether it can reach anything.
     */
    fun familyReport(host: String, port: Int = HTTPS_PORT): FamilyReport {
        val addresses = try {
            resolveBounded(host, stageTimeoutMs)
        } catch (e: IOException) {
            return FamilyReport(reasonOf(e), 0, 0, "-", "-")
        }
        DnsFallback.remember(host, addresses)
        val v4 = addresses.filterIsInstance<java.net.Inet4Address>()
        val v6 = addresses.filterIsInstance<java.net.Inet6Address>()
        return FamilyReport("ok", v4.size, v6.size, tryConnect(v4.firstOrNull(), port), tryConnect(v6.firstOrNull(), port))
    }

    private fun tryConnect(address: InetAddress?, port: Int): String {
        if (address == null) return "none"
        val socket = Socket()
        return try {
            socket.connect(InetSocketAddress(address, port), stageTimeoutMs)
            "ok"
        } catch (e: IOException) {
            reasonOf(e)
        } finally {
            closeQuietly(socket)
        }
    }

    /** A few characters for why a connection or a lookup failed; the full message is read, not the cut-off [describe]. */
    private fun reasonOf(error: IOException): String = when (error) {
        is java.net.SocketTimeoutException -> "timeout"
        is java.net.UnknownHostException -> "nohost"
        else -> LogFormat.shortReason(error.message ?: error.javaClass.simpleName)
    }

    fun checkViaBypass(engine: SocksEndpoint, host: String, port: Int = HTTPS_PORT): PathResult {
        val stages = mutableListOf<StageResult>()
        val socket = Socket()
        try {
            try {
                socket.connect(InetSocketAddress(engine.host, engine.port), stageTimeoutMs)
                socket.soTimeout = stageTimeoutMs
                val problem = Socks5.greet(socket.getInputStream(), socket.getOutputStream())
                if (problem != null) {
                    stages += StageResult(CheckStage.PROXY, false, problem)
                    return PathResult(true, stages)
                }
            } catch (e: IOException) {
                stages += StageResult(CheckStage.PROXY, false, describe(e))
                return PathResult(true, stages)
            }
            stages += StageResult(CheckStage.PROXY, true, "SOCKS5 without authentication")

            val connect = try {
                connectToHost(socket.getInputStream(), socket.getOutputStream(), host, port)
            } catch (e: IOException) {
                ConnectResult(false, null, describe(e))
            }
            stages += StageResult(CheckStage.CONNECT, connect.ok, connect.detail, connect.replyCode)
            if (!connect.ok) return PathResult(true, stages)
            stages += secure.probe(socket, host, port, stageTimeoutMs)
        } finally {
            closeQuietly(socket)
        }
        return PathResult(true, stages)
    }

    /**
     * Patch 33: a real-traffic test used to rank strategies that already passed the light probe.
     * Opens a TLS connection to [host] through the bypass engine, sends one GET and reads up to
     * [maxBytes] within [budgetMs]. Returns the measured speed in KB/s, or null when the
     * transfer failed or stalled before enough data arrived. Reads until the peer closes the
     * connection, the byte cap or the time budget, whichever comes first.
     */
    fun throughputViaBypass(
        engine: SocksEndpoint,
        host: String = DEFAULT_HOST,
        path: String = "/",
        maxBytes: Int = DEEP_MAX_BYTES,
        budgetMs: Int = DEEP_BUDGET_MS
    ): Int? {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(engine.host, engine.port), stageTimeoutMs)
            socket.soTimeout = stageTimeoutMs
            if (Socks5.greet(socket.getInputStream(), socket.getOutputStream()) != null) return null
            val connect = connectToHost(socket.getInputStream(), socket.getOutputStream(), host, HTTPS_PORT)
            if (!connect.ok) return null

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, host, HTTPS_PORT, false) as SSLSocket
            ssl.soTimeout = stageTimeoutMs
            ssl.sslParameters = ssl.sslParameters.also { it.endpointIdentificationAlgorithm = "HTTPS" }
            ssl.startHandshake()

            val request = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Kinescope\r\n" +
                "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(request.toByteArray(Charsets.US_ASCII))
            ssl.outputStream.flush()

            val startedAt = System.nanoTime()
            val deadline = startedAt + budgetMs * 1_000_000L
            val buffer = ByteArray(8 * 1024)
            var total = 0
            var sawEof = false
            while (total < maxBytes && System.nanoTime() < deadline) {
                val read = try {
                    ssl.inputStream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                } catch (e: IOException) {
                    break // a stall (read timeout) or a cut connection: judge by what arrived
                }
                if (read < 0) {
                    sawEof = true
                    break
                }
                total += read
            }
            val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
            val enough = total >= DEEP_MIN_BYTES || (sawEof && total >= DEEP_MIN_EOF_BYTES)
            if (!enough) return null
            return ((total * 1_000L) / elapsedMs / 1_024L).toInt().coerceAtLeast(1)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            return null
        } finally {
            closeQuietly(socket)
        }
    }

    /**
     * Patch 35: one complete HTTPS fetch through the bypass engine, used by [loadViaBypass].
     * Returns null when the connection, the handshake or the response failed. A response counts
     * only if it starts with an HTTP status line and either carries at least [LOAD_MIN_BYTES] or
     * ends cleanly, so a stalled or cut connection does not pass.
     */
    fun fetchViaBypass(
        engine: SocksEndpoint,
        host: String,
        path: String,
        maxBytes: Int,
        budgetMs: Int
    ): Fetch? {
        val socket = Socket()
        try {
            val begun = System.nanoTime()
            socket.connect(InetSocketAddress(engine.host, engine.port), stageTimeoutMs)
            socket.soTimeout = stageTimeoutMs
            if (Socks5.greet(socket.getInputStream(), socket.getOutputStream()) != null) return null
            val connect = connectToHost(socket.getInputStream(), socket.getOutputStream(), host, HTTPS_PORT)
            if (!connect.ok) return null

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, host, HTTPS_PORT, false) as SSLSocket
            ssl.soTimeout = stageTimeoutMs
            ssl.sslParameters = ssl.sslParameters.also { it.endpointIdentificationAlgorithm = "HTTPS" }
            ssl.startHandshake()
            val handshakeMs = ((System.nanoTime() - begun) / 1_000_000L).toInt()

            val request = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Kinescope\r\n" +
                "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(request.toByteArray(Charsets.US_ASCII))
            ssl.outputStream.flush()

            val startedAt = System.nanoTime()
            val deadline = startedAt + budgetMs * 1_000_000L
            val buffer = ByteArray(8 * 1024)
            var total = 0
            var sawEof = false
            val statusPrefix = HttpStatusPrefix001()
            while (total < maxBytes && System.nanoTime() < deadline) {
                val read = try {
                    ssl.inputStream.read(buffer, 0, minOf(buffer.size, maxBytes - total))
                } catch (e: IOException) {
                    break
                }
                if (read < 0) {
                    sawEof = true
                    break
                }
                statusPrefix.accept(buffer, read)
                total += read
            }
            val elapsedMs = ((System.nanoTime() - startedAt) / 1_000_000L).coerceAtLeast(1L)
            if (!statusPrefix.matches) return null
            if (total < LOAD_MIN_BYTES && !(sawEof && total >= LOAD_MIN_EOF_BYTES)) return null
            return Fetch(total, handshakeMs, elapsedMs)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            return null
        } finally {
            closeQuietly(socket)
        }
    }

    /**
     * Patch 35: several connections at once through the bypass engine, the way the YouTube app
     * uses it. One connection at a time (what the search measured until now) says little about
     * a strategy that opens dozens of connections and pays its per-connection cost, a fake
     * packet or a delayed split, every time. Reports how many completed, the median time to
     * finish the TLS handshake and the combined speed.
     */
    fun loadViaBypass(
        engine: SocksEndpoint,
        connections: Int = LOAD_CONNECTIONS,
        maxBytes: Int = LOAD_MAX_BYTES,
        budgetMs: Int = LOAD_BUDGET_MS
    ): LoadResult {
        val count = connections.coerceAtLeast(1)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(count) { runnable ->
            Thread(runnable, "kinescope-load").apply { isDaemon = true }
        }
        try {
            val futures = (0 until count).map { index ->
                val target = LOAD_TARGETS[index % LOAD_TARGETS.size]
                pool.submit(Callable { fetchViaBypass(engine, target.first, target.second, maxBytes, budgetMs) })
            }
            val waitMs = (stageTimeoutMs * 2L + budgetMs + 2_000L)
            val fetches = futures.map { future ->
                try {
                    future.get(waitMs, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
            }
            val done = fetches.filterNotNull()
            val handshakes = done.map { it.handshakeMs }.sorted()
            val median = if (handshakes.isEmpty()) 0 else handshakes[handshakes.size / 2]
            val bytes = done.sumOf { it.bytes.toLong() }
            val spanMs = (done.maxOfOrNull { it.elapsedMs } ?: 1L).coerceAtLeast(1L)
            val kbps = if (bytes < LOAD_MIN_BYTES) 0 else ((bytes * 1_000L) / spanMs / 1_024L).toInt()
            return LoadResult(total = count, passed = done.size, medianHandshakeMs = median, kbps = kbps)
        } finally {
            pool.shutdownNow()
        }
    }

    /**
     * Patch 57: one complete HTTPS GET of [path] through the bypass engine, judged by [HttpBodyJudge]: the host counts as reached only
     * when the whole response arrived, which is what tells a strategy that carries traffic from one that lets a connection start
     * and then starves it. A failure's [BodyJudgement.why] is one token: `proxy`, `conn` (with the SOCKS reply, `conn_r4`), `tls`,
     * `tls_timeout`, or the judge's own (`short`, `stall`, `reset`, `eof`, `timeout`, `badhead`, `badchunk`).
     */
    fun fetchWholeBody(
        engine: SocksEndpoint,
        host: String,
        path: String = "/",
        maxBodyBytes: Int = COVERAGE_MAX_BODY,
        budgetMs: Int = COVERAGE_BUDGET_MS
    ): BodyJudgement {
        val socket = Socket()
        try {
            socket.connect(InetSocketAddress(engine.host, engine.port), stageTimeoutMs)
            socket.soTimeout = stageTimeoutMs
            if (Socks5.greet(socket.getInputStream(), socket.getOutputStream()) != null) return noResponse("proxy")
            val connect = connectToHost(socket.getInputStream(), socket.getOutputStream(), host, HTTPS_PORT)
            if (!connect.ok) return noResponse("conn" + (connect.replyCode?.let { "_r$it" } ?: ""))

            val factory = SSLSocketFactory.getDefault() as SSLSocketFactory
            val ssl = factory.createSocket(socket, host, HTTPS_PORT, false) as SSLSocket
            ssl.soTimeout = stageTimeoutMs
            ssl.sslParameters = ssl.sslParameters.also { it.endpointIdentificationAlgorithm = "HTTPS" }
            try {
                ssl.startHandshake()
            } catch (e: InterruptedException) {
                throw e
            } catch (e: Exception) {
                return noResponse(if (e is java.net.SocketTimeoutException) "tls_timeout" else "tls")
            }
            val request = "GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: Kinescope\r\nAccept: */*\r\n" +
                "Accept-Encoding: identity\r\nConnection: close\r\n\r\n"
            ssl.outputStream.write(request.toByteArray(Charsets.US_ASCII))
            ssl.outputStream.flush()
            return HttpBodyJudge.judge(ssl.inputStream, maxBodyBytes, System.nanoTime() + budgetMs * 1_000_000L)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            return noResponse(if (e is java.net.SocketTimeoutException) "timeout" else "io")
        } finally {
            closeQuietly(socket)
        }
    }

    private fun noResponse(why: String) = BodyJudgement(BodyOutcome.NO_RESPONSE, 0, 0, why)

    /**
     * Patch 57: [fetchWholeBody] for every host of [hosts] at once (ByeByeDPI tests about thirty names at a time, twenty in parallel;
     * this runs them all together, they are small). Counts the hosts that arrived in full, and how many of those [isEdge] calls a
     * video-server node. One overall deadline bounds the call however many hosts hang.
     */
    fun coverageViaBypass(
        engine: SocksEndpoint,
        hosts: List<String>,
        isEdge: (String) -> Boolean,
        parallel: Int = COVERAGE_PARALLEL,
        budgetMs: Int = COVERAGE_BUDGET_MS
    ): CoverageResult {
        if (hosts.isEmpty()) return CoverageResult(0, 0, 0, 0, "")
        val pool = java.util.concurrent.Executors.newFixedThreadPool(parallel.coerceIn(1, hosts.size)) { runnable ->
            Thread(runnable, "kinescope-coverage").apply { isDaemon = true }
        }
        try {
            val futures = hosts.map { host -> pool.submit(Callable { fetchWholeBody(engine, host, "/", COVERAGE_MAX_BODY, budgetMs) }) }
            val deadline = System.nanoTime() + (stageTimeoutMs * 3L + budgetMs + 2_000L) * 1_000_000L
            val judged = futures.map { future ->
                val leftMs = ((deadline - System.nanoTime()) / 1_000_000L).coerceAtLeast(1L)
                try {
                    future.get(leftMs, TimeUnit.MILLISECONDS)
                } catch (e: InterruptedException) {
                    throw e
                } catch (e: Exception) {
                    noResponse("lost")
                }
            }
            val edge = hosts.indices.filter { isEdge(hosts[it]) }
            val reasons = judged.filter { !it.ok }.groupingBy { it.why }.eachCount().entries
                .sortedByDescending { it.value }.take(3).joinToString(",") { "${it.key}=${it.value}" }
            return CoverageResult(
                total = hosts.size,
                passed = judged.count { it.ok },
                edgeTotal = edge.size,
                edgePassed = edge.count { judged[it].ok },
                failures = reasons
            )
        } finally {
            pool.shutdownNow()
        }
    }

    private fun closeQuietly(socket: Socket) {
        try {
            socket.close()
        } catch (_: IOException) {
        }
    }

    companion object {
        // Patch 57: the coverage probe (coverageViaBypass): small pages, all hosts at once, a short budget for each body.
        private const val COVERAGE_MAX_BODY = 64 * 1024
        private const val COVERAGE_BUDGET_MS = 6_000
        private const val COVERAGE_PARALLEL = 32

        const val DEFAULT_HOST = "www.youtube.com"
        private const val HTTPS_PORT = 443
        private const val MAX_ADDRESS_ATTEMPTS = 4

        // Patch 33: the real-transfer test in throughputViaBypass.
        private const val DEEP_MAX_BYTES = 200_000
        private const val DEEP_BUDGET_MS = 8_000
        private const val DEEP_MIN_BYTES = 40_000
        private const val DEEP_MIN_EOF_BYTES = 2_000

        // Patch 35: the simultaneous-connection test (loadViaBypass): two connections each to the
        // three hosts the YouTube app depends on.
        private const val LOAD_CONNECTIONS = 6
        private const val LOAD_MAX_BYTES = 100_000
        private const val LOAD_BUDGET_MS = 6_000
        private const val LOAD_MIN_BYTES = 20_000
        private const val LOAD_MIN_EOF_BYTES = 100
        private val LOAD_TARGETS = listOf(
            "www.youtube.com" to "/",
            "i.ytimg.com" to "/vi/dQw4w9WgXcQ/hqdefault.jpg",
            "redirector.googlevideo.com" to "/generate_204"
        )
    }
}

/**
 * Kinescope 001: an HTTP status prefix can span several TLS reads.
 * Retain only the matching position, never a page or response header.
 */
internal class HttpStatusPrefix001 {
    private var position = 0
    private var invalid = false

    val matches: Boolean
        get() = !invalid && position == PREFIX.length

    fun accept(bytes: ByteArray, count: Int) {
        require(count in 0..bytes.size)
        if (invalid || matches) return

        var index = 0
        while (index < count && position < PREFIX.length) {
            if ((bytes[index].toInt() and 0xff) != PREFIX[position].code) {
                invalid = true
                return
            }
            position++
            index++
        }
    }

    private companion object {
        const val PREFIX = "HTTP/1."
    }
}
