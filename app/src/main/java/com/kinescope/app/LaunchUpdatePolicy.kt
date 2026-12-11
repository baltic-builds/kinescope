package com.kinescope.app

import java.security.MessageDigest

// Patch 79: moved here unchanged from LaunchUpdate.kt (the pure part: network keys and the rule of WHEN the app updates itself) so the
// Windows build applies the same rule. The Android-only part (the connectivity manager, the preference file) stays in LaunchUpdate.kt.

/**
 * A network as a short, stable name. Only a hash is ever stored (a Wi-Fi name is personal): it answers "have I been here" and nothing else.
 */
internal object NetworkKey {
    /** The key of mobile data: every carrier is one network here (a SIM change is not a new place). */
    val MOBILE: String = hash("mobile")

    /** The key of a wired connection. */
    val ETHERNET: String = hash("ethernet")

    fun hash(raw: String): String =
        MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8)).take(8).joinToString("") { "%02x".format(it) }

    fun wifi(ssid: String): String = hash("wifi:" + ssid)

    /** The Wi-Fi name as the system reports it: without the quotes, and null for "no name" (blank, `<unknown ssid>`, `0x`). */
    fun cleanSsid(raw: String?): String? {
        val text = raw?.trim()?.removeSurrounding("\"")?.trim() ?: return null
        if (text.isEmpty() || text == "0x" || text.equals("<unknown ssid>", ignoreCase = true)) return null
        return text
    }

    /** The network address of [address]/[prefix] (the host part cleared), so a changed DHCP lease is still the same network. */
    fun subnet(address: ByteArray, prefix: Int): String {
        val bits = prefix.coerceIn(0, address.size * 8)
        val masked = ByteArray(address.size) { index ->
            val keep = (bits - index * 8).coerceIn(0, 8)
            (address[index].toInt() and (0xFF shl (8 - keep)) and 0xFF).toByte()
        }
        return masked.joinToString(".") { (it.toInt() and 0xFF).toString() } + "/" + bits
    }

    /** What stands in for the name when the phone may not read it (no location permission): the gateway and the subnet. */
    fun linkFingerprint(gateway: String?, subnet: String?): String = hash("wifi-link:" + (gateway ?: "-") + ":" + (subnet ?: "-"))
}

/** Patch 88: [NEW_VERSION] = the first launch after the app itself was updated (on any network, known or not). */
internal enum class UpdateReason { NONE, FIRST_LAUNCH, NEW_NETWORK, NEW_VERSION }

/** Pure, unit-tested in `LaunchUpdateTest`. */
internal object LaunchUpdatePolicy {
    /** An update that was started and did not finish (stopped, no connection) is not started again at the next launch within this time. */
    const val RETRY_GAP_MS = 6L * 60L * 60L * 1000L

    /** How many networks are remembered; the oldest is forgotten first. */
    const val MAX_KNOWN = 24

    /**
     * [known] are the networks an update has finished on (oldest first), [current] the network now (null: no usable connection),
     * [attemptAt] when an update was last started (0 = never).
     */
    fun decide(
        known: List<String>,
        current: String?,
        attemptAt: Long,
        now: Long,
        newVersion: Boolean = false,
        // Patch 92: the last attempt was made by an OLDER version of the app. Its unfinished update says nothing about this version, so it
        // must not hold back the update that an install or an update of the app is owed (it used to, for six hours).
        attemptFromOlderVersion: Boolean = false
    ): UpdateReason = when {
        current == null -> UpdateReason.NONE
        attemptAt > 0L && !(newVersion && attemptFromOlderVersion) && (now - attemptAt) in 0L until RETRY_GAP_MS -> UpdateReason.NONE
        known.isEmpty() -> UpdateReason.FIRST_LAUNCH
        // Patch 88: a new version of the app refreshes the list, the download tool and the strategies once, even on a known network.
        newVersion -> UpdateReason.NEW_VERSION
        current in known -> UpdateReason.NONE
        else -> UpdateReason.NEW_NETWORK
    }

    fun remember(known: List<String>, key: String): List<String> = (known.filter { it != key } + key).takeLast(MAX_KNOWN)
}
