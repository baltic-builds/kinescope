package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.DpiLedgerStore
import com.kinescope.app.StrategyShare
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Patch 78, simplified in patch 88: the text behind the Strategies tab of the Logs screen and its Copy button, the Windows twin of the
 * phone's `StrategyReport`: the one record ([StrategyShare]) built from the shared ledger. The header says `platform=windows`, so lists collected from phones and PCs can be told apart and merged by the strategy text.
 */
object StrategyReports {
    private val iso get() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US)

    /** One header line; never holds a user name, a path or an address. */
    fun header(tag: String, version: String, now: Long = System.currentTimeMillis()): String =
        "$tag fmt=3 platform=windows app=$version os=windows/${osVersion()} dev=pc loc=${Locale.getDefault().language} at=${iso.format(Date(now))}"

    private fun osVersion(): String = (System.getProperty("os.version") ?: "?").replace(' ', '_')

    /** Patch 88: the one record of the strategies (see [StrategyShare]): how many times each worked and how many times it did not. */
    fun record(context: Context, version: String, now: Long = System.currentTimeMillis()): String {
        val ledger = runCatching { DpiLedgerStore.load(context) }.getOrDefault(emptyMap())
        return StrategyShare.build(header("#kinescope-strategies", version, now), ledger)
    }
}
