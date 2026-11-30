package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 78: the good/bad list of the Logs screen (and its Windows twin) that people copy and send. */
class StrategyShareTest {
    private fun entry(
        line: String, net: String = "wifi", tests: Int = 0, testOk: Int = 0, realOk: Int = 0, realBad: Int = 0, softBad: Int = 0, usedMs: Long = 0L
    ) = LedgerEntry(net = net, line = line, tests = tests, testOk = testOk, realOk = realOk, realBad = realBad, softBad = softBad, usedMs = usedMs)

    private fun ledger(vararg entries: LedgerEntry): Map<String, LedgerEntry> = entries.associateBy { StrategyLedger.key(it.net, it.line) }

    @Test
    fun okCountsWorkingTestsAndRealUseAndFailCountsFailedTestsAndRealFailures() {
        val e = entry("-a", tests = 5, testOk = 3, realOk = 4, realBad = 2, softBad = 1)
        assertEquals(7, StrategyShare.ok(e))
        assertEquals(4, StrategyShare.fail(e)) // 2 failed tests + 2 real failures
        assertEquals(1, StrategyShare.stall(e))
        assertEquals(58, StrategyShare.rate(e)) // 7 of 12
    }

    @Test
    fun theThreeClasses() {
        assertEquals(ShareClass.GOOD, StrategyShare.classify(entry("-g", tests = 4, testOk = 4)))
        assertEquals(ShareClass.GOOD, StrategyShare.classify(entry("-g", tests = 10, testOk = 7)))
        assertEquals(ShareClass.MIXED, StrategyShare.classify(entry("-m", tests = 10, testOk = 6)))
        assertEquals(ShareClass.BAD, StrategyShare.classify(entry("-b", tests = 3, testOk = 0)))
        assertEquals(ShareClass.BAD, StrategyShare.classify(entry("-b", softBad = 2)))
    }

    @Test
    fun aStrategyWithNoAttemptsIsLeftOut() {
        assertNull(StrategyShare.classify(entry("-idle", usedMs = 600_000L)))
        val text = StrategyShare.build("#h", ledger(entry("-idle", usedMs = 600_000L)))
        assertTrue(text.contains("#empty"))
        assertFalse(text.contains("-idle"))
    }

    @Test
    fun theTextHasHeaderLegendSummaryAndTheGroupsInOrder() {
        val text = StrategyShare.build(
            "#kinescope-strategies-share fmt=1",
            ledger(
                entry("-good1", tests = 10, testOk = 10, realOk = 5),
                entry("-good2", tests = 4, testOk = 3),
                entry("-mixed", tests = 10, testOk = 5),
                entry("-bad1", tests = 6, testOk = 0, realBad = 2),
                entry("-bad2", tests = 1, testOk = 0),
                entry("-m", net = "mobile", tests = 2, testOk = 2)
            )
        )
        val lines = text.trimEnd().lines()
        assertEquals("#kinescope-strategies-share fmt=1", lines[0])
        assertTrue(lines[1].startsWith("#legend "))
        assertEquals("#summary good=3 mixed=1 bad=2 ok=25 fail=15 stall=0", lines[2])
        assertEquals("#good n=3", lines[3])
        // Wi-Fi before mobile; inside a class the better rate first
        assertTrue(lines[4].endsWith("s=-good1"))
        assertTrue(lines[5].endsWith("s=-good2"))
        assertEquals("net=mobile ok=2 fail=0 stall=0 rate=100% s=-m", lines[6])
        assertEquals("#mixed n=1", lines[7])
        assertTrue(lines[8].endsWith("s=-mixed"))
        // the strategy with more failures comes first among the bad ones
        assertEquals("#bad n=2", lines[9])
        assertTrue(lines[10].endsWith("s=-bad1"))
        assertTrue(lines[11].endsWith("s=-bad2"))
        assertEquals(12, lines.size)
    }

    @Test
    fun theStrategyIsTheLastThingOnItsLineSoListsCanBeMerged() {
        val e = entry("-d1 -s1+s -o1", tests = 3, testOk = 3)
        val line = StrategyShare.line(e)
        assertTrue(line.endsWith("s=-d1 -s1+s -o1"))
        assertEquals("net=wifi ok=3 fail=0 stall=0 rate=100% s=-d1 -s1+s -o1", line)
    }

    @Test
    fun theListCarriesNoAddressOrName() {
        val text = StrategyShare.build("#h", ledger(entry("-d1", tests = 2, testOk = 1)))
        assertFalse(text.contains("http"))
    }
}
