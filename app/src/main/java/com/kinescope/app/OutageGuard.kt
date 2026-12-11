package com.kinescope.app

// Patch 93: a check that finds (almost) nothing across many different families is not a verdict on the strategies.
//
// Reported on a phone (2026-12-10, `kinescope-strategies` fmt=3): on Wi-Fi 17 of 66 strategies worked; on mobile data 1 of 69 worked, 100
// failures were written down, and EVERY strategy that works on Wi-Fi failed there, in every family. A rule that fails desync, split,
// disorder, fake and out-of-band alike is not about the strategy (a block by address, a bad name lookup, a carrier that filters everything,
// or a connection that is simply down). Writing 100 failures into the record taught the router nothing true and, worse, the check removes
// every strategy that failed from the chain, so a full check on such a network would have emptied it.
//
// So when a check tested many strategies from several families and almost none worked, its FAILED results are not recorded and nothing is
// removed from the chain; the strategies that did work are recorded as always. Pure, unit-tested in `OutageGuardTest`.
internal object OutageGuard {
    /** At least this many strategies must have been tested (a random refresh of five never counts as an outage). */
    const val MIN_TESTED = 20

    /** ... from at least this many families (`StrategyCluster`), or one broken family could look like a dead network. */
    const val MIN_FAMILIES = 4

    /** ... and at most this share (percent) may have worked. 1 of 69 is 1.4 percent; 17 of 66 is 26. Not calibrated. */
    const val MAX_WORKING_PERCENT = 5

    fun isOutage(results: List<StrategyResult>): Boolean {
        val tested = results.filter { it.started && !it.connectFault }
        if (tested.size < MIN_TESTED) return false
        if (tested.map { StrategyCluster.key(it.line) }.distinct().size < MIN_FAMILIES) return false
        return tested.count { it.works } * 100 <= tested.size * MAX_WORKING_PERCENT
    }

    /** What is still recorded from an outage: only the strategies that worked. */
    fun recordable(results: List<StrategyResult>): List<StrategyResult> = results.filter { it.works }
}
