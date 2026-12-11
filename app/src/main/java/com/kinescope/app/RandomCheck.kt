package com.kinescope.app

import android.content.Context

// Patch 79: moved here unchanged from DpiSearchService.kt so the Windows build shares the refresh (random order, goal SearchGoal.REFRESH).

/**
 * What one random check found: [tested] ways really ran (a way the engine could not even connect with is not counted), [works] of
 * them carried real traffic, [added] of those were not in the router's list before and are now, [removed] were in it and left it
 * because they did not work. [status] is a short word for the log (`done`, `void`, `no-route`, `net-changed`, `nothing-to-test`).
 */
internal data class RandomReport(
    val status: String,
    val tested: Int,
    val works: Int,
    val added: Int,
    val removed: Int,
    val at: Long
)

/**
 * Patch 55: tests some strategies of the connection the phone is on, picked at random, and records what they show: a strategy that works
 * joins the chain by its rating, one that does not is taken out of the chain and, its failed test being the newest on record, sits at
 * the very bottom of the class's ranking ([StrategyRank]), where the lowest [StrategyRank.BOTTOM_COUNT] are left alone for
 * [StrategyRank.FREEZE_MS] (75 days). It never tests the strategy carrying the tunnel.
 *
 * Patch 64: the only callers are now the refresh (the Home button, `ForceRefresh`) and the automatic update of `LaunchUpdate`, both through
 * [DpiSearchService.startRefresh] / [DpiSearchService.startUpdate] with every way as a candidate and [SearchGoal.REFRESH] as the goal. The
 * twice-a-day calendar and the tunnel's own trigger are gone; every run leaves its outcome for the groups card ([RandomLast]).
 */
internal object RandomCheck {
    const val DONE = "done"
    const val VOID = "void"
    const val NO_ROUTE = "no-route"
    const val NET_CHANGED = "net-changed"
    const val NOTHING = "nothing-to-test"

    /**
     * Picks [count] ways of [cls] at random (never a frozen one, never [active]) and tests them. Blocking. [waitIfPaused] is called
     * before each way (a download that needs the engine makes the check wait); [onProgress] sees each step. The attempt is stamped on
     * the calendar first, so a check that is cut short is not started again at once, and the outcome is stored whatever the trigger.
     */
    fun run(
        context: Context,
        cls: NetClass,
        active: String?,
        count: Int,
        random: kotlin.random.Random = kotlin.random.Random.Default,
        isCancelled: () -> Boolean,
        waitIfPaused: () -> Unit,
        onProgress: (SearchProgress) -> Unit,
        // Patch 64: with a goal the check stops as soon as it is reached (the refresh: three ways at 85 or more); without one it
        // tests every way it picked.
        goal: SearchGoal? = null,
        // Patch 92: the check after an install or an update tests the whole list in the router's order (see RandomCheckPolicy.fullPool),
        // with no goal to stop at.
        full: Boolean = false
    ): RandomReport {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        val stored = DpiResultsStore.load(app, cls)
        val ratings = DpiPrefs.ratings(app, cls, now)
        val order = StrategyRank.order(DpiStrategyStore.candidates(app), ratings, stored, StrategyPriority.forClass(cls))
        val frozen = StrategyRank.frozen(order, ratings, stored, now)
        // Patch 61: the strategy that last carried real traffic is never picked: a synthetic probe it fails (the app does not care about
        // it) used to take it out of the chain, and the chain was then re-ordered by ratings alone.
        val proven = DpiPrefs.provenLine(app, cls, now)
        val picks = if (full) {
            RandomCheckPolicy.fullPool(order, active)
        } else {
            RandomCheckPolicy.pick(RandomCheckPolicy.pool(order, frozen, active, proven), count, random)
        }
        if (picks.isEmpty()) return RandomReport(NOTHING, 0, 0, 0, 0, now)
        DpiPrefs.setRandomCheckAt(app, cls, now)
        val startedAt = System.nanoTime()

        // The engine must reach the hosts at all, or the result says nothing about any strategy.
        if (DpiBypass.reach(app, cls, picks.first(), isCancelled) == Reach.NO_ROUTE) {
            AppLog.i("DpiSearch", "rand net=${cls.key} n=${picks.size} void=no-route")
            return RandomReport(NO_ROUTE, 0, 0, 0, 0, now)
        }
        val chainBefore = DpiStrategyStore.verifiedChain(app, cls)
        val results = DpiBypass.search(
            app,
            cls,
            isCancelled = isCancelled,
            onProgress = onProgress,
            only = picks,
            waitIfPaused = waitIfPaused,
            goal = if (full) null else goal
        )
        val ms = (System.nanoTime() - startedAt) / 1_000_000L
        val usable = DpiBypass.withoutReachFaults(results).filter { it.started }
        AppLog.i(
            "DpiSearch",
            "rand net=${cls.key} n=${picks.size} tested=${results.count { it.started }} works=${results.count { it.works }} " +
                "fault=${results.count { it.connectFault }} ms=$ms"
        )
        // Nothing started (the engine could not be bound) or nothing reached the hosts: nothing learned.
        if (usable.isEmpty()) return RandomReport(VOID, 0, 0, 0, 0, now)
        if (!DpiBypass.recordSearch(app, cls, results)) return RandomReport(NET_CHANGED, 0, 0, 0, 0, now)
        // What works joins the chain by its rating; what does not leaves it (its failed test is now the newest on record). A strategy
        // that reached the hosts but moved no data does not work: it neither joins nor stays.
        val candidatesForChain = results.filter { it.works || !it.fullPass }
        if (usable.any { it.works }) DpiBypass.applySearchResults(app, cls, candidatesForChain, keepProven = true, partial = true)
        // Patch 93: in an outage (almost nothing worked across many families) nothing leaves the chain: the failures say nothing about the
        // strategies, and the log gets one comparison of the phone's name lookup with a public resolver.
        val outage = OutageGuard.isOutage(usable)
        if (outage) {
            AppLog.w("DpiSearch", "rand net=${cls.key} outage: tested=${usable.size} works=${usable.count { it.works }}; the chain is kept")
            listOf("www.youtube.com", "i.ytimg.com").forEach { runCatching { DnsCompare.probe(it, cls) } }
        }
        val broken = if (outage) emptyList() else usable.filter { !it.works }.map { it.line }.filter { it != proven }
        DpiPrefs.removeFromChain(app, cls, broken)
        DpiPrefs.reorderByRating(app, cls)
        val chainAfter = DpiStrategyStore.verifiedChain(app, cls)
        val worked = usable.filter { it.works }.map { it.line }
        val report = RandomReport(
            status = DONE,
            tested = usable.size,
            works = worked.size,
            added = RandomCheckPolicy.added(chainBefore, chainAfter, worked),
            removed = broken.count { it in chainBefore && it !in chainAfter },
            at = now
        )
        DpiPrefs.setRandomLast(app, cls, RandomLast(now, report.tested, report.works))
        AppLog.i(
            "DpiSearch",
            "rand net=${cls.key} kept works=${report.works}/${report.tested} added=${report.added} removed=${report.removed} chain=${chainAfter.size}"
        )
        return report
    }
}
