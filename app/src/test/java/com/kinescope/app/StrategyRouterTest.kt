package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Test

/** Patch 53: what the router makes of a search, a success, a failure and a connection that has no chain. */
class StrategyRouterTest {
    private val ranked = listOf("r1", "r2", "r3")

    @Test
    fun aSearchChainIsOrderedByTheConnectionsRatingsNotOnlyBySearchRank() {
        // r3 has been carrying real traffic on this connection and is rated higher than the search ranked it.
        val ratings = mapOf("r1" to 80, "r2" to 70, "r3" to 90)
        val chain = StrategyRouter.afterSearch(ranked, emptySet(), ratings, null, null, false, emptyList(), 6)
        assertEquals(listOf("r3", "r1", "r2"), chain)
    }

    @Test
    fun aStrategyRatedWellOnThisConnectionJoinsEvenWhenTheSearchDidNotRankIt() {
        val ratings = mapOf("r1" to 80, "old" to 85)
        val chain = StrategyRouter.afterSearch(ranked, emptySet(), ratings, null, null, false, emptyList(), 6)
        assertEquals(listOf("old", "r1", "r2", "r3"), chain)
    }

    @Test
    fun aStrategyThatFailedThisSearchStaysOutWhateverItsOlderRating() {
        val ratings = mapOf("r1" to 80, "old" to 85)
        val chain = StrategyRouter.afterSearch(ranked, setOf("old"), ratings, null, null, false, emptyList(), 6)
        assertEquals(ranked, chain)
    }

    @Test
    fun aStrategyRatedBelowTheLineIsNotAddedFromTheRecord() {
        val ratings = mapOf("r1" to 80, "weak" to 30)
        val chain = StrategyRouter.afterSearch(ranked, emptySet(), ratings, null, null, false, emptyList(), 6)
        assertEquals(ranked, chain)
    }

    @Test
    fun theWinnerLeadsAndTheOthersFollowByRating() {
        val chain = listOf("a", "b", "c", "d")
        val ratings = mapOf("a" to 60, "b" to 70, "c" to 65, "d" to 90)
        assertEquals(listOf("c", "d", "b", "a"), StrategyRouter.afterSuccess(chain, "c", ratings, 6))
    }

    @Test
    fun aFailureMovesTheLoserBelowTheStrategiesRatedHigherThanItNow() {
        val chain = listOf("a", "b", "c")
        // a had tested best but has just failed for real: its rating fell to 66, between b (80) and c (60).
        val ratings = mapOf("a" to 66, "b" to 80, "c" to 60)
        assertEquals(listOf("b", "a", "c"), StrategyRouter.afterFailure(chain, "a", ratings))
    }

    @Test
    fun aConnectionWithoutAChainStartsFromTheOthersAndOwnChainIsNeverReplaced() {
        val other = listOf("w1", "w2", "w3", "w4", "w5", "w6", "w7")
        assertEquals(other.take(6), StrategyRouter.seed(emptyList(), other, 6))
        assertEquals(listOf("m1"), StrategyRouter.seed(listOf("m1"), other, 6))
        assertEquals(emptyList<String>(), StrategyRouter.seed(emptyList(), emptyList(), 6))
    }

    @Test
    fun aStrategyWithNoRatingSitsInTheMiddle() {
        val score = StrategyRouter.scorer(mapOf("a" to 100))
        assertEquals(1.0, score("a"), 1e-9)
        assertEquals(0.5, score("unknown"), 1e-9)
    }
}

/** Kinescope 001: negative evidence is bounded independently of recovery. */
class EvidenceWindow001Test {
    private val now = 10L * EvidenceWindow001.DAY_MS

    @org.junit.Test
    fun twoHardFailuresAreTheDailyLimit() {
        val line = StrategyPriority.WIFI.first()
        val first = EvidenceWindow001.decide(emptyList(), line, false, now)
        val second = EvidenceWindow001.decide(first.entries, line, false, now + 1)
        val third = EvidenceWindow001.decide(second.entries, line, false, now + 2)

        org.junit.Assert.assertTrue(first.record)
        org.junit.Assert.assertTrue(second.record)
        org.junit.Assert.assertFalse(third.record)
        org.junit.Assert.assertTrue(third.capped)
        org.junit.Assert.assertEquals(10, third.entries.sumOf { it.units })
    }

    @org.junit.Test
    fun fiveWeakFailuresHaveTheSameMaximumWeight() {
        val line = StrategyPriority.MOBILE.first()
        var entries = emptyList<EvidenceWindow001.Entry>()
        repeat(5) { index ->
            val decision = EvidenceWindow001.decide(entries, line, true, now + index)
            org.junit.Assert.assertTrue(decision.record)
            entries = decision.entries
        }
        val sixth = EvidenceWindow001.decide(entries, line, true, now + 10)
        org.junit.Assert.assertFalse(sixth.record)
        org.junit.Assert.assertTrue(sixth.capped)
    }

    @org.junit.Test
    fun evidenceExpiresAndClockReversalDoesNotFreezeTheRecord() {
        val line = StrategyPriority.WIFI.first()
        val previous = listOf(
            EvidenceWindow001.Entry(line, now - EvidenceWindow001.DAY_MS, 5),
            EvidenceWindow001.Entry(line, now + 100_000L, 5)
        )
        val decision = EvidenceWindow001.decide(previous, line, false, now)
        org.junit.Assert.assertTrue(decision.record)
        org.junit.Assert.assertEquals(1, decision.entries.size)
    }

    @org.junit.Test
    fun aBurstAcrossIndependentFamiliesDoesNotAddAnotherNegativeMark() {
        val all = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct()
            .distinctBy { StrategyCluster.key(it) }

        org.junit.Assert.assertTrue(all.size >= 3)

        val fourth = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct()
            .first { it !in all.take(3) }

        val previous = all.take(3).mapIndexed { index, line ->
            EvidenceWindow001.Entry(line, now - 1_000L - index, 5)
        }

        val decision = EvidenceWindow001.decide(previous, fourth, false, now)
        org.junit.Assert.assertTrue(decision.commonMode)
        org.junit.Assert.assertFalse(decision.record)
        org.junit.Assert.assertEquals(0, decision.entries.last().units)
    }

    @org.junit.Test
    fun unrelatedOldFailuresDoNotFormABurst() {
        val lines = (StrategyPriority.ALL + DpiBuiltInStrategies.lines)
            .distinct().take(5)
        val previous = lines.take(4).map {
            EvidenceWindow001.Entry(it, now - EvidenceWindow001.BURST_MS - 1, 5)
        }
        val decision = EvidenceWindow001.decide(previous, lines.last(), false, now)
        org.junit.Assert.assertFalse(decision.commonMode)
        org.junit.Assert.assertTrue(decision.record)
    }

    @org.junit.Test
    fun persistedWindowIgnoresCorruptRows() {
        val line = StrategyPriority.WIFI.first()
        val expected = listOf(EvidenceWindow001.Entry(line, now, 5))
        val encoded = EvidenceWindow001.serialize(expected)
        val decoded = EvidenceWindow001.parse(
            "bad\n0\t5\tinvalid\n$encoded\nbroken",
            now
        )
        org.junit.Assert.assertEquals(expected, decoded)
    }

    @org.junit.Test
    fun successDoesNotEraseTheDailyEvidenceBudget() {
        val line = StrategyPriority.WIFI.first()
        val previous = listOf(
            EvidenceWindow001.Entry(line, now - 2, 5),
            EvidenceWindow001.Entry(line, now - 1, 5),
            EvidenceWindow001.Entry(line, now, 0)
        )
        val cleaned = EvidenceWindow001.afterSuccess(previous, line)
        org.junit.Assert.assertEquals(2, cleaned.size)
        org.junit.Assert.assertTrue(
            EvidenceWindow001.decide(cleaned, line, false, now + 1).capped
        )
    }
}
