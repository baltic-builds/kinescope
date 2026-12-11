package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 93: a check that finds almost nothing across many families is not a verdict on the strategies (`OutageGuard`). */
class OutageGuardTest {
    // Real lines from the mobile `kinescope-strategies` report of 2026-12-10 (several families).
    private val lines = listOf(
        "-d1", "-d1 -d3+s -s5+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r6", "-d1 -s3+s -a1", "-d7 -a1",
        "-f-1 -S", "-f-1 -a1", "-f-1 -t8", "-n {sni} -Qr -f-1 -r1+s -a1", "-n {sni} -Qr -m2 -f-1 -a1",
        "-o1 -d1", "-o1 -r-5+se -a1", "-o1 -s4 -s6 -a1", "-o3 -d7 -a1", "-q1 -r25+s -a1", "-q3 -d7",
        "-r1+s -s1+s", "-r8 -o2 -s7 -q4+s -a1", "-s1+s -d3+s", "-s4+s -r9+s -a1", "-s4+s -r9+s -Qr -n {sni} -S -a1",
        "-s5+s -s35+s -m3 -a1", "-r5+s -s25+s -a1", "-d5+sm -t4 -a1", "-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1"
    )

    private fun result(line: String, works: Boolean) =
        StrategyResult(line, started = true, passed = if (works) 3 else 0, total = 3, requiredPassed = works, deepOk = works)

    @Test
    fun theMobileReportShapeIsAnOutage() {
        val results = lines.mapIndexed { i, line -> result(line, works = i == 18) }
        assertTrue(lines.size >= OutageGuard.MIN_TESTED)
        assertTrue(lines.map { StrategyCluster.key(it) }.distinct().size >= OutageGuard.MIN_FAMILIES)
        assertTrue(OutageGuard.isOutage(results))
    }

    @Test
    fun theWifiReportShapeIsNot() {
        val results = lines.mapIndexed { i, line -> result(line, works = i % 4 == 0) }
        assertFalse(OutageGuard.isOutage(results))
    }

    @Test
    fun aSmallRefreshIsNeverAnOutage() {
        assertFalse(OutageGuard.isOutage(lines.take(OutageGuard.MIN_TESTED - 1).map { result(it, works = false) }))
    }

    @Test
    fun oneBrokenFamilyIsNotADeadNetwork() {
        val sameFamily = (1..30).map { result("-d$it -a1", works = false) }
        assertEquals(1, sameFamily.map { StrategyCluster.key(it.line) }.distinct().size)
        assertFalse(OutageGuard.isOutage(sameFamily))
    }

    @Test
    fun resultsThatNeverReachedTheHostAreNotCounted() {
        val faults = lines.map { StrategyResult(it, started = true, passed = 0, total = 3, connectFaults = 3) }
        assertTrue(faults.all { it.connectFault })
        assertFalse(OutageGuard.isOutage(faults))
    }

    @Test
    fun onlyWhatWorkedIsRecordedFromAnOutage() {
        val results = lines.mapIndexed { i, line -> result(line, works = i == 18) }
        assertEquals(listOf(lines[18]), OutageGuard.recordable(results).map { it.line })
    }
}
