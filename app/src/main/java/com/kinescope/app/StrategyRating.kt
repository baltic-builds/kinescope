package com.kinescope.app

/**
 * Patch 53, replaced in patch 91: the one number the app ranks a strategy by, for one connection class: 0-100. It is the lower quantile
 * of a discounted Beta posterior built from the last TEST of the strategy on this class and from its REAL use (finished downloads and
 * healthy tunnel traffic for it, failures that another strategy then survived against it), with the preset and the strategy's family as
 * the prior; all of it is explained in [StrategyPosterior]. A strategy nothing is known about has no rating (null), not a middle one: it
 * is not offered; the order among the unknown ones comes from the preset and the long record.
 *
 * Pure, unit-tested in `StrategyRatingTest` and `StrategyPosteriorTest`.
 */
internal object StrategyRating {
    /** The rating of "nothing known": what a faded test or missing evidence tends to. */
    const val NEUTRAL = 50

    /** The lowest rating that is worth offering and putting in a chain: better than unknown. */
    const val ELIGIBLE = 50

    const val TEST_HALF_LIFE_MS = StrategyPosterior.HALF_LIFE_MS

    /** The rating of one strategy, or null when neither a test nor real use has ever been recorded for it (see [StrategyPosterior]). */
    fun rate(test: StoredResult?, real: LearnedStrategy?, now: Long, prior: StrategyPosterior.Prior = StrategyPosterior.DEFAULT): Int? =
        StrategyPosterior.rate(test, real, prior, now)

    /**
     * The ratings of every strategy that has a test or a real record, as of [now]. [preset] (patch 91) are the class's priority lines:
     * they start from the preset prior; every other line from what its family did on this class.
     */
    fun ratings(
        tests: Map<String, StoredResult>,
        real: Map<String, LearnedStrategy>,
        now: Long,
        preset: Collection<String> = emptyList()
    ): Map<String, Int> {
        val evidence = LinkedHashMap<String, StrategyPosterior.Evidence>()
        for (line in tests.keys + real.keys) evidence[line] = StrategyPosterior.evidence(tests[line], real[line], now)
        val priors = StrategyPosterior.priors(evidence, preset)
        val out = LinkedHashMap<String, Int>()
        for (line in evidence.keys) {
            StrategyPosterior.rate(tests[line], real[line], priors.getValue(line), now)?.let { out[line] = it }
        }
        return out
    }

    /** The lines rated at least [ELIGIBLE], best first (equal ratings keep the order of [ratings]). */
    fun eligible(ratings: Map<String, Int>): List<String> =
        ratings.entries.filter { it.value >= ELIGIBLE }.sortedByDescending { it.value }.map { it.key }
}
