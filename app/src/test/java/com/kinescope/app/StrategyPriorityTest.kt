package com.kinescope.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 59: the two strategies that lead the Wi-Fi group by default, and how far that lead goes. */
class StrategyPriorityTest {
    private val asset = listOf(
        File("src/main/assets/dpi_strategies_bundled.txt"),
        File("app/src/main/assets/dpi_strategies_bundled.txt")
    ).firstOrNull { it.exists() } ?: File("src/main/assets/dpi_strategies_bundled.txt")

    private val a = StrategyPriority.WIFI[0]
    private val b = StrategyPriority.WIFI[1]

    @Test
    fun everyPresetStrategyIsAcceptedByTheStrictParser() {
        assertEquals(10, StrategyPriority.WIFI.size)
        for (line in StrategyPriority.ALL) {
            assertTrue("rejected: $line", DpiStrategyParser.parse(line) is DpiStrategyParser.Parsed.Ok)
        }
    }

    @Test
    fun eachClassHasItsOwnPreset() {
        assertEquals(StrategyPriority.WIFI, StrategyPriority.forClass(NetClass.WIFI))
        assertEquals(StrategyPriority.MOBILE, StrategyPriority.forClass(NetClass.MOBILE))
    }

    @Test
    fun thePresetIsOfferedFirstAndAddsOnlyWhatTheListLacks() {
        val bundled = DpiStrategyParser.parseList(asset.readText())
        val offered = StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled, emptyList()))
        assertEquals((StrategyPriority.ALL + DpiBuiltInStrategies.lines + bundled).distinct().size, offered.size)
        assertEquals(StrategyPriority.ALL, offered.take(StrategyPriority.ALL.size))
    }

    @Test
    fun aDownloadedListThatDroppedThemStillOffersThem() {
        val downloaded = listOf("-d1 -s3+s -a1", "-o3 -d7 -a1")
        val offered = StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, emptyList(), downloaded))
        assertEquals(StrategyPriority.ALL, offered.take(StrategyPriority.ALL.size))
        assertEquals(DpiBuiltInStrategies.lines.size + downloaded.size + StrategyPriority.ALL.size, offered.size)
    }

    @Test
    fun theBonusGoesToUnknownAndGoodStrategiesOnly() {
        // Patch 91: the preset is the prior of the rating now; the bonus on top of a rating is 0.
        assertEquals(0, StrategyPriority.BONUS)
        assertEquals(0, StrategyPriority.bonus(a, null, StrategyPriority.WIFI))
        assertEquals(0, StrategyPriority.bonus(a, 50, StrategyPriority.WIFI))
        assertEquals(0, StrategyPriority.bonus(a, 49, StrategyPriority.WIFI))
        assertEquals(0, StrategyPriority.bonus("-d1", 90, StrategyPriority.WIFI))
        assertEquals(0, StrategyPriority.bonus(a, 90, emptyList()))
    }

    @Test
    fun withNoEvidenceThePriorityStrategiesAreTestedAndOfferedFirst() {
        val candidates = listOf("-x", "-y", b, "-z", a)
        val order = StrategyRank.order(candidates, emptyMap(), emptyMap(), StrategyPriority.WIFI)
        assertEquals(listOf(a, b, "-x", "-y", "-z"), order)
    }

    @Test
    fun withoutPriorityTheOrderIsTheOldOne() {
        val candidates = listOf("-x", "-y", b, "-z", a)
        assertEquals(candidates, StrategyRank.order(candidates, emptyMap(), emptyMap()))
    }

    @Test
    fun aPriorityStrategyNoLongerWinsAClosePair() {
        val ratings = mapOf("-x" to 90, a to 85, b to 70)
        val order = StrategyRank.order(listOf("-x", a, b), ratings, emptyMap(), StrategyPriority.WIFI)
        // Patch 91: no bonus any more, the order is the rating's (the preset acts through the prior of the rating).
        assertEquals(listOf("-x", a, b), order)
    }

    @Test
    fun aPriorityStrategyThatFailedSinksLikeAnyOther() {
        val tested = mapOf(a to StoredResult(a, 0, false, 0, 0, 0, 0, 1_000L))
        val ratings = mapOf("-x" to 60, a to 10)
        val order = StrategyRank.order(listOf(a, "-x", "-y"), ratings, tested, StrategyPriority.WIFI)
        assertEquals(listOf("-x", "-y", a), order)
    }

    @Test
    fun theChainAfterASearchFollowsTheRatingsNotThePriority() {
        val ratings = mapOf("-x" to 90, a to 85)
        val chain = StrategyRouter.afterSearch(
            ranked = listOf("-x", a),
            failed = emptySet(),
            ratings = ratings,
            proven = null,
            pinned = null,
            keepProven = false,
            fill = emptyList(),
            max = 6,
            priority = StrategyPriority.WIFI
        )
        assertEquals(listOf("-x", a), chain)
        val plain = StrategyRouter.afterSearch(listOf("-x", a), emptySet(), ratings, null, null, false, emptyList(), 6)
        assertEquals(listOf("-x", a), plain)
    }

    @Test
    fun aFailedPriorityStrategyIsDemotedInTheChain() {
        val ratings = mapOf("-x" to 60, a to 20)
        val chain = StrategyRouter.afterFailure(listOf(a, "-x"), a, ratings, StrategyPriority.WIFI)
        assertFalse(chain.first() == a)
    }
}
