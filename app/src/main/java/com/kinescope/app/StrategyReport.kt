package com.kinescope.app

import android.content.Context
import android.os.Build
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Patch 62, simplified in patch 88: the text behind the Strategies section of the Logs screen and its Copy button: a header that says
 * which build and device the numbers come from, then one line per strategy that was tried or used, with its two counts ([StrategyShare]).
 * Built to be pasted into a chat and merged with the same record from another device: no URLs, no account or network names.
 */
internal object StrategyReport {
    private fun header(context: Context, tag: String, now: Long): String {
        val info = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
        return buildString {
            append(tag).append(" fmt=3 platform=android app=")
            append(info?.versionName ?: "?").append('(').append(info?.longVersionCode ?: 0L).append(')')
            append(" android=").append(Build.VERSION.RELEASE).append('/').append(Build.VERSION.SDK_INT)
            append(" dev=").append(Build.MODEL.replace(' ', '_'))
            append(" loc=").append(Locale.getDefault().language)
            append(" at=").append(SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date(now)))
        }
    }

    /** Patch 88: the one record of the strategies (see [StrategyShare]): every strategy tried, how many times it worked and how many times it did not. */
    fun build(context: Context, now: Long = System.currentTimeMillis()): String {
        val ledger = runCatching { DpiLedgerStore.load(context) }.getOrDefault(emptyMap())
        return StrategyShare.build(header(context, "#kinescope-strategies", now), ledger)
    }
}
