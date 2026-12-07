package com.kinescope.app

import kotlin.math.sqrt

/** Patch 85: where a strategy stands on one connection class, for the report ([StrategyLedger.report]) and the cut tool. */
internal enum class Verdict(val tag: String) {
    /** Enough successes and a high lower confidence bound on the success rate: a preset candidate. */
    TOP("top"),
    OK("ok"),
    MIXED("mixed"),

    /** Never worked and failed at least [StrategyVerdict.OUT_MIN_FAILS] times: an exclusion candidate. */
    OUT("out"),

    /** Nothing tried, or too little to say. */
    NONE("none")
}

/**
 * Patch 85: the rule that tells the best strategies from the worst, in one place so that a device's report and `tools/strategy_cut.py`
 * (which applies it to the SUM of many reports) agree. Pure, unit-tested in `StrategyVerdictTest`.
 *
 * The score is the lower end of a Wilson interval (about 90% confidence) of the success rate, over WEIGHTED attempts: a real use counts
 * [REAL_WEIGHT] times a test (it is what the strategy is for), a weak failure (a seven-second stall) counts [STALL_WEIGHT] of a failure.
 * Eight tests out of eight is a better bet than two out of two, and one lucky success is no bet at all, which a plain percentage hides.
 *
 * - [Verdict.TOP]: at least [TOP_MIN_WEIGHTED_OK] weighted successes and a lower bound of [TOP_MIN_LOWER] or more.
 * - [Verdict.OUT]: no success at all and at least [OUT_MIN_FAILS] failures (failed tests and failures in real use) on the class.
 * - Otherwise [Verdict.OK] (the share list's good: 70% or more), [Verdict.MIXED], or [Verdict.NONE] when too little was seen.
 */
internal object StrategyVerdict {
    const val Z = 1.64
    const val REAL_WEIGHT = 2
    const val STALL_WEIGHT = 0.5
    const val TOP_MIN_WEIGHTED_OK = 3
    const val TOP_MIN_LOWER = 0.5
    const val OUT_MIN_FAILS = 3

    /** How many strategies of each kind the report's digest lists per class. */
    const val DIGEST_SIZE = 5

    fun fails(e: LedgerEntry): Int = (e.tests - e.testOk) + e.realBad

    fun weightedOk(e: LedgerEntry): Int = e.testOk + REAL_WEIGHT * e.realOk

    fun weightedAttempts(e: LedgerEntry): Double = e.tests + REAL_WEIGHT * (e.realOk + e.realBad) + STALL_WEIGHT * e.softBad

    /** The lower bound of the weighted success rate, 0.0-1.0. */
    fun lowerBound(e: LedgerEntry): Double {
        val n = weightedAttempts(e)
        if (n <= 0.0) return 0.0
        val p = weightedOk(e) / n
        val z2 = Z * Z
        return ((p + z2 / (2 * n) - Z * sqrt((p * (1 - p) + z2 / (4 * n)) / n)) / (1 + z2 / n)).coerceIn(0.0, 1.0)
    }

    fun lowerPercent(e: LedgerEntry): Int = (lowerBound(e) * 100).toInt()

    fun of(e: LedgerEntry): Verdict = when {
        e.attempts == 0 -> Verdict.NONE
        e.successes == 0 -> if (fails(e) >= OUT_MIN_FAILS) Verdict.OUT else Verdict.NONE
        weightedOk(e) >= TOP_MIN_WEIGHTED_OK && lowerBound(e) >= TOP_MIN_LOWER -> Verdict.TOP
        StrategyShare.rate(e) >= StrategyShare.GOOD_RATE -> Verdict.OK
        else -> Verdict.MIXED
    }

    /** `preset` or `excluded` when the app's own lists hold [line] ([StrategyPriority], [StrategyDenylist]), else null. */
    fun listTag(line: String): String? = when {
        line in StrategyDenylist.LINES -> "excluded"
        line in StrategyPriority.ALL -> "preset"
        else -> null
    }

    /** What a report row says about the strategy beyond its numbers: ` v=top` / ` v=out` (only those two) and ` tag=...`; empty when neither applies. */
    fun marks(e: LedgerEntry): String {
        val v = of(e).takeIf { it == Verdict.TOP || it == Verdict.OUT }
        return (v?.let { " v=${it.tag}" } ?: "") + (listTag(e.line)?.let { " tag=$it" } ?: "")
    }
}
