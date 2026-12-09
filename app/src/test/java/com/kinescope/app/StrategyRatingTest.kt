package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 53, rewritten in patch 91: one rating (the lower quantile of a Beta posterior) from the last test and from real use. */
class StrategyRatingTest {
    private val day = MaintenanceSchedule.DAY_MS
    private val t0 = 500L * day

    private fun test(line: String, score: Int, passed: Boolean = true, at: Long = t0) =
        StoredResult(line, if (passed) score else 0, passed, 0, 0, 0, 0, at)

    /** Outcomes 31 minutes apart, so that every success counts (a closer success adds nothing, see [StrategyMemory.OK_WINDOW_MS]). */
    private fun real(vararg outcomes: StrategyOutcome, at: Long = t0): LearnedStrategy? {
        var memory = emptyMap<String, LearnedStrategy>()
        outcomes.forEachIndexed { i, outcome -> memory = StrategyMemory.record(memory, "a", outcome, at + i * 31 * 60_000L) }
        return memory["a"]
    }

    @Test
    fun aStrategyNothingIsRecordedAboutHasNoRating() {
        assertNull(StrategyRating.rate(null, null, t0))
    }

    @Test
    fun aPassedTestIsOfferedAndAFailedOneIsNot() {
        assertTrue(StrategyRating.rate(test("a", 70), null, t0)!! >= StrategyRating.ELIGIBLE)
        assertTrue(StrategyRating.rate(test("a", 95), null, t0)!! > StrategyRating.rate(test("a", 70), null, t0)!!)
        assertTrue(StrategyRating.rate(test("a", 0, passed = false), null, t0)!! < 25)
    }

    @Test
    fun aTestFadesWithAHalfLifeOfEightDaysAndAnOldOneIsOnlyAHint() {
        val fresh = StrategyRating.rate(test("a", 90), null, t0)!!
        val later = StrategyRating.rate(test("a", 90), null, t0 + 8 * day)!!
        val old = StrategyRating.rate(test("a", 90), null, t0 + 365 * day)!!
        assertTrue(fresh > later && later > old)
        assertTrue("a year-old test no longer qualifies: $old", old < StrategyRating.ELIGIBLE)
    }

    @Test
    fun aFailedTestFadesToo() {
        val fresh = StrategyRating.rate(test("a", 0, passed = false), null, t0)!!
        val old = StrategyRating.rate(test("a", 0, passed = false), null, t0 + 140 * day)!!
        assertTrue(old >= fresh)
    }

    @Test
    fun realUseWithoutATestRisesWithEvidenceAndIsOfferedFromTheFirstSuccess() {
        val once = StrategyRating.rate(null, real(StrategyOutcome.REAL_OK), t0)!!
        val thrice = StrategyRating.rate(null, real(StrategyOutcome.REAL_OK, StrategyOutcome.REAL_OK, StrategyOutcome.REAL_OK), t0)!!
        assertTrue(once >= StrategyRating.ELIGIBLE)
        assertTrue(thrice > once)
    }

    @Test
    fun aFailureWithoutATestPutsAStrategyBelowTheLine() {
        assertTrue(StrategyRating.rate(null, real(StrategyOutcome.REAL_BAD), t0)!! < StrategyRating.ELIGIBLE)
    }

    @Test
    fun aGoodTestIsPulledDownByRepeatedRealFailures() {
        val fresh = test("a", 90)
        val none = StrategyRating.rate(fresh, null, t0)!!
        val one = StrategyRating.rate(fresh, real(StrategyOutcome.REAL_BAD), t0)!!
        val two = StrategyRating.rate(fresh, real(StrategyOutcome.REAL_BAD, StrategyOutcome.REAL_BAD), t0)!!
        val four = StrategyRating.rate(fresh, real(*Array(4) { StrategyOutcome.REAL_BAD }), t0)!!
        assertTrue(none > one && one > two && two > four)
        assertTrue(four < StrategyRating.ELIGIBLE)
    }

    @Test
    fun aPoorTestIsLiftedByRealSuccesses() {
        val weak = test("a", 40)
        val none = StrategyRating.rate(weak, null, t0)!!
        val many = StrategyRating.rate(weak, real(*Array(9) { StrategyOutcome.REAL_OK }), t0)!!
        assertTrue(many > none + 20)
        assertTrue(many >= StrategyRating.ELIGIBLE)
    }

    @Test
    fun hundredsOfSuccessesCannotHideABreak() {
        var memory = emptyMap<String, LearnedStrategy>()
        for (i in 0 until 300) memory = StrategyMemory.record(memory, "a", StrategyOutcome.REAL_OK, t0 + i * 31 * 60_000L)
        val end = t0 + 300 * 31 * 60_000L
        val healthy = StrategyRating.rate(null, memory["a"], end)!!
        var broken = memory
        for (i in 1..3) broken = StrategyMemory.record(broken, "a", StrategyOutcome.REAL_BAD, end + i * 1_000L)
        assertTrue(StrategyRating.rate(null, broken["a"], end + 4_000L)!! < healthy - 15)
    }

    @Test
    fun ratingsCoverEveryStrategyWithATestOrARecordAndEligibleIsBestFirst() {
        val tests = listOf(test("a", 90), test("b", 10), test("c", 75)).associateBy { it.line }
        var memory = emptyMap<String, LearnedStrategy>()
        memory = StrategyMemory.record(memory, "d", StrategyOutcome.REAL_OK, t0)
        val ratings = StrategyRating.ratings(tests, memory, t0)
        assertEquals(setOf("a", "b", "c", "d"), ratings.keys)
        val eligible = StrategyRating.eligible(ratings)
        assertEquals("a", eligible.first())
        assertTrue("b" !in eligible && "c" in eligible && "d" in eligible)
    }
}
