package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 78, simplified in patch 88: the one record of the strategies: how many times each worked and how many times it did not. */
class StrategyShareTest {
    private fun entry(
        line: String, net: String = "wifi", tests: Int = 0, testOk: Int = 0, realOk: Int = 0, realBad: Int = 0, softBad: Int = 0, usedMs: Long = 0L
    ) = LedgerEntry(net = net, line = line, tests = tests, testOk = testOk, realOk = realOk, realBad = realBad, softBad = softBad, usedMs = usedMs)

    private fun ledger(vararg entries: LedgerEntry): Map<String, LedgerEntry> = entries.associateBy { StrategyLedger.key(it.net, it.line) }

    @Test
    fun okCountsWorkingTestsAndRealUseAndFailCountsEverythingThatDidNotWork() {
        val e = entry("-a", tests = 5, testOk = 3, realOk = 4, realBad = 2, softBad = 1)
        assertEquals(7, StrategyShare.ok(e))
        assertEquals(5, StrategyShare.fail(e)) // 2 failed tests + 2 real failures + 1 stall
        assertEquals(12, StrategyShare.total(e))
    }

    @Test
    fun aLineIsTheClassTheTwoCountsAndTheWholeStrategy() {
        assertEquals("net=wifi ok=7 fail=5 s=-d1 -s1+s", StrategyShare.line(entry("-d1 -s1+s", tests = 5, testOk = 3, realOk = 4, realBad = 2, softBad = 1)))
    }

    @Test
    fun theRecordListsEveryStrategyWifiFirstAndTheMostSuccessfulFirst() {
        val text = StrategyShare.build(
            "#kinescope-strategies-share fmt=3 dev=test",
            ledger(
                entry("-m", net = "mobile", tests = 2, testOk = 2),
                entry("-low", tests = 4, testOk = 1),
                entry("-top", tests = 6, testOk = 5),
                entry("-none", tests = 3, testOk = 0)
            )
        )
        val lines = text.trimEnd().lines()
        assertEquals("#kinescope-strategies-share fmt=3 dev=test", lines[0])
        assertTrue(lines[1].startsWith("#legend "))
        assertEquals("#summary strategies=4 ok=8 fail=7", lines[2])
        assertEquals(
            listOf("net=wifi ok=5 fail=1 s=-top", "net=wifi ok=1 fail=3 s=-low", "net=wifi ok=0 fail=3 s=-none", "net=mobile ok=2 fail=0 s=-m"),
            lines.drop(3)
        )
    }

    @Test
    fun aStrategyThatOnlyRanIsLeftOutAndAnEmptyRecordSaysSo() {
        assertTrue(StrategyShare.build("#h", ledger(entry("-used", usedMs = 60_000L))).contains("#empty"))
        assertTrue(StrategyShare.build("#h", emptyMap()).contains("#summary strategies=0 ok=0 fail=0"))
        assertFalse(StrategyShare.LEGEND.contains('\n'))
    }
}
