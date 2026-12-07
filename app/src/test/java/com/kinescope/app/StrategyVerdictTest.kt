package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 85: the best/worst rule and the marks it adds to the strategy report. */
class StrategyVerdictTest {
    private fun e(
        line: String = "-x", net: String = "wifi", tests: Int = 0, testOk: Int = 0, realOk: Int = 0, realBad: Int = 0, softBad: Int = 0
    ) = LedgerEntry(net = net, line = line, tests = tests, testOk = testOk, realOk = realOk, realBad = realBad, softBad = softBad)

    @Test
    fun theLowerBoundPrefersEvidenceToALuckyStreak() {
        // eight tests of eight and one real use (weighted 10 of 10) against two of two: both are 100%, only the first is a safe bet.
        assertEquals(0.788, StrategyVerdict.lowerBound(e(tests = 8, testOk = 8, realOk = 1)), 0.002)
        assertEquals(0.527, StrategyVerdict.lowerBound(e(tests = 3, testOk = 3)), 0.002)
        assertTrue(StrategyVerdict.lowerBound(e(tests = 2, testOk = 2)) < 0.5)
        assertEquals(0.0, StrategyVerdict.lowerBound(e()), 0.0)
        assertEquals(78, StrategyVerdict.lowerPercent(e(tests = 8, testOk = 8, realOk = 1)))
    }

    @Test
    fun aRealUseCountsDoubleAndAStallHalfAFailure() {
        assertEquals(5, StrategyVerdict.weightedOk(e(tests = 3, testOk = 3, realOk = 1)))
        assertEquals(3.5, StrategyVerdict.weightedAttempts(e(tests = 3, testOk = 3, softBad = 1)), 0.0)
    }

    @Test
    fun theVerdicts() {
        assertEquals(Verdict.NONE, StrategyVerdict.of(e()))
        assertEquals(Verdict.TOP, StrategyVerdict.of(e(tests = 3, testOk = 3)))
        assertEquals(Verdict.NONE, StrategyVerdict.of(e(tests = 2, testOk = 0)))
        assertEquals(Verdict.OUT, StrategyVerdict.of(e(tests = 3, testOk = 0)))
        assertEquals(Verdict.OUT, StrategyVerdict.of(e(tests = 1, testOk = 0, realBad = 2)))
        // two of two is real but too little for TOP: good rate, so OK
        assertEquals(Verdict.OK, StrategyVerdict.of(e(tests = 2, testOk = 2)))
        assertEquals(Verdict.MIXED, StrategyVerdict.of(e(tests = 10, testOk = 5)))
        // one success keeps a strategy out of OUT however often it failed
        assertEquals(Verdict.MIXED, StrategyVerdict.of(e(tests = 9, testOk = 1)))
    }

    @Test
    fun theListTagsAreTheAppsOwnLists() {
        assertEquals("preset", StrategyVerdict.listTag(StrategyPriority.ALL.first()))
        assertEquals("excluded", StrategyVerdict.listTag(StrategyDenylist.LINES.first()))
        assertEquals(null, StrategyVerdict.listTag("-d1 -s999"))
    }

    @Test
    fun marksOnlyShowTopOutAndTags() {
        assertEquals("", StrategyVerdict.marks(e(tests = 10, testOk = 5)))
        assertEquals(" v=top", StrategyVerdict.marks(e(tests = 3, testOk = 3)))
        assertEquals(" v=out", StrategyVerdict.marks(e(tests = 3)))
        val preset = StrategyPriority.ALL.first()
        assertEquals(" v=top tag=preset", StrategyVerdict.marks(e(line = preset, tests = 3, testOk = 3)))
        assertEquals(" tag=preset", StrategyVerdict.marks(e(line = preset, tests = 10, testOk = 5)))
    }

    @Test
    fun anExcludedLineThatWorkedShowsAsAConflict() {
        val excluded = StrategyDenylist.LINES.first()
        assertEquals(" v=top tag=excluded", StrategyVerdict.marks(e(line = excluded, tests = 4, testOk = 4)))
    }

    @Test
    fun theDigestListsTheBestAndTheWorstPerClassWifiFirst() {
        var ledger = mapOf<String, LedgerEntry>()
        fun put(x: LedgerEntry) { ledger = ledger + (StrategyLedger.key(x.net, x.line) to x) }
        put(e("-a", tests = 8, testOk = 8))
        put(e("-b", tests = 3, testOk = 3))
        put(e("-c", tests = 5, testOk = 0))
        put(e("-d", tests = 3, testOk = 0))
        put(e("-m", net = "mobile", tests = 4, testOk = 4))
        val lines = StrategyLedger.digest(ledger)
        assertEquals("#best net=wifi n=2 of 2", lines[0])
        assertTrue(lines[1].startsWith("net=wifi lb=") && lines[1].endsWith(" s=-a"))
        assertTrue(lines[2].endsWith(" s=-b"))
        assertEquals("#worst net=wifi n=2 of 2", lines[3])
        assertTrue(lines[4].endsWith(" s=-c")) // more failures first
        assertTrue(lines[5].endsWith(" s=-d"))
        assertEquals("#best net=mobile n=1 of 1", lines[6])
        assertEquals(8, lines.size)
    }

    @Test
    fun theDigestIsCappedAtFiveEach() {
        var ledger = mapOf<String, LedgerEntry>()
        for (i in 1..8) ledger = ledger + (StrategyLedger.key("wifi", "-g$i") to e("-g$i", tests = 6, testOk = 6))
        val lines = StrategyLedger.digest(ledger)
        assertEquals("#best net=wifi n=5 of 8", lines[0])
        assertEquals(6, lines.size)
    }

    @Test
    fun theShareLineCarriesTheTagOnlyWhenThereIsOne() {
        val plain = e("-d1 -s999", tests = 3, testOk = 3)
        assertEquals("net=wifi ok=3 fail=0 stall=0 rate=100% s=-d1 -s999", StrategyShare.line(plain))
        val preset = StrategyPriority.ALL.first()
        assertEquals("net=wifi ok=3 fail=0 stall=0 rate=100% tag=preset s=$preset", StrategyShare.line(e(preset, tests = 3, testOk = 3)))
    }
}
