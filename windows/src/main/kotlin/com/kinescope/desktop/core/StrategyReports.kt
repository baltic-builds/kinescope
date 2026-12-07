package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.DpiLedgerStore
import com.kinescope.app.StrategyLedger
import com.kinescope.app.StrategyShare
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Patch 78: the texts behind the Strategies tab of the Logs screen and its two Copy buttons, the Windows twin of the phone's
 * `StrategyReport`: the short good/bad list ([StrategyShare]) and the full report ([StrategyLedger.report]) built from the same shared
 * ledger. The header says `platform=windows`, so lists collected from phones and PCs can be told apart and merged by the strategy text.
 */
object StrategyReports {
    private val iso get() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)
    private val day get() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    /** One header line; never holds a user name, a path or an address. */
    fun header(tag: String, version: String, now: Long = System.currentTimeMillis()): String =
        "$tag fmt=2 platform=windows app=$version os=windows/${osVersion()} dev=pc loc=${Locale.getDefault().language} at=${iso.format(Date(now))}"

    private fun osVersion(): String = (System.getProperty("os.version") ?: "?").replace(' ', '_')

    fun share(context: Context, version: String, now: Long = System.currentTimeMillis()): String {
        val ledger = runCatching { DpiLedgerStore.load(context) }.getOrDefault(emptyMap())
        return StrategyShare.build(header("#kinescope-strategies-share", version, now), ledger)
    }

    fun full(context: Context, version: String, now: Long = System.currentTimeMillis()): String {
        val ledger = runCatching { DpiLedgerStore.load(context) }.getOrDefault(emptyMap())
        return StrategyLedger.report(header("#kinescope-strategies", version, now), ledger) { at -> if (at <= 0L) "-" else day.format(Date(at)) }
    }
}
