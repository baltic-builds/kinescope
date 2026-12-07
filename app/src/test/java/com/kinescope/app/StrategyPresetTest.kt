package com.kinescope.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Patches 84-85: the preset (`StrategyPriority`: ten Wi-Fi lines, four mobile lines, cut from two testers' reports) and the exclusion list
 * (`StrategyDenylist`: ten lines that never worked in either report). The evidence table is in STRATEGY_ROUTER.md section 7f.
 */
class StrategyPresetTest {
    private val asset = listOf(
        File("src/main/assets/dpi_strategies_bundled.txt"),
        File("app/src/main/assets/dpi_strategies_bundled.txt")
    ).firstOrNull { it.exists() } ?: File("src/main/assets/dpi_strategies_bundled.txt")

    private val bundled get() = DpiStrategyParser.parseList(asset.readText())

    private fun offered(downloaded: List<String> = emptyList()): List<String> =
        StrategyDenylist.filter(StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled, downloaded)))

    @Test
    fun thePresetHasTenWifiAndFourMobileLinesAllAcceptedByTheStrictParser() {
        assertEquals(10, StrategyPriority.WIFI.size)
        assertEquals(4, StrategyPriority.MOBILE.size)
        assertEquals(StrategyPriority.WIFI.size, StrategyPriority.WIFI.distinct().size)
        assertEquals(StrategyPriority.MOBILE.size, StrategyPriority.MOBILE.distinct().size)
        for (line in StrategyPriority.ALL) assertTrue("rejected: $line", DpiStrategyParser.parse(line) is DpiStrategyParser.Parsed.Ok)
        assertEquals(StrategyPriority.WIFI, StrategyPriority.forClass(NetClass.WIFI))
        assertEquals(StrategyPriority.MOBILE, StrategyPriority.forClass(NetClass.MOBILE))
    }

    @Test
    fun theLinesThatWorkedOnBothClassesAreInBothPresets() {
        val both = StrategyPriority.WIFI.filter { it in StrategyPriority.MOBILE }
        assertEquals(2, both.size)
        assertEquals(both.toSet(), StrategyPriority.MOBILE.take(2).toSet())
    }

    @Test
    fun theExclusionListHasTenDistinctLinesAllAcceptedByTheStrictParser() {
        assertEquals(10, StrategyDenylist.LINES.size)
        assertEquals(10, StrategyDenylist.LINES.distinct().size)
        for (line in StrategyDenylist.LINES) assertTrue("rejected: $line", DpiStrategyParser.parse(line) is DpiStrategyParser.Parsed.Ok)
    }

    @Test
    fun noPresetLineIsExcluded() {
        assertTrue(StrategyPriority.ALL.none { it in StrategyDenylist.LINES })
    }

    @Test
    fun thePresetLeadsWhatIsOfferedAndNoExcludedLineIsOffered() {
        val list = offered()
        assertEquals(StrategyPriority.ALL, list.take(StrategyPriority.ALL.size))
        assertTrue(list.none { it in StrategyDenylist.LINES })
        assertEquals(list.size, list.distinct().size)
    }

    @Test
    fun aDownloadedListCannotBringAnExcludedLineBackOrTakeAPresetLineAway() {
        val downloaded = listOf("-x1", StrategyDenylist.LINES[0], "-x2", StrategyDenylist.LINES[5])
        val list = offered(downloaded)
        assertTrue(list.none { it in StrategyDenylist.LINES })
        assertTrue(list.containsAll(listOf("-x1", "-x2")))
        assertEquals(StrategyPriority.ALL, list.take(StrategyPriority.ALL.size))
    }

    @Test
    fun theFilterKeepsAnExcludedLineThatIsInTheKeepSet() {
        val line = StrategyDenylist.LINES[0]
        assertEquals(listOf("-x", line), StrategyDenylist.filter(listOf("-x", line), keep = listOf(line)))
        assertEquals(listOf("-x"), StrategyDenylist.filter(listOf("-x", line)))
    }

    @Test
    fun theOfferedListIsShorterThanBeforeByTheExcludedLinesThatWereOnIt() {
        val before = (StrategyPriority.ALL + DpiBuiltInStrategies.lines + bundled).distinct()
        val after = offered()
        assertEquals(before.size - before.count { it in StrategyDenylist.LINES }, after.size)
        assertTrue(after.size < before.size)
    }

    @Test
    fun aFreshInstallSeedsItsStartingChainFromThePreset() {
        val candidates = offered()
        val wifi = StrategyRouter.untestedSeed(candidates, StrategyPriority.forClass(NetClass.WIFI), ChainPlanner.MAX_CHAIN)
        assertEquals(StrategyPriority.WIFI.take(ChainPlanner.MAX_CHAIN), wifi)
        val mobile = StrategyRouter.untestedSeed(candidates, StrategyPriority.forClass(NetClass.MOBILE), ChainPlanner.MAX_CHAIN)
        assertEquals(ChainPlanner.MAX_CHAIN, mobile.size)
        assertEquals(StrategyPriority.MOBILE, mobile.take(StrategyPriority.MOBILE.size))
    }

    @Test
    fun withNoEvidenceEachClassTestsItsOwnPresetFirst() {
        val candidates = offered()
        for (cls in NetClass.entries) {
            val preset = StrategyPriority.forClass(cls)
            assertEquals(preset, StrategyRank.order(candidates, emptyMap(), emptyMap(), preset).take(preset.size))
        }
    }

    @Test
    fun evidenceStillBeatsThePreset() {
        val leader = StrategyPriority.WIFI[0]
        val ratings = mapOf("-x" to 95, leader to 60)
        val order = StrategyRank.order(listOf(leader, "-x"), ratings, emptyMap(), StrategyPriority.WIFI)
        assertEquals(listOf("-x", leader), order)
        assertFalse(StrategyPriority.bonus(leader, 49, StrategyPriority.WIFI) > 0)
    }
}
