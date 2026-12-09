package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 91: the family key ignores numbers and keeps the methods and three flags. */
class StrategyClusterTest {
    @Test
    fun numbersDoNotChangeTheFamily() {
        assertEquals(StrategyCluster.key("-s1 -d3 -a1"), StrategyCluster.key("-s5 -d12 -a1"))
        assertEquals(StrategyCluster.key("-f-200 -t8"), StrategyCluster.key("-f-30 -t5"))
        assertEquals("s", StrategyCluster.key("-s1 -d3"))
    }

    @Test
    fun theMethodSetTheFlagsAndTheStepBucketSeparateFamilies() {
        val split = StrategyCluster.key("-s1")
        assertNotEquals(split, StrategyCluster.key("-d1"))
        assertNotEquals(split, StrategyCluster.key("-s1+s"))
        assertNotEquals(split, StrategyCluster.key("-s1 -At,r,s,c"))
        assertNotEquals(split, StrategyCluster.key("-s1 -Qr"))
        assertEquals("s+sni", StrategyCluster.key("-s1+s"))
        assertEquals("d+sni+auto", StrategyCluster.key("-d1 -s3+sm -f-200 -At,r,s,c"))
        assertEquals("?", StrategyCluster.key("-a1 -Mh"))
    }

    @Test
    fun theBundledListFallsIntoAFewDozenFamiliesAtMost() {
        val lines = java.io.File("src/main/assets/dpi_strategies_bundled.txt").readLines().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }
        val families = lines.map { StrategyCluster.key(it) }.toSet()
        assertTrue("families=${families.size}", families.size in 5..30)
        assertEquals(families.size, StrategyCluster.representatives(lines).size)
    }
}
