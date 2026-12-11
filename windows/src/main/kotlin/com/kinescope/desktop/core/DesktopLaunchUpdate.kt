package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.AppLog
import com.kinescope.app.LaunchUpdatePolicy
import com.kinescope.app.NetworkKey
import com.kinescope.app.UpdateReason
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.util.concurrent.TimeUnit

/**
 * Patch 79: WHEN the Windows app updates itself: the phone's rule (`LaunchUpdatePolicy`, shared): the first launch, and a launch on a
 * network it has not finished an update on, run the update (strategy list, yt-dlp, then the refresh of the strategies); a network it
 * already knows runs nothing. A network is a hash of its Wi-Fi name (read with `netsh`, no administrator rights) or, for a wired link or
 * when no name can be read, of the subnet of the connection that reaches the internet. Only the hash is stored.
 */
object DesktopLaunchUpdate {
    private const val PREFS = "kinescope_launch_update"
    private const val KEY_KNOWN = "known"
    private const val KEY_ATTEMPT_AT = "attempt_at"
    private const val KEY_ATTEMPT_VERSION = "attempt_version"
    private const val KEY_VERSION = "version_done"

    private fun appVersion(): String = System.getProperty("kinescope.version") ?: "0.0.0"

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun known(context: Context): List<String> = prefs(context).getString(KEY_KNOWN, "").orEmpty().split(',').filter { it.isNotBlank() }

    fun markAttempt(context: Context, at: Long = System.currentTimeMillis()) {
        // Patch 92: the attempt remembers which version of the app made it (see LaunchUpdatePolicy.decide).
        prefs(context).edit().putLong(KEY_ATTEMPT_AT, at).putString(KEY_ATTEMPT_VERSION, appVersion()).apply()
    }

    fun markDone(context: Context, key: String) {
        prefs(context).edit()
            .putString(KEY_KNOWN, LaunchUpdatePolicy.remember(known(context), key).joinToString(","))
            .putString(KEY_VERSION, appVersion())
            .apply()
        AppLog.i("LaunchUpdate", "done known=${known(context).size}")
    }

    /** What the launch does now. Blocking (runs `netsh`): call it off the UI thread. */
    internal fun reason(context: Context, now: Long = System.currentTimeMillis()): UpdateReason {
        // Patch 88: the first launch after the app was updated runs the update once on any network (list, download tool, strategies).
        val newVersion = prefs(context).getString(KEY_VERSION, null) != appVersion()
        val olderAttempt = newVersion && prefs(context).getString(KEY_ATTEMPT_VERSION, null) != appVersion()
        val reason = LaunchUpdatePolicy.decide(known(context), currentKey(), prefs(context).getLong(KEY_ATTEMPT_AT, 0L), now, newVersion, olderAttempt)
        AppLog.i("LaunchUpdate", "plan reason=${reason.name.lowercase()} known=${known(context).size}")
        return reason
    }

    /** The key of the network the PC reaches the internet through; null without a usable connection. */
    fun currentKey(): String? {
        val local = localAddress() ?: return null
        val ssid = NetworkKey.cleanSsid(parseSsid(runNetsh()))
        if (ssid != null) return NetworkKey.wifi(ssid)
        val prefix = NetworkInterface.getByInetAddress(local)?.interfaceAddresses
            ?.firstOrNull { it.address == local }?.networkPrefixLength?.toInt() ?: 24
        return NetworkKey.linkFingerprint(null, NetworkKey.subnet(local.address, prefix))
    }

    /** The IPv4 address the system would use to reach the internet (a UDP "connect" sends nothing). */
    private fun localAddress(): Inet4Address? = try {
        DatagramSocket().use { socket ->
            socket.connect(InetAddress.getByName("8.8.8.8"), 53)
            (socket.localAddress as? Inet4Address)?.takeIf { !it.isAnyLocalAddress && !it.isLoopbackAddress }
        }
    } catch (_: Exception) {
        null
    }

    private fun runNetsh(): String? = try {
        val process = ProcessBuilder("netsh", "wlan", "show", "interfaces").redirectErrorStream(true).start()
        val text = process.inputStream.bufferedReader().readText()
        if (process.waitFor(5, TimeUnit.SECONDS)) text else { process.destroyForcibly(); null }
    } catch (_: Exception) {
        null
    }

    /** The `SSID` line of `netsh wlan show interfaces` (not `BSSID`); null when the PC is not on Wi-Fi. Pure, unit-tested. */
    fun parseSsid(output: String?): String? {
        if (output == null) return null
        for (line in output.lineSequence()) {
            val trimmed = line.trim()
            if (!trimmed.startsWith("SSID")) continue
            val rest = trimmed.removePrefix("SSID").trimStart()
            if (!rest.startsWith(":")) continue
            return rest.removePrefix(":").trim().ifEmpty { null }
        }
        return null
    }
}
