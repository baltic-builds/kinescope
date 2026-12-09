package com.kinescope.app

/**
 * Patch 91: the one number a strategy is ranked by, as a discounted Beta posterior per (connection class, strategy). It replaces the
 * blend of two ratings with two half-lives of patch 53, on the advice of the router review:
 *
 * - PRIOR `Beta(m * n0, (1 - m) * n0)`: a strategy of the class's preset starts at [PRESET_MEAN] with [PRESET_STRENGTH]; any other at the
 *   pooled mean of its family on this class ([StrategyCluster]) shrunk towards one half, strength [DEFAULT_STRENGTH]. The prior is how the
 *   preset and the family reach a line nobody has tested; it replaces the +10 "priority bonus", which did nothing at a cold start.
 * - EVIDENCE, all of it fading towards the prior with ONE half-life ([HALF_LIFE_MS]): a test adds `2 * s` successes and `2 * (1 - s)`
 *   failures (`s` = score / 100, a failed test 0); real use adds its weights (a failure counts once here; the extra cost of a failure is in
 *   the ranking below, not in the evidence). The sum of the evidence is capped at [EVIDENCE_CAP] so hundreds of successes cannot outvote a
 *   real break.
 * - RANKING by the lower quantile (mean - [CAUTION_Z] standard deviations, about the 30th percentile): a line with little evidence ranks
 *   below one that proved itself, however good its few results. The rating is 100 times that, so every threshold of the router
 *   ([StrategyRating.ELIGIBLE] = 50 and the rest) keeps its meaning.
 *
 * Pure, unit-tested in `StrategyPosteriorTest`.
 */
internal object StrategyPosterior {
    const val HALF_LIFE_MS = 8L * MaintenanceSchedule.DAY_MS
    const val EVIDENCE_CAP = 20.0
    /** About the 30th percentile. The review suggested 0.84 (the 20th); with only a test or two of evidence that made a passed test of 70 ineligible, so it is gentler. */
    const val CAUTION_Z = 0.5

    /** Not calibrated yet: no tester data was available. The review asks for the mean of per-tester success rates (one vote per network). */
    const val PRESET_MEAN = 0.62
    const val PRESET_STRENGTH = 3.0
    const val DEFAULT_MEAN = 0.5
    const val DEFAULT_STRENGTH = 1.0

    /** How strongly the family's pooled evidence is pulled to one half (pseudo-observations). */
    private const val FAMILY_SHRINK = 4.0

    data class Prior(val mean: Double, val strength: Double) {
        val a: Double get() = mean * strength
        val b: Double get() = (1.0 - mean) * strength
    }

    val DEFAULT = Prior(DEFAULT_MEAN, DEFAULT_STRENGTH)
    val PRESET = Prior(PRESET_MEAN, PRESET_STRENGTH)

    /** The evidence of one strategy, as of [now]: successes and failures, before the cap. */
    data class Evidence(val ok: Double, val bad: Double) {
        val total: Double get() = ok + bad
    }

    private fun fade(at: Long, now: Long): Double =
        Math.pow(0.5, (now - at).coerceAtLeast(0L).toDouble() / HALF_LIFE_MS.toDouble())

    fun evidence(test: StoredResult?, real: LearnedStrategy?, now: Long): Evidence {
        var ok = 0.0
        var bad = 0.0
        if (test != null) {
            val s = (if (test.passed) test.score.coerceIn(0, 100) else 0) / 100.0
            val f = fade(test.at, now)
            ok += 2.0 * s * f
            bad += 2.0 * (1.0 - s) * f
        }
        if (real != null) {
            val f = StrategyMemory.faded(real, now)
            ok += f.okWeight
            bad += f.badWeight
        }
        if (ok + bad > EVIDENCE_CAP) {
            val k = EVIDENCE_CAP / (ok + bad)
            ok *= k
            bad *= k
        }
        return Evidence(ok, bad)
    }

    fun mean(prior: Prior, e: Evidence): Double = (prior.a + e.ok) / (prior.strength + e.total)

    /** The lower quantile the ranking uses, 0..1. */
    fun caution(prior: Prior, e: Evidence): Double {
        val a = prior.a + e.ok
        val b = prior.b + e.bad
        val n = a + b
        val m = a / n
        val sd = Math.sqrt(a * b / (n * n * (n + 1.0)))
        return (m - CAUTION_Z * sd).coerceIn(0.0, 1.0)
    }

    /** The rating, 0-100, or null when neither a test nor real use was ever recorded (an unknown line is not offered). */
    fun rate(test: StoredResult?, real: LearnedStrategy?, prior: Prior, now: Long): Int? {
        if (test == null && real == null) return null
        return Math.round(100.0 * caution(prior, evidence(test, real, now))).toInt().coerceIn(0, 100)
    }

    /**
     * The priors of every line that has evidence: [preset] lines get [PRESET]; the others the pooled mean of the evidence of their
     * siblings (same [StrategyCluster] key, the line itself left out) shrunk towards one half.
     */
    fun priors(evidence: Map<String, Evidence>, preset: Collection<String>): Map<String, Prior> {
        val byFamily = evidence.entries.groupBy { StrategyCluster.key(it.key) }
        val out = LinkedHashMap<String, Prior>()
        for ((line, _) in evidence) {
            if (line in preset) {
                out[line] = PRESET
                continue
            }
            val siblings = byFamily[StrategyCluster.key(line)].orEmpty().filter { it.key != line }
            val ok = siblings.sumOf { it.value.ok }
            val total = siblings.sumOf { it.value.total }
            val m = (ok + DEFAULT_MEAN * FAMILY_SHRINK) / (total + FAMILY_SHRINK)
            out[line] = Prior(m, DEFAULT_STRENGTH)
        }
        return out
    }
}

/** Patch 91: how long a strategy that failed stays out of the front of the chain: it grows with every consecutive failure. */
internal object QuarantinePolicy {
    private val STEPS_MS = longArrayOf(
        10L * 60_000L, 30L * 60_000L, 2L * 60L * 60_000L, 6L * 60L * 60_000L
    )

    /** [level] = how many failures in a row (1 = the first): 10 min, 30 min, 2 h, then 6 h. */
    fun durationMs(level: Int): Long = STEPS_MS[(level - 1).coerceIn(0, STEPS_MS.size - 1)]

    /** The level after quiet time: one level is forgiven per quiet 24 h since the last failure, never below 1 for a failure that just happened. */
    fun level(streak: Int, lastBadAt: Long, now: Long): Int {
        if (streak <= 0) return 1
        val quietDays = ((now - lastBadAt).coerceAtLeast(0L) / MaintenanceSchedule.DAY_MS).toInt()
        return (streak - quietDays).coerceAtLeast(1)
    }
}
