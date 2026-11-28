package com.kinescope.app

import android.content.Context
import java.net.NetworkInterface

/**
 * Windows build of the network snapshot. Java gives the interfaces that are up, not the transport, so the class is a plain
 * [NetClass.WIFI] (Wi-Fi and Ethernet are one class on the phone too) and "VPN" is a heuristic on the interface name: the
 * adapters that VPN products create are called TAP, TUN, Wintun, WireGuard, and so on.
 */
internal object NetworkState {
    data class Snapshot(val kind: String, val vpn: Boolean)

    private val vpnNames = listOf("tap", "tun", "wintun", "wireguard", "vpn", "openvpn", "nord", "proton", "zerotier", "ppp")

    fun snapshot(@Suppress("UNUSED_PARAMETER") context: Context): Snapshot {
        val up = try {
            NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                .filter { runCatching { it.isUp && !it.isLoopback }.getOrDefault(false) }
        } catch (_: Exception) {
            emptyList()
        }
        if (up.isEmpty()) return Snapshot("none", false)
        val vpn = up.any { nic ->
            val name = (nic.displayName.orEmpty() + " " + nic.name.orEmpty()).lowercase()
            vpnNames.any { it in name }
        }
        val physical = up.firstOrNull { nic ->
            val name = (nic.displayName.orEmpty()).lowercase()
            !nic.isVirtual && vpnNames.none { it in name } && !name.contains("virtual") && !name.contains("vmware") && !name.contains("hyper-v")
        }
        val kind = when {
            physical == null -> if (vpn) "vpn" else "other"
            physical.displayName.orEmpty().lowercase().let { "wi-fi" in it || "wireless" in it || "wlan" in it } -> "wifi"
            else -> "eth"
        }
        return Snapshot(kind, vpn)
    }

    fun systemVpnActive(context: Context): Boolean = snapshot(context).vpn

    /** No metered flag is available to a plain JVM, so a connection is [NetClass.WIFI] whenever there is one; null with none. */
    fun connectionClass(context: Context): NetClass? =
        if (snapshot(context).kind == "none") null else NetClass.WIFI

    fun currentClass(context: Context): NetClass = connectionClass(context) ?: NetClass.WIFI
}
