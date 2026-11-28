package com.kinescope.desktop

import com.kinescope.app.DpiEngine
import com.kinescope.desktop.platform.DesktopContext
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Runs the real engine binary (set `CIADPI_EXE`, which the Windows CI does after building ciadpi.exe) through a SOCKS5 round trip. */
class EngineTest {
    @Test
    fun engineCarriesASocksConnectionAndReleasesItsGate() {
        val exe = System.getProperty("kinescope.ciadpi").orEmpty()
        assumeTrue("no engine binary configured", exe.isNotBlank() && File(exe).isFile)
        val root = Files.createTempDirectory("kinescope-engine").toFile()
        val ctx = DesktopContext(File(root, "data"), File(root, "cache"))
        val echo = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        Thread { echo.accept().use { s -> val b = s.getInputStream().read(); s.getOutputStream().write(b + 1); s.getOutputStream().flush() } }.start()
        val session = DpiEngine.start(ctx, emptyList(), ipv4Only = true)
        assertTrue("engine did not start", session != null)
        Socket("127.0.0.1", session!!.port).use { s ->
            val out = s.getOutputStream()
            val input = s.getInputStream()
            out.write(byteArrayOf(5, 1, 0)); out.flush(); input.readNBytes(2)
            val p = echo.localPort
            out.write(byteArrayOf(5, 1, 0, 1, 127, 0, 0, 1, (p shr 8).toByte(), p.toByte())); out.flush()
            assertEquals(0, input.readNBytes(10)[1].toInt())
            out.write(41); out.flush()
            assertEquals(42, input.read())
        }
        assertTrue(DpiEngine.regularBusy())
        session.close()
        assertTrue(!DpiEngine.regularBusy())
    }
}
