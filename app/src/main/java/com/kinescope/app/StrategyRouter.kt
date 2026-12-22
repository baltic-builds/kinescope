package com.kinescope.app

/**
 * Patch 53: the strategy router -- the policy that decides which strategies a connection class uses and in which order.
 * The full account, with the numbers, is `STRATEGY_ROUTER.md`. Pure: the preferences ([DpiPrefs]) only store what this
 * decides, and the places that act on it are the tunnel (`BypassVpnService`) and the download ladder (`RouteLadder`).
 * Unit-tested in `StrategyRouterTest`.
 *
 * One chain per connection class ([NetClass]): the strategies in the order they are tried, six at most. Four events
 * change it, and each is one function here:
 *
 * 1. A SEARCH finished on the class ([afterSearch]): the strategies that passed, plus every strategy the class has good
 *    evidence for, ordered by [StrategyRating] (the test just stored and the real use before it). A pin leads.
 * 2. A strategy CARRIED real traffic ([afterSuccess]): it leads, the others stay in rating order.
 * 3. A strategy FAILED in real use while another route finished the job ([afterFailure]): it moves down to where its
 *    lowered rating puts it.
 * 4. A class has NO chain of its own ([seed]): it starts from the other class's, an untested starting point that the
 *    first real outcomes and live checks then reorder.
 *
 * What the chain is used for, in `DpiStrategyStore.chain`: the pin first, the strategies that failed in the last ten
 * minutes last ([ChainPlanner.order]).
 */
internal object StrategyRouter {
    /**
     * The rating as the 0.0-1.0 score [ChainPlanner] orders by; a strategy with no rating sits in the middle. Patch 59: a
     * strategy of [priority] (see [StrategyPriority]) that is not rated below [StrategyRating.ELIGIBLE] counts
     * [StrategyPriority.BONUS] points more, so the default leaders lead unless another strategy is clearly better.
     */
    fun scorer(ratings: Map<String, Int>, priority: Collection<String> = emptyList()): (String) -> Double =
        { line ->
            ((ratings[line] ?: StrategyRating.NEUTRAL) + StrategyPriority.bonus(line, ratings[line], priority)) / 100.0
        }

    /**
     * The chain after a search on the class. [ranked] are the strategies that fully passed it, best first; [failed] those
     * that were tested and did not; [ratings] already include this search's results. See [ChainPlanner.merge] for [proven],
     * [pinned], [keepProven] and [fill] (a stopped search keeps the old chain behind what it found).
     */
    fun afterSearch(
        ranked: List<String>,
        failed: Set<String>,
        ratings: Map<String, Int>,
        proven: String?,
        pinned: String?,
        keepProven: Boolean,
        fill: List<String>,
        max: Int,
        priority: Collection<String> = emptyList()
    ): List<String> = ChainPlanner.merge(
        ranked = ranked,
        failed = failed,
        proven = proven,
        pinned = pinned,
        keepProven = keepProven,
        max = max,
        fill = fill,
        learned = StrategyRating.eligible(ratings),
        score = scorer(ratings, priority)
    )

    /** The chain after [winner] carried real traffic (its success is already in [ratings]). */
    fun afterSuccess(
        chain: List<String>,
        winner: String,
        ratings: Map<String, Int>,
        max: Int,
        priority: Collection<String> = emptyList()
    ): List<String> = ChainPlanner.promote(chain, winner, scorer(ratings, priority), max)

    /** The chain after [loser] failed in real use (its failure is already in [ratings]). */
    fun afterFailure(
        chain: List<String>,
        loser: String,
        ratings: Map<String, Int>,
        priority: Collection<String> = emptyList()
    ): List<String> = ChainPlanner.demote(chain, loser, scorer(ratings, priority))

    /**
     * The chain a class starts from: its own when it has one, else [learned] (patch 62: the best of the class's own long record, best
     * first) followed by the other class's strategies, the first [max] of them.
     */
    fun seed(own: List<String>, other: List<String>, max: Int, learned: List<String> = emptyList()): List<String> =
        if (own.isNotEmpty()) own else (learned + other).distinct().take(max)

    /**
     * Patch 63: the chain of a class nobody has tested (the user declined the first check): the class's priority strategies, then the
     * list in its order, the first [max] of them. A starting point only: it is stored as seeded and judged by live use.
     */
    fun untestedSeed(candidates: List<String>, priority: List<String>, max: Int): List<String> =
        (priority + candidates).distinct().take(max)
}

/**
 * Patch 55: the order of ALL the strategies of one connection class, best first, and which of them are left alone for a while.
 * Pure, unit-tested in `StrategyRankTest`. The chain (six strategies) is what gets used; this is the list behind it, the one
 * a check walks down when it needs more, so each class has its own ranking and its own checks.
 *
 * The order, from the top:
 *  1. strategies the class has good evidence for (rated [StrategyRating.ELIGIBLE] or more), the best rating first;
 *  2. strategies never tested here (and not used in real traffic), in the order of the list;
 *  3. strategies that did badly (rated below [StrategyRating.ELIGIBLE]), the one that failed longest ago first, so the one that
 *     failed last sits at the VERY BOTTOM.
 *
 * A failed check therefore "moves the strategy to the very bottom": its new test time is the newest of all. The [BOTTOM_COUNT]
 * lowest-ranked strategies that did badly are FROZEN: they are not looked at again until [FREEZE_MS] after their last test
 * (75 days). A search that needs more than the rest of the list can give still reaches them, because they are last, not removed.
 */
internal object StrategyRank {
    /** Patch 58: how many of this class's best strategies the Home manual menu offers. */
    const val MANUAL_CHOICES = 5

    /** How many of the lowest-ranked strategies of a class are left alone. */
    const val BOTTOM_COUNT = 15

    /** How long they are left alone, counted from their last test: 75 days. */
    const val FREEZE_MS = 75L * MaintenanceSchedule.DAY_MS

    private fun bad(line: String, ratings: Map<String, Int>): Boolean = ratings[line]?.let { it < StrategyRating.ELIGIBLE } == true

    /**
     * [candidates] in the order described above. [ratings] and [tested] are the class's (`DpiPrefs.ratings`, `DpiResultsStore`).
     * Patch 59: [priority] (`StrategyPriority.forClass`) are the strategies that lead the class by default: among the ones never
     * tested they come first, in the order given, and among the good ones they count [StrategyPriority.BONUS] points more. A
     * priority strategy that did badly is ranked like any other bad one.
     */
    fun order(
        candidates: List<String>,
        ratings: Map<String, Int>,
        tested: Map<String, StoredResult>,
        priority: List<String> = emptyList(),
        // Patch 62: the long record of the class (`StrategyLedger.history`, 0-100): it breaks ties between equal ratings and orders the
        // strategies this class has never rated. Empty = the order of patch 55.
        history: Map<String, Int> = emptyMap()
    ): List<String> {
        val all = candidates.distinct()
        val good = all.filter { (ratings[it] ?: -1) >= StrategyRating.ELIGIBLE }
            .sortedWith(
                compareByDescending<String> { ratings.getValue(it) + StrategyPriority.bonus(it, ratings[it], priority) }
                    .thenByDescending { history[it] ?: 0 }
            )
        val untestedAll = all.filter { it !in ratings }
        val untested = priority.filter { it in untestedAll } + untestedAll.filter { it !in priority }.sortedByDescending { history[it] ?: -1 }
        val poor = all.filter { bad(it, ratings) }.sortedBy { tested[it]?.at ?: 0L }
        return good + untested + poor
    }

    /** The five best choices of one class for Home; the pin never changes this canonical ranking. */
    fun manualChoices(
        candidates: List<String>,
        ratings: Map<String, Int>,
        tested: Map<String, StoredResult>,
        priority: List<String> = emptyList()
    ): List<String> = order(candidates, ratings, tested, priority).take(MANUAL_CHOICES)

    /**
     * The strategies of [order] that are frozen at [now]: among the last [BOTTOM_COUNT] of the list, those that did badly and were
     * tested less than [FREEZE_MS] ago. One that did badly in real use only (never tested here) has no test time and is not frozen.
     */
    fun frozen(order: List<String>, ratings: Map<String, Int>, tested: Map<String, StoredResult>, now: Long): Set<String> =
        order.takeLast(BOTTOM_COUNT)
            .filter { bad(it, ratings) }
            .filter { line ->
                val at = tested[line]?.at ?: 0L
                at > 0L && (now - at) in 0L until FREEZE_MS
            }
            .toSet()
}

/**
 * Patch 55: which strategies a random check may test and how it picks them. Patch 65: only the refresh (Home's button, `ForceRefresh`, the
 * automatic update of `LaunchUpdate`) uses it now, with every candidate as the pick count; the twice-a-day calendar, its constants and the
 * fixed pick counts are gone. Pure, unit-tested in `RandomCheckPolicyTest`.
 */
internal object RandomCheckPolicy {
    /**
     * What may be picked: every strategy on offer except the frozen ones and the one carrying the tunnel (real traffic is
     * already testing that one).
     */
    fun pool(candidates: List<String>, frozen: Set<String>, active: String?, keep: String? = null): List<String> =
        // Patch 61: [keep] (the strategy that last carried real traffic) is not tested either: a synthetic failure must never take it out.
        candidates.distinct().filter { it !in frozen && it != active && it != keep }

    fun pick(pool: List<String>, count: Int, random: kotlin.random.Random): List<String> = pool.shuffled(random).take(count)

    /**
     * Patch 92: what the check after an install or an update tests: the WHOLE list on offer, in the router's order (the strategies with the best
     * prior first, so a working one is found early), nothing skipped: not the frozen ones (a new version is a new start), not the one that last
     * carried real traffic (a failed synthetic test never takes it out of the chain, see `RandomCheck`). Only the strategy carrying the
     * tunnel right now is left out: real traffic is already testing it.
     */
    fun fullPool(order: List<String>, active: String?): List<String> = order.distinct().filter { it != active }

    /** Patch 56: how many of the [works] ways were not in the router's list [before] and are in it [after]: what a check added. */
    fun added(before: List<String>, after: List<String>, works: Collection<String>): Int =
        works.distinct().count { it in after && it !in before }
}

/**
 * Patch 59, widened in patch 84 and recut in patch 85 ("the preset"): strategies that lead a connection class by default, before the app has learned anything
 * about them: ten for Wi-Fi and four for mobile data, each with real evidence from a tester's report, always on offer even when a
 * downloaded list dropped them. A priority is a PRIOR, not a verdict: evidence beats it.
 * - the search tests them first, and among strategies nothing is known about they come first ([StrategyRank.order]);
 * - among strategies rated [StrategyRating.ELIGIBLE] or better they count [BONUS] points more when a chain is ordered
 *   ([StrategyRouter.scorer]) or the ranking is made, so they lead unless another strategy is clearly better;
 * - a strategy rated below [StrategyRating.ELIGIBLE] (it failed) gets no bonus: it sinks like any other.
 *
 * A priority strategy is never written into a chain as if it had passed a test: a fresh install gets untested starting chains (marked as
 * seeded, `DpiStrategyStore.seedStartingChains`) and the first automatic update tests them (`LaunchUpdate`).
 * Pure, unit-tested in `StrategyPriorityTest`.
 */
internal object StrategyPriority {
    // Patch 85: cut by tools/strategy_cut.py from two testers' reports (STRATEGY_ROUTER.md 7f and 7g): per class, the strategies with the highest
    // lower confidence bound of their success rate, tests and real use together. The comment on a line is what the reports showed on that class.
    // Several lines are OLDER forms of lines the community list has since changed (-As, -At,r,s ...): they are kept exactly as they were proven.

    /** The Wi-Fi preset, best first. */
    val WIFI: List<String> = listOf(
        "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1", // tests 8/8, real 1/0, stall 0
        "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 3/3, real 8/1, stall 1
        "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1", // tests 5/5, real 7/1, stall 1
        "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1", // tests 6/6, real 0/0, stall 0
        "-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r3", // tests 4/4, real 0/0, stall 0
        "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1", // tests 0/0, real 2/0, stall 0
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 2/2, real 1/0, stall 0
        "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1", // tests 4/4, real 0/0, stall 0
        "-o1 -r-5+se -a1", // tests 6/6, real 0/0, stall 2
        "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -At,r,s,c -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1" // tests 3/3, real 0/0, stall 0
    )

    /** The mobile preset, best first. */
    val MOBILE: List<String> = listOf(
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 1/1, real 4/0, stall 1
        "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 2/3, real 2/0, stall 0
        "-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1", // tests 4/4, real 1/0, stall 2
        "-s4+s -r9+s -Qr -n {sni} -S -a1" // tests 3/3, real 0/0, stall 0
    )

    /** Every preset line of either class. */
    val ALL: List<String> = (WIFI + MOBILE).distinct()

    /**
     * Points added to the rating of a priority strategy when strategies are put in order. Patch 91: 0. The preset is now the PRIOR of
     * the rating ([StrategyPosterior.PRESET]), which also works at a cold start where a bonus on top of a rating did nothing.
     */
    const val BONUS = 0

    /** The strategies that lead [cls] by default. */
    fun forClass(cls: NetClass): List<String> = if (cls == NetClass.WIFI) WIFI else MOBILE

    /** [BONUS] for a strategy of [priority] that is not rated below [StrategyRating.ELIGIBLE] ([rating] null = unknown), else 0. */
    fun bonus(line: String, rating: Int?, priority: Collection<String>): Int =
        if (line in priority && (rating ?: StrategyRating.NEUTRAL) >= StrategyRating.ELIGIBLE) BONUS else 0

    /** The strategies on offer with the preset first (Wi-Fi's, then mobile's); a preset line missing from [candidates] is added. */
    fun withPriority(candidates: List<String>): List<String> = (ALL + candidates).distinct()
}

/**
 * Patch 84, recut in patch 85: strategies that are no longer offered. Each of these ten failed at least four tests in the two reports the lists
 * come from (summed over both classes and both reports), never worked once and never carried real traffic. Less to test makes a refresh shorter.
 * The first cut (patch 84, one report) excluded two lines that the second report showed working, so the rule is now: no success in ANY report.
 *
 * It is a one-way door: an excluded line is never offered, so it can never show new evidence. Re-cut with every new report (the tool lists
 * "excluded line worked" conflicts). The preset is exempt ([filter]); a pin, a stored chain and the stored ratings are not touched.
 */
internal object StrategyDenylist {
    val LINES: List<String> = listOf(
        "-d1 -f-1 -t8", // 10 failed tests, no success
        "-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1", // 6 failed tests, no success
        "-d1 -s1+s -r1+s -f-1 -t8 -a1", // 5 failed tests, no success
        "-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1", // 5 failed tests, no success
        "-f-1 -t10 -Assl_err -f-1 -t5", // 5 failed tests, no success
        "-o1 -r1+s -s1+s -d3+s -a1", // 5 failed tests, no success
        "-n {sni} -f-1 -t8", // 5 failed tests, no success
        "-d1 -Atorst -r1+s", // 4 failed tests, no success
        "-d1 -f-1 -S", // 4 failed tests, no success
        "-o2 -O4 -a1 -At,r,s,c -s5 -o1+s -r20+s -a1" // 4 failed tests, no success
    )

    private val set = LINES.toSet()

    /** [candidates] without the excluded lines, except those in [keep] (the preset). */
    fun filter(candidates: List<String>, keep: Collection<String> = StrategyPriority.ALL): List<String> =
        candidates.filter { it !in set || it in keep }
}

/**
 * Kinescope 001: pure, bounded accounting for correlated negative evidence.
 *
 * The policy is scoped by the caller to one connection class. A burst is
 * ambiguous rather than proof that unrelated methods all independently
 * failed. Existing quarantine and recovery can still operate immediately.
 *
 * Times are wall-clock milliseconds because evidence survives process restarts.
 * A backwards clock jump discards future timestamps rather than extending
 * a penalty indefinitely.
 */
internal object EvidenceWindow001 {
    const val BURST_MS = 60_000L
    const val DAY_MS = 86_400_000L
    const val MAX_NEGATIVE_UNITS = 10
    const val HARD_UNITS = 5
    const val SOFT_UNITS = 2
    const val MAX_ROWS = 256

    data class Entry(
        val line: String,
        val at: Long,
        val units: Int
    )

    data class Decision(
        val entries: List<Entry>,
        val record: Boolean,
        val commonMode: Boolean,
        val capped: Boolean
    )

    fun parse(raw: String?, now: Long): List<Entry> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw.lineSequence().mapNotNull { row ->
            val fields = row.split('\t', limit = 3)
            if (fields.size != 3) return@mapNotNull null
            val at = fields[0].toLongOrNull() ?: return@mapNotNull null
            val units = fields[1].toIntOrNull() ?: return@mapNotNull null
            val line = fields[2]
            if (at <= 0L || at > now || now - at >= DAY_MS) return@mapNotNull null
            if (units !in listOf(0, SOFT_UNITS, HARD_UNITS)) return@mapNotNull null
            if (line.isBlank() || line.length > 4096 || '\t' in line) return@mapNotNull null
            Entry(line, at, units)
        }.toList().takeLast(MAX_ROWS)
    }

    fun serialize(entries: List<Entry>): String =
        entries.takeLast(MAX_ROWS).joinToString("\n") {
            "${it.at}\t${it.units}\t${it.line}"
        }

    fun decide(
        existing: List<Entry>,
        line: String,
        soft: Boolean,
        now: Long
    ): Decision {
        val current = existing.filter {
            it.at > 0L && it.at <= now && now - it.at < DAY_MS
        }

        val recent = current.asSequence()
            .filter { now - it.at < BURST_MS }
            .map { it.line }
            .plus(line)
            .distinct()
            .toList()

        val commonMode = recent.size >= 4 &&
            recent.map { StrategyCluster.key(it) }.distinct().size >= 3

        val units = if (soft) SOFT_UNITS else HARD_UNITS
        val used = current.filter { it.line == line }.sumOf { it.units }
        val capped = used + units > MAX_NEGATIVE_UNITS
        val record = !commonMode && !capped

        // Keep a zero-weight observation for the burst detector only.
        // Do not retain unlimited zero-weight rows for the same line.
        val retained = current.filterNot {
            it.units == 0 && (it.line == line || now - it.at >= BURST_MS)
        }

        val next = (retained + Entry(line, now, if (record) units else 0))
            .takeLast(MAX_ROWS)

        return Decision(next, record, commonMode, capped)
    }

    fun afterSuccess(entries: List<Entry>, line: String): List<Entry> =
        entries.filterNot { it.line == line && it.units == 0 }
}
