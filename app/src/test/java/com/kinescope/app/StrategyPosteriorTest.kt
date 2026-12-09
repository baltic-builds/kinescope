package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 91: the Beta posterior behind every rating, the quarantine that grows, and the rules of the real-use memory. */
class StrategyPosteriorTest {
    private val day = MaintenanceSchedule.DAY_MS
    private val t0 = 1_000L * day
    private val prior = StrategyPosterior.DEFAULT

    private fun test(score: Int, at: Long = t0, passed: Boolean = true) = StoredResult(line = "-a", score = score, passed = passed, kbps = 0, loadPassed = 0, loadTotal = 0, handshakeMs = 0, at = at)

    @Test
    fun nothingKnownMeansNoRating() {
        assertNull(StrategyPosterior.rate(null, null, prior, t0))
    }

    @Test
    fun aGoodTestRatesAboveTheOfferLineAndABadOneBelow() {
        assertTrue(StrategyPosterior.rate(test(95), null, prior, t0)!! >= StrategyRating.ELIGIBLE)
        assertTrue(StrategyPosterior.rate(test(0, passed = false), null, prior, t0)!! < StrategyRating.ELIGIBLE)
    }

    @Test
    fun theLowerQuantileRanksProvenAboveLuckyAndMoreEvidenceRaisesTheRating() {
        val few = LearnedStrategy(2.0, 0.0, t0, t0)
        val many = LearnedStrategy(12.0, 0.0, t0, t0)
        assertTrue(StrategyPosterior.rate(null, many, prior, t0)!! > StrategyPosterior.rate(null, few, prior, t0)!!)
    }

    @Test
    fun evidenceFadesTowardsThePriorWithOneHalfLife() {
        val real = LearnedStrategy(10.0, 0.0, t0, t0)
        val now = StrategyPosterior.rate(null, real, prior, t0)!!
        val later = StrategyPosterior.rate(null, real, prior, t0 + 8 * day)!!
        val muchLater = StrategyPosterior.rate(null, real, prior, t0 + 160 * day)!!
        assertTrue(now > later && later > muchLater)
        assertTrue("faded to about the prior's own caution: $muchLater", muchLater <= 40)
    }

    @Test
    fun theEvidenceCapLetsABreakBeHeardAfterHundredsOfSuccesses() {
        val ev = StrategyPosterior.evidence(null, LearnedStrategy(300.0, 0.0, t0, t0), t0)
        assertEquals(StrategyPosterior.EVIDENCE_CAP, ev.total, 1e-9)
        val broken = StrategyPosterior.evidence(null, LearnedStrategy(300.0, 6.0, t0, t0), t0)
        assertTrue(StrategyPosterior.mean(prior, broken) < StrategyPosterior.mean(prior, ev))
    }

    @Test
    fun aFailureCountsOnceInTheEvidenceButCostsInTheRanking() {
        val ok = LearnedStrategy(5.0, 0.0, t0, t0)
        val bad = LearnedStrategy(5.0, 2.0, t0, t0)
        assertTrue(StrategyPosterior.rate(null, bad, prior, t0)!! < StrategyPosterior.rate(null, ok, prior, t0)!!)
        assertEquals(2.0, StrategyPosterior.evidence(null, LearnedStrategy(0.0, 2.0, t0, t0), t0).bad, 1e-9)
    }

    @Test
    fun aPresetLineStartsHigherThanAnUnknownOneAndASiblingLendsItsFamilyTheEvidence() {
        // The same middling test result: the line of the preset starts from a better prior than one nobody vouches for.
        val tests = mapOf("-s2" to test(50).copy(line = "-s2"), "-d2" to test(50).copy(line = "-d2"))
        val ratings = StrategyRating.ratings(tests, emptyMap(), t0, preset = listOf("-s2"))
        assertNotNull(ratings["-d2"])
        assertTrue(ratings.getValue("-s2") > ratings.getValue("-d2"))
        val priors = StrategyPosterior.priors(
            mapOf("-s1" to StrategyPosterior.Evidence(0.0, 6.0), "-s9" to StrategyPosterior.Evidence(0.0, 0.1), "-d1" to StrategyPosterior.Evidence(6.0, 0.0)),
            emptyList()
        )
        assertTrue("a family that fails drags its unknown sibling down", priors.getValue("-s9").mean < 0.5)
        assertTrue(priors.getValue("-d1").mean == 0.5)
    }

    @Test
    fun theQuarantineGrowsWithEveryFailureInARowAndIsForgivenWithQuietDays() {
        assertEquals(10 * 60_000L, QuarantinePolicy.durationMs(1))
        assertEquals(30 * 60_000L, QuarantinePolicy.durationMs(2))
        assertEquals(2 * 60 * 60_000L, QuarantinePolicy.durationMs(3))
        assertEquals(6 * 60 * 60_000L, QuarantinePolicy.durationMs(4))
        assertEquals(6 * 60 * 60_000L, QuarantinePolicy.durationMs(40))
        assertEquals(3, QuarantinePolicy.level(3, t0, t0))
        assertEquals(1, QuarantinePolicy.level(3, t0 - 5 * day, t0))
        assertEquals(2, QuarantinePolicy.level(3, t0 - day, t0))
        assertEquals(1, QuarantinePolicy.level(0, t0, t0))
    }

    @Test
    fun aLongVideoCountsOneSuccessPer30MinutesAndAFailureStreakResetsOnSuccess() {
        var m = StrategyMemory.record(emptyMap(), "-a", StrategyOutcome.REAL_OK, t0)
        for (i in 1..20) m = StrategyMemory.record(m, "-a", StrategyOutcome.REAL_OK, t0 + i * 60_000L)
        assertEquals(1.0, m.getValue("-a").okWeight, 0.05)
        m = StrategyMemory.record(m, "-a", StrategyOutcome.REAL_OK, t0 + 40 * 60_000L)
        assertEquals(2.0, m.getValue("-a").okWeight, 0.05)
        m = StrategyMemory.record(m, "-a", StrategyOutcome.SOFT_BAD, t0 + 41 * 60_000L)
        m = StrategyMemory.record(m, "-a", StrategyOutcome.SOFT_BAD, t0 + 42 * 60_000L)
        assertEquals(2, m.getValue("-a").badStreak)
        m = StrategyMemory.record(m, "-a", StrategyOutcome.REAL_OK, t0 + 43 * 60_000L)
        assertEquals(0, m.getValue("-a").badStreak)
    }

    @Test
    fun twoFailuresInARowOfAStrategyThatWasDoingWellCutItsPositiveEvidence() {
        var m: Map<String, LearnedStrategy> = mapOf("-a" to LearnedStrategy(12.0, 0.0, t0, t0, 0, 0L, t0))
        m = StrategyMemory.record(m, "-a", StrategyOutcome.REAL_BAD, t0 + 1_000L)
        assertEquals(12.0, m.getValue("-a").okWeight, 0.01)
        m = StrategyMemory.record(m, "-a", StrategyOutcome.REAL_BAD, t0 + 2_000L)
        assertEquals(3.0, m.getValue("-a").okWeight, 0.01)
        assertEquals(2, m.getValue("-a").badStreak)
    }

    @Test
    fun theStoredRowKeepsTheNewFieldsAndAnOldFiveColumnRowStillReads() {
        val m = mapOf("-a" to LearnedStrategy(1.5, 0.5, 10L, 20L, 3, 30L, 40L))
        assertEquals(m, StrategyMemory.parse(StrategyMemory.serialize(m)))
        val old = StrategyMemory.parse("-b\t2.0\t1.0\t10\t20")
        assertEquals(LearnedStrategy(2.0, 1.0, 10L, 20L, 0, 0L, 20L), old.getValue("-b"))
        assertFalse(StrategyMemory.parse("-c\t1\t1\t1\t1\t-3\t0\t0").containsKey("-c"))
    }
}
