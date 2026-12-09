package com.kinescope.app

import android.annotation.SuppressLint
import android.content.Context

/**
 * Patch 62: the preferences file behind [StrategyLedger]. Every write is a read, a pure change and a write under one lock, and a failure
 * here is logged and swallowed: the ledger is a record and a hint, and must never break a search, a download or the tunnel.
 */
internal object DpiLedgerStore {
    private const val FILE = "kinescope_dpi_ledger"
    private const val KEY = "ledger"
    private const val KEY_VERSION = "version"
    private const val KEY_HISTORY = "history"
    private val lock = Any()

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** The record of THIS version of the app: what the Strategies report shows (it starts again after every new version). */
    fun load(context: Context): Map<String, LedgerEntry> = StrategyLedger.parse(prefs(context).getString(KEY, null))

    /**
     * Patch 91: what earlier versions found, halved at every version, plus this version's record. The cold-start order of a class and the
     * tie-break between equal ratings read this one, so a new version does not forget which strategies worked on the class.
     */
    fun loadHistory(context: Context): Map<String, LedgerEntry> =
        StrategyLedger.merge(StrategyLedger.parse(prefs(context).getString(KEY_HISTORY, null)), load(context))

    @SuppressLint("ApplySharedPref")
    private fun update(context: Context, change: (Map<String, LedgerEntry>) -> Map<String, LedgerEntry>) {
        try {
            synchronized(lock) {
                val old = load(context)
                val next = change(old)
                // Patch 63: committed to the disk at once (see DpiResultsStore.save); every caller is a background thread.
                if (next !== old) prefs(context).edit().putString(KEY, StrategyLedger.serialize(next.values)).commit()
            }
        } catch (e: Exception) {
            AppLog.w("DpiLedgerStore", "ledger not updated: ${e.javaClass.simpleName}")
        }
    }

    /**
     * Patch 88: the record of how often each strategy worked starts again after every new version of the app (the strategies, the
     * router and the tests change with a version, so an old count says little about the new one). Called once at every start with the
     * app's version; the first version it sees only remembers it. Returns true when the record was cleared. The router's ratings and
     * chains are NOT touched. Patch 91: the cleared record is not lost: it is added, halved, to the history behind the cold-start order
     * ([loadHistory]); only what the Strategies report shows starts again.
     */
    @SuppressLint("ApplySharedPref")
    fun resetIfNewVersion(context: Context, version: String): Boolean {
        if (version.isBlank() || version == "0") return false
        return try {
            synchronized(lock) {
                val prefs = prefs(context)
                val stored = prefs.getString(KEY_VERSION, null)
                if (stored == version) return@synchronized false
                val editor = prefs.edit().putString(KEY_VERSION, version)
                val clear = stored != null || prefs.contains(KEY)
                if (clear) {
                    val kept = StrategyLedger.age(StrategyLedger.merge(StrategyLedger.parse(prefs.getString(KEY_HISTORY, null)), StrategyLedger.parse(prefs.getString(KEY, null))))
                    editor.putString(KEY_HISTORY, StrategyLedger.serialize(kept.values)).remove(KEY)
                }
                editor.commit()
                if (clear) AppLog.i("DpiLedgerStore", "record cleared for version=$version")
                clear
            }
        } catch (e: Exception) {
            AppLog.w("DpiLedgerStore", "reset failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /** What a search found on [cls]: every strategy that really started counts as one test. */
    fun recordTests(context: Context, cls: NetClass, results: List<StrategyResult>, now: Long = System.currentTimeMillis()) {
        val tests = results.filter { it.started }.map { LedgerTest(it.line, it.works, if (it.fullPass) it.score() else 0) }
        if (tests.isEmpty()) return
        update(context) { StrategyLedger.recordTests(it, cls.key, tests, now) }
    }

    /** A real outcome of [line] on [cls] (see `DpiPrefs.recordOutcome`). */
    fun recordReal(context: Context, cls: NetClass, line: String, outcome: StrategyOutcome, now: Long = System.currentTimeMillis()) {
        val kind = when (outcome) {
            StrategyOutcome.REAL_OK -> LedgerReal.OK
            StrategyOutcome.REAL_BAD -> LedgerReal.BAD
            StrategyOutcome.SOFT_BAD -> LedgerReal.SOFT
        }
        update(context) { StrategyLedger.recordReal(it, cls.key, line, kind, now) }
    }

    /** The tunnel ran [ms] on [line] of [cls]. */
    fun recordUse(context: Context, cls: NetClass, line: String, ms: Long, now: Long = System.currentTimeMillis()) {
        update(context) { StrategyLedger.recordUse(it, cls.key, line, ms, now) }
    }

    /** The long-run score (0-100) of every strategy recorded on [cls]. */
    fun historyScores(context: Context, cls: NetClass): Map<String, Int> =
        try {
            StrategyLedger.historyScores(loadHistory(context), cls.key)
        } catch (e: Exception) {
            emptyMap()
        }

    /** The best strategies of [cls] for a cold start, best first (see [StrategyLedger.best]). */
    fun best(context: Context, cls: NetClass, max: Int, offered: Set<String>): List<String> =
        try {
            StrategyLedger.best(loadHistory(context), cls.key, max, offered)
        } catch (e: Exception) {
            emptyList()
        }
}
