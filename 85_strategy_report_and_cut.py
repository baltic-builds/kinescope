#!/usr/bin/env python3
"""Patch 85 -- strategy lists recut from a second report, best/worst in the report itself, and a tool to cut the lists from reports.

Apply AFTER patch 84 (it chains onto 84's exact text and says so when 84 is missing).

WHAT
  * Router: `StrategyPriority` (the preset) and `StrategyDenylist` are recut from BOTH tester reports summed. The second report (201 strategies,
    380 tests, 44 with a success; its mobile tests pass) showed that patch 84's cut, made from one report whose mobile network failed
    almost everything, had put two WORKING lines on the exclusion list (`-o1 -f-1 -r-5+se -a1`, `-d1`). New rule: a line is excluded only
    when it never worked in any report. Preset: ten Wi-Fi lines, four mobile lines (seven new, three dropped).
  * Report (fmt=2): `StrategyVerdict` (new, shared with Windows) scores a strategy with the lower end of a Wilson interval over weighted
    attempts. The long report gets a `#best` / `#worst` digest under its summary (so a cut-off paste keeps it), rows may carry ` v=top|out`
    and ` tag=preset|excluded`, and the good/bad share list carries the tag.
  * Tool: `tools/strategy_cut.py` merges any number of reports (text, or a .docx they were pasted into), prints the best and worst per class,
    conflicts with the lists in StrategyRouter.kt, and Kotlin ready to paste; `tools/test_strategy_cut.py` tests it.
  * Tests: `StrategyVerdictTest` (new, also in shared-tests.txt), `StrategyPresetTest` / `StrategyPriorityTest` / `StrategyLedgerTest` updated.

HOW it stays safe to re-run: new files only when absent (a different existing file stops the patch); the file shipped by patch 84 is replaced
only when it is exactly 84's version; every other edit is an exact-match guarded replacement with a marker only the replacement contains.
"""
import hashlib
import os
import re
import sys

ROOT = os.getcwd()


def norm(text):
    return text.replace("\r\n", "\n").rstrip() + "\n"


def sha(text):
    return hashlib.sha256(norm(text).encode("utf-8")).hexdigest()[:16]


def path(rel):
    return os.path.join(ROOT, rel)


def read(rel):
    with open(path(rel), encoding="utf-8", newline="") as f:
        return f.read()


def write(rel, text):
    os.makedirs(os.path.dirname(path(rel)), exist_ok=True)
    with open(path(rel), "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def die(msg):
    sys.exit("PATCH 85 STOPPED: " + msg)


def new_file(rel, text):
    if os.path.exists(path(rel)):
        if sha(read(rel)) == sha(text):
            print("  = " + rel + " (already there)")
            return
        die(rel + " exists and differs from what this patch ships; not overwriting it")
    write(rel, norm(text))
    print("  + " + rel)


def rewrite(rel, old_hash, text):
    """Replace a file shipped by an earlier patch: only when it is exactly the expected old version (or already the new one)."""
    if not os.path.exists(path(rel)):
        die(rel + " is missing")
    have = sha(read(rel))
    if have == sha(text):
        print("  = " + rel + " (already new)")
    elif have == old_hash:
        write(rel, norm(text))
        print("  ~ " + rel)
    else:
        die(rel + " is neither the expected old version (" + old_hash + ") nor the new one; it was edited by hand. Send it and I will merge.")


def edit(rel, old, new, marker):
    """One exact-match replacement. [marker] occurs in [new] and nowhere in the old file, so 'already applied' is never a false positive."""
    text = read(rel)
    if marker in text:
        print("  = " + rel + " [" + marker[:40] + "] (already applied)")
        return
    if text.count(old) != 1:
        die(rel + ": anchor found " + str(text.count(old)) + " times (need exactly 1): " + old[:70].replace("\n", "\\n"))
    write(rel, text.replace(old, new))
    print("  ~ " + rel + " [" + marker[:40] + "]")


P84 = r'''internal object StrategyPriority {
    // Patch 84: the evidence behind each line is the table in STRATEGY_ROUTER.md ("The preset"). Several lines are the OLDER forms of lines
    // the community list has since changed (older auto triggers, older offset order): they are kept exactly as they were proven.

    /** Wi-Fi, the longest real use: 6 h 33 min, two successes, no failure. */
    private const val LONG_LADDER = "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1"

    /** Wi-Fi, the best test score of the report (77), no stall. */
    private const val SHORT_LADDER = "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1"

    /** Both classes: a test score of 70 on Wi-Fi and two real successes on mobile data. */
    private const val MIXED_ALL = "-r-1+s -o20+sm -s3:7+sm -d5:3+sm -f300+s -Qr -f-1 -a1"

    /** Wi-Fi, test score 61, no stall. */
    private const val LADDER_T12 = "-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r3"

    /** Wi-Fi, test score 61 (the first line of the patch-59 priority, kept). */
    private const val PLAIN_LADDER = "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1"

    /** Both classes: carried real traffic on each. */
    private const val OOB_SNI = "-o1 -r-5+se -a1 -At,r,s -d1 -n {sni} -Qr -f-1 -a1"

    /** The second line of the patch-59 priority: what the user's own ByeByeDPI runs on Wi-Fi. */
    private const val OWN_WIFI = "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1"

    /** Mobile data: one real success and one failure. */
    private const val TLSREC_SPLIT = "-r5+s -s25+s -a1 -At,r,s -s50 -r5+s -s50+s -a1"

    /** The Wi-Fi preset, best first. */
    val WIFI: List<String> = listOf(LONG_LADDER, SHORT_LADDER, MIXED_ALL, LADDER_T12, PLAIN_LADDER, OOB_SNI, OWN_WIFI)

    /**
     * The mobile preset, best first. Only three: every other strategy that was tested on mobile data failed (and the two Wi-Fi leaders
     * that were tested there failed too), so nothing else has earned a place.
     */
    val MOBILE: List<String> = listOf(MIXED_ALL, OOB_SNI, TLSREC_SPLIT)

    /** Every preset line of either class. */
    val ALL: List<String> = (WIFI + MOBILE).distinct()

    /** Points added to the rating of a priority strategy when strategies are put in order (the shown rating is not changed). */
    const val BONUS = 10

    /** The strategies that lead [cls] by default. */
    fun forClass(cls: NetClass): List<String> = if (cls == NetClass.WIFI) WIFI else MOBILE

    /** [BONUS] for a strategy of [priority] that is not rated below [StrategyRating.ELIGIBLE] ([rating] null = unknown), else 0. */
    fun bonus(line: String, rating: Int?, priority: Collection<String>): Int =
        if (line in priority && (rating ?: StrategyRating.NEUTRAL) >= StrategyRating.ELIGIBLE) BONUS else 0

    /** The strategies on offer with the preset first (Wi-Fi's, then mobile's); a preset line missing from [candidates] is added. */
    fun withPriority(candidates: List<String>): List<String> = (ALL + candidates).distinct()
}

/**
 * Patch 84: strategies that are no longer offered. Each of these ten failed every test on BOTH connection classes in the report the lists
 * come from (two or three failed tests each) and never carried real traffic; five of them are among the simplest, oldest built-in lines.
 * Less to test makes a refresh shorter, and a failed strategy no longer costs a test slot on every refresh.
 *
 * Deliberately narrow: only a strategy with failures on both classes qualifies (a mobile test failed for nearly everything in that report,
 * including strategies that carried real traffic there, so a mobile failure alone proves nothing); the preset is exempt ([filter]); a pin,
 * a stored chain and the stored ratings are not touched, so a strategy the user chose or one that earned a rating stays usable.
 * The list is a decision made from one tester's report: more reports may add to it or take from it.
 */
internal object StrategyDenylist {
    val LINES: List<String> = listOf(
        "-d1 -f-1 -S",
        "-q3 -d7",
        "-d1 -s1+s -r1+s -f-1 -t8 -a1",
        "-o1 -r1+s -s1+s -d3+s -a1",
        "-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1",
        "-o1 -f-1 -r-5+se -a1",
        "-d1 -f-1 -t8",
        "-d1",
        "-f-1 -t10 -Assl_err -f-1 -t5",
        "-d1 -Atorst -r1+s"
    )

    private val set = LINES.toSet()

    /** [candidates] without the excluded lines, except those in [keep] (the preset). */
    fun filter(candidates: List<String>, keep: Collection<String> = StrategyPriority.ALL): List<String> =
        candidates.filter { it !in set || it in keep }
}
'''
P85 = r'''internal object StrategyPriority {
    // Patch 85: cut by tools/strategy_cut.py from two testers' reports (STRATEGY_ROUTER.md 7f and 7g): per class, the strategies with the highest
    // lower confidence bound of their success rate, tests and real use together. The comment on a line is what the reports showed on that class.
    // Several lines are OLDER forms of lines the community list has since changed (-As, -At,r,s ...): they are kept exactly as they were proven.

    /** The Wi-Fi preset, best first. */
    val WIFI: List<String> = listOf(
        "-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1", // tests 8/8, real 1/0, stall 0
        "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 3/3, real 8/1, stall 1
        "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1", // tests 5/5, real 7/1, stall 1
        "-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1", // tests 6/6, real 0/0, stall 0
        "-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r3", // tests 4/4, real 0/0, stall 0
        "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1", // tests 0/0, real 2/0, stall 0
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 2/2, real 1/0, stall 0
        "-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1", // tests 4/4, real 0/0, stall 0
        "-o1 -r-5+se -a1", // tests 6/6, real 0/0, stall 2
        "-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -At,r,s,c -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1" // tests 3/3, real 0/0, stall 0
    )

    /** The mobile preset, best first. */
    val MOBILE: List<String> = listOf(
        "-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 1/1, real 4/0, stall 1
        "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1", // tests 2/3, real 2/0, stall 0
        "-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1", // tests 4/4, real 1/0, stall 2
        "-s4+s -r9+s -Qr -n {sni} -S -a1" // tests 3/3, real 0/0, stall 0
    )

    /** Every preset line of either class. */
    val ALL: List<String> = (WIFI + MOBILE).distinct()

    /** Points added to the rating of a priority strategy when strategies are put in order (the shown rating is not changed). */
    const val BONUS = 10

    /** The strategies that lead [cls] by default. */
    fun forClass(cls: NetClass): List<String> = if (cls == NetClass.WIFI) WIFI else MOBILE

    /** [BONUS] for a strategy of [priority] that is not rated below [StrategyRating.ELIGIBLE] ([rating] null = unknown), else 0. */
    fun bonus(line: String, rating: Int?, priority: Collection<String>): Int =
        if (line in priority && (rating ?: StrategyRating.NEUTRAL) >= StrategyRating.ELIGIBLE) BONUS else 0

    /** The strategies on offer with the preset first (Wi-Fi's, then mobile's); a preset line missing from [candidates] is added. */
    fun withPriority(candidates: List<String>): List<String> = (ALL + candidates).distinct()
}

/**
 * Patch 84, recut in patch 85: strategies that are no longer offered. Each of these ten failed at least four tests in the two reports the lists
 * come from (summed over both classes and both reports), never worked once and never carried real traffic. Less to test makes a refresh shorter.
 * The first cut (patch 84, one report) excluded two lines that the second report showed working, so the rule is now: no success in ANY report.
 *
 * It is a one-way door: an excluded line is never offered, so it can never show new evidence. Re-cut with every new report (the tool lists
 * "excluded line worked" conflicts). The preset is exempt ([filter]); a pin, a stored chain and the stored ratings are not touched.
 */
internal object StrategyDenylist {
    val LINES: List<String> = listOf(
        "-d1 -f-1 -t8", // 10 failed tests, no success
        "-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1", // 6 failed tests, no success
        "-d1 -s1+s -r1+s -f-1 -t8 -a1", // 5 failed tests, no success
        "-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1", // 5 failed tests, no success
        "-f-1 -t10 -Assl_err -f-1 -t5", // 5 failed tests, no success
        "-o1 -r1+s -s1+s -d3+s -a1", // 5 failed tests, no success
        "-n {sni} -f-1 -t8", // 5 failed tests, no success
        "-d1 -Atorst -r1+s", // 4 failed tests, no success
        "-d1 -f-1 -S", // 4 failed tests, no success
        "-o2 -O4 -a1 -At,r,s,c -s5 -o1+s -r20+s -a1" // 4 failed tests, no success
    )

    private val set = LINES.toSet()

    /** [candidates] without the excluded lines, except those in [keep] (the preset). */
    fun filter(candidates: List<String>, keep: Collection<String> = StrategyPriority.ALL): List<String> =
        candidates.filter { it !in set || it in keep }
}
'''
KDOC84 = r''' * Patch 59, widened in patch 84 ("the preset"): strategies that lead a connection class by default, before the app has learned anything
 * about them: seven for Wi-Fi and three for mobile data, each with real evidence from a tester's report, always on offer even when a
 * downloaded list dropped them. A priority is a PRIOR, not a verdict: evidence beats it.
'''
KDOC85 = r''' * Patch 59, widened in patch 84 and recut in patch 85 ("the preset"): strategies that lead a connection class by default, before the app has learned anything
 * about them: ten for Wi-Fi and four for mobile data, each with real evidence from a tester's report, always on offer even when a
 * downloaded list dropped them. A priority is a PRIOR, not a verdict: evidence beats it.
'''
PRESET_TEST84_HASH = "67cd234b14636348"
PRESET_TEST85 = r'''package com.kinescope.app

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
'''
SEC7F84 = r'''## 7f. The preset and the exclusion list (patch 84)

Source: one tester's `kinescope-strategies` report (app 0.14.0, OnePlus A5000, one Wi-Fi network and one mobile network): 108 strategies seen, 125 tests, 9 successes, **7 distinct strategies with any success**. Every one of the roughly 90 tests on the mobile network failed, while three strategies that were never tested there carried real traffic.

**The preset** is `StrategyPriority` (the patch-59 priority, widened): seven Wi-Fi lines and three mobile lines, best first, each with evidence. It is always on offer (`withPriority` adds a line a downloaded list dropped; four of the seven are already gone from upstream's list), it is tested first, wins ties among strategies nothing is known about, gets the +10 bonus while rated 50 or more, and is the untested starting chain of a fresh install (`seedStartingChains`). Evidence beats it. Several lines are older forms of lines upstream has since changed (`-As`, `-At,r,s`, the old offset order); they are kept exactly as they were proven.

| Line (short) | Wi-Fi | Mobile |
|---|---|---|
| Long ladder, `...-r1+s -S -a1 -As ...` | real 2 ok, 0 bad, 6 h 33 min | not in the report |
| Short ladder `-d1 -s4 -d8 ...-d20+s -a1` | test 77 | test failed (0/2) |
| Mixed `-r-1+s -o20+sm -s3:7+sm ...-f300+s -Qr -f-1 -a1` | test 70, 1 stall | real 2 ok, 1 bad, 2 stalls |
| Ladder `-d1 -d3+s ...-a1 -t12 -At,r,s,c -r3` | test 61 | not in the report |
| Plain ladder `-d1 -s1+s -d3+s ...-d35+s -a1` | test 61, 1 stall | test failed (0/1) |
| OOB + SNI `-o1 -r-5+se -a1 -At,r,s -d1 -n {sni} -Qr -f-1 -a1` | real 1 ok, 1 stall | real 1 ok, 5 stalls |
| Own ByeByeDPI line `-d1 -s1+s -d1+s -s3+s ...` (patch 59, on the user's word) | not in the report | test failed (0/1) |
| `-r5+s -s25+s -a1 -At,r,s -s50 -r5+s -s50+s -a1` | not in the report | real 1 ok, 1 bad, 4 stalls |

Wi-Fi order: the long real use first, then tests; mobile has only three entries because nothing else earned one.

**The exclusion list** is `StrategyDenylist`: ten lines that failed every test on BOTH classes (two or three failed tests each), had no success anywhere and never carried real traffic. `DpiStrategyStore.candidates` drops them (the preset is exempt), so checks and refreshes skip them and a downloaded list cannot bring them back. A pin, a stored chain and the stored ratings are not touched. Deliberately narrow: a mobile failure alone proves nothing (see below). Ties at two failed tests were broken by stalls, then by being one of the oldest built-in lines.

**Open question, not fixed here:** all mobile tests failed while real use worked on three untested lines. Either the mobile network really blocks every test host the test needs, or the test is too strict for mobile data. A failed test gives a rating near 0, which sinks a strategy and can freeze it for 75 days (section 5, `StrategyRank.frozen`); if the test is too strict, good mobile strategies are being frozen. Read the mobile test's verdict rules before trusting a mobile test.

**The bundled snapshot** is upstream's list at commit 6a722c9 (2026-11-24, "Fix split cancel, offsets order and syntax errors"): about half of its lines differ from the 2026-11-03 snapshot, 59 distinct lines (upstream lists one twice).

'''
SEC7F85 = r'''## 7f. The preset and the exclusion list (patches 84-85)

Sources: two testers' `kinescope-strategies` reports. Report 1 (one Wi-Fi and one mobile network): 108 strategies, 125 tests, 7 strategies with any success, and almost every test on the mobile network failed. Report 2 (a long-running install, 2026-11-03 to 2026-12-04): 201 strategies, 380 tests, 44 strategies with a success, and the mobile tests PASSED there (a good share of the mobile lines worked), so report 1's mobile failures were that network, not a broken test.

**The preset** is `StrategyPriority`: ten Wi-Fi lines and four mobile lines, best first, cut by `tools/strategy_cut.py` (section 7g) from both reports summed. It is always on offer (`withPriority` adds a line a downloaded list dropped; several proven lines are older forms that upstream has since changed), it is tested first, wins ties among strategies nothing is known about, gets the +10 bonus while rated 50 or more, and is the untested starting chain of a fresh install (`seedStartingChains`). Evidence beats it. What each line showed on its class:

Wi-Fi:

1. tests 8/8, real 1/0, stall 0: `-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1`
2. tests 3/3, real 8/1, stall 1: `-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
3. tests 5/5, real 7/1, stall 1: `-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1`
4. tests 6/6, real 0/0, stall 0: `-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1`
5. tests 4/4, real 0/0, stall 0: `-d1 -d3+s -s6+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r3`
6. tests 0/0, real 2/0, stall 0: `-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -As -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1`
7. tests 2/2, real 1/0, stall 0: `-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
8. tests 4/4, real 0/0, stall 0: `-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1`
9. tests 6/6, real 0/0, stall 2: `-o1 -r-5+se -a1`
10. tests 3/3, real 0/0, stall 0: `-d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -r1+s -S -a1 -At,r,s,c -d1 -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -S -a1`

Mobile:

1. tests 1/1, real 4/0, stall 1: `-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
2. tests 2/3, real 2/0, stall 0: `-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1`
3. tests 4/4, real 1/0, stall 2: `-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1`
4. tests 3/3, real 0/0, stall 0: `-s4+s -r9+s -Qr -n {sni} -S -a1`

Compared with patch 84's cut: seven lines are new (among them the fixed successor of the user's own Wi-Fi line, `-d1 -s1+s -d2+s ...`, which is the best mobile strategy of both reports), three dropped out because the second report did not back them (`-r-1+s -o20+sm ...`, and the older `-At,r,s` forms of the OOB+SNI and the tlsrec lines, whose current `-At,r,s,c` forms replaced them).

**The exclusion list** is `StrategyDenylist`: ten lines that failed at least four tests in the two reports together, never worked and never carried real traffic. `DpiStrategyStore.candidates` drops them (the preset is exempt), so checks and refreshes skip them and a downloaded list cannot bring them back. A pin, a stored chain and the stored ratings are not touched. The first cut (patch 84, one report) excluded two lines that report 2 showed working (`-o1 -f-1 -r-5+se -a1` on mobile, `-d1` on Wi-Fi); both are out of the list now. It is a one-way door (an excluded line is never offered, so it can never show new evidence): re-cut with every new report; the tool prints "excluded line worked" conflicts.

**The bundled snapshot** is upstream's list at commit 6a722c9 (2026-11-24, "Fix split cancel, offsets order and syntax errors"), 59 distinct lines.

## 7g. Cutting the lists from reports (patch 85)

**What a report says now.** `fmt=2`. Under the summary the long report has a digest: `#best net=wifi n=5 of 12` and `#worst ...` blocks (at most five lines per class and kind, `net=wifi lb=79 ok=9 fail=0 stall=0 tag=preset s=...`), so the best and the worst survive a paste that is cut short. Every row may end with ` v=top` or ` v=out` (only those two) and ` tag=preset` or ` tag=excluded` before ` s=`; the good/bad share list gets the tag too. `tag=excluded` together with `v=top` is a conflict: a line the app no longer offers worked on this device.

**The rule** (`StrategyVerdict`, the same numbers as the tool): the score `lb` is the lower end of a Wilson interval (z = 1.64, about 90%) of the success rate over weighted attempts: a real use counts twice a test, a weak failure (7 s stall) half a failure. `v=top`: at least 3 weighted successes and `lb` of 0.50 or more. `v=out`: no success and at least 3 failures on the class. Eight tests of eight with one real use gives 0.79; two of two gives 0.4, so a lucky pair does not make the preset.

**The tool.** `tools/strategy_cut.py report1.txt report2.docx ...` (standard library only; a `.docx` the report was pasted into is read as well; `python3 -m unittest tools/test_strategy_cut.py` runs its tests). It sums the reports per class and line and prints the best per class (`--top`, default 8), the worst (no success anywhere and at least 4 failures in total, `--worst`, default 10), and, run from the repository, a comparison with the lists in `StrategyRouter.kt`: conflicts (a preset line that never worked, an excluded line that worked), new candidates and drop candidates, then Kotlin ready to paste. Different testers' networks are summed on purpose: a strategy that works on several networks outranks one that worked on a single network.

**To collect a report:** Logs -> Strategies -> Copy report (or Copy good/bad list), paste into a text file or a document, send it. The long report is best-first, so a cut-off loses the worst rows, and the digest at its top is the part that survives.

'''
ROAD84 = r'''- **Patch 84 (strategy preset, exclusion list, refreshed snapshot) was never run on a device; its tests ran in the sandbox only.** What it rests on is ONE tester's report (one Wi-Fi network, one mobile network): 7 strategies with a success, ten excluded. Collect more reports (`kinescope-strategies` from Logs -> Strategies) and re-cut both lists; `STRATEGY_ROUTER.md` 7f has the evidence table and the rule. Open: (1) every mobile test in that report failed while three untested lines carried real traffic: check how strict the mobile test is before the next freeze (7f); (2) the preset keeps older forms of lines upstream has changed; if upstream's fixed successors prove better on a device, swap them in; (3) upstream ByeDPI has `-l/--fake-data`, which `DpiStrategyParser` does not accept; no list line uses it, and the vendored engine commit's support for it is unchecked; (4) the preset is not shown as a group in the UI (it only leads the order and seeds a fresh install).
'''
ROAD85 = r'''- **Patches 84-85 (strategy preset, exclusion list, report digest, cut tool) were never run on a device; their tests ran in the sandbox only.** The lists rest on two testers' reports (`STRATEGY_ROUTER.md` 7f has the lines and their numbers, 7g the rule and the tool). Open: (1) the exclusion list is a one-way door and its first cut was wrong twice: re-cut with every new report, and read the tool's conflicts first; (2) the preset keeps older forms of lines upstream has changed (`-As`, `-At,r,s`); if the fixed successors prove better on a device, swap them in; (3) upstream ByeDPI has `-l/--fake-data`, which `DpiStrategyParser` does not accept; no list line uses it, and the vendored engine commit's support for it is unchecked; (4) the preset is not shown as a group in the UI; (5) report 2's list was cut off after 120 of 201 rows (the worst rows were missing): if reports are sent as documents, check them for a cut-off, or send the share list; (6) the in-app verdict marks a line `out` after 3 failures on one class, the tool needs 4 in total: a hint on a device, a decision only in the tool.
'''
CHANGELOG85 = r'''## Patch 85 -- Strategy lists recut from a second report; best/worst in the report; a cut tool

- **Router.** `StrategyPriority` and `StrategyDenylist` were recut from BOTH reports summed (the second one: 201 strategies, 380 tests, 44 with a success, mobile tests passing). The preset is now ten Wi-Fi lines and four mobile lines; seven lines are new, three dropped. Patch 84's exclusion list contained two lines that the second report showed working (`-o1 -f-1 -r-5+se -a1`, `-d1`): the rule is now "no success in any report", and the list is replaced by the ten worst under it.
- **Report (`fmt=2`).** `StrategyVerdict` (new, shared with Windows): a Wilson lower bound over weighted attempts. The long report gets a `#best` / `#worst` digest under the summary (five lines per class and kind), ` v=top` / ` v=out` on the rows that earn them and ` tag=preset` / ` tag=excluded` on rows and share lines; a cut-off paste keeps the digest. `tag=excluded` with `v=top` is a conflict.
- **Tool.** `tools/strategy_cut.py` merges any number of reports (text or a `.docx` they were pasted into), prints the best and worst per class, the conflicts and the differences against the lists in `StrategyRouter.kt`, and Kotlin ready to paste; `tools/test_strategy_cut.py` (7 tests).
- **Tests.** `StrategyVerdictTest` (9, also run by the Windows build), `StrategyPresetTest` and `StrategyPriorityTest` updated to 10/4/10, `StrategyLedgerTest` to the new report layout.
- **Found.** Report 1's mobile network failed almost every test while report 2's passed: a mobile failure from one network proves nothing, which is why the lists are cut from summed reports and the first exclusion cut was wrong. Report 2 reached us cut off after 120 of 201 rows.

Sandbox: the shared core compiled and the shared tests ran green with kotlinc and JUnit; the tool's tests ran with python3. Not run on a device.

'''
VERDICT_KT = r'''package com.kinescope.app

import kotlin.math.sqrt

/** Patch 85: where a strategy stands on one connection class, for the report ([StrategyLedger.report]) and the cut tool. */
internal enum class Verdict(val tag: String) {
    /** Enough successes and a high lower confidence bound on the success rate: a preset candidate. */
    TOP("top"),
    OK("ok"),
    MIXED("mixed"),

    /** Never worked and failed at least [StrategyVerdict.OUT_MIN_FAILS] times: an exclusion candidate. */
    OUT("out"),

    /** Nothing tried, or too little to say. */
    NONE("none")
}

/**
 * Patch 85: the rule that tells the best strategies from the worst, in one place so that a device's report and `tools/strategy_cut.py`
 * (which applies it to the SUM of many reports) agree. Pure, unit-tested in `StrategyVerdictTest`.
 *
 * The score is the lower end of a Wilson interval (about 90% confidence) of the success rate, over WEIGHTED attempts: a real use counts
 * [REAL_WEIGHT] times a test (it is what the strategy is for), a weak failure (a seven-second stall) counts [STALL_WEIGHT] of a failure.
 * Eight tests out of eight is a better bet than two out of two, and one lucky success is no bet at all, which a plain percentage hides.
 *
 * - [Verdict.TOP]: at least [TOP_MIN_WEIGHTED_OK] weighted successes and a lower bound of [TOP_MIN_LOWER] or more.
 * - [Verdict.OUT]: no success at all and at least [OUT_MIN_FAILS] failures (failed tests and failures in real use) on the class.
 * - Otherwise [Verdict.OK] (the share list's good: 70% or more), [Verdict.MIXED], or [Verdict.NONE] when too little was seen.
 */
internal object StrategyVerdict {
    const val Z = 1.64
    const val REAL_WEIGHT = 2
    const val STALL_WEIGHT = 0.5
    const val TOP_MIN_WEIGHTED_OK = 3
    const val TOP_MIN_LOWER = 0.5
    const val OUT_MIN_FAILS = 3

    /** How many strategies of each kind the report's digest lists per class. */
    const val DIGEST_SIZE = 5

    fun fails(e: LedgerEntry): Int = (e.tests - e.testOk) + e.realBad

    fun weightedOk(e: LedgerEntry): Int = e.testOk + REAL_WEIGHT * e.realOk

    fun weightedAttempts(e: LedgerEntry): Double = e.tests + REAL_WEIGHT * (e.realOk + e.realBad) + STALL_WEIGHT * e.softBad

    /** The lower bound of the weighted success rate, 0.0-1.0. */
    fun lowerBound(e: LedgerEntry): Double {
        val n = weightedAttempts(e)
        if (n <= 0.0) return 0.0
        val p = weightedOk(e) / n
        val z2 = Z * Z
        return ((p + z2 / (2 * n) - Z * sqrt((p * (1 - p) + z2 / (4 * n)) / n)) / (1 + z2 / n)).coerceIn(0.0, 1.0)
    }

    fun lowerPercent(e: LedgerEntry): Int = (lowerBound(e) * 100).toInt()

    fun of(e: LedgerEntry): Verdict = when {
        e.attempts == 0 -> Verdict.NONE
        e.successes == 0 -> if (fails(e) >= OUT_MIN_FAILS) Verdict.OUT else Verdict.NONE
        weightedOk(e) >= TOP_MIN_WEIGHTED_OK && lowerBound(e) >= TOP_MIN_LOWER -> Verdict.TOP
        StrategyShare.rate(e) >= StrategyShare.GOOD_RATE -> Verdict.OK
        else -> Verdict.MIXED
    }

    /** `preset` or `excluded` when the app's own lists hold [line] ([StrategyPriority], [StrategyDenylist]), else null. */
    fun listTag(line: String): String? = when {
        line in StrategyDenylist.LINES -> "excluded"
        line in StrategyPriority.ALL -> "preset"
        else -> null
    }

    /** What a report row says about the strategy beyond its numbers: ` v=top` / ` v=out` (only those two) and ` tag=...`; empty when neither applies. */
    fun marks(e: LedgerEntry): String {
        val v = of(e).takeIf { it == Verdict.TOP || it == Verdict.OUT }
        return (v?.let { " v=${it.tag}" } ?: "") + (listTag(e.line)?.let { " tag=$it" } ?: "")
    }
}
'''
VERDICT_TEST = r'''package com.kinescope.app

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
'''
TOOL = r'''#!/usr/bin/env python3
"""Cut the strategy preset and the exclusion list from tester reports (patch 85).

Reads any number of `kinescope-strategies` reports (the long fmt=1 report from Logs -> Strategies -> Copy report, or the short good/bad
list from Copy good/bad list, in a .txt, or a .docx the report was pasted into), merges them per connection class and strategy, and prints:
  * the best strategies per class (the preset candidates) and the worst (the exclusion candidates), with the rule that put them there;
  * ready-to-paste Kotlin for `StrategyPriority.WIFI` / `MOBILE` and `StrategyDenylist.LINES`;
  * conflicts with what the app has now (a preset line that failed, an excluded line that worked).

    python3 tools/strategy_cut.py report1.txt report2.docx [--min-reports 1] [--top 8] [--worst 10] [--json]

The rules are in STRATEGY_ROUTER.md section 7g. The "best" rule (a Wilson lower bound over weighted successes) is the one the app's own report uses
for `v=top` (StrategyVerdict.kt); this tool applies it to the SUM of many reports, and its "worst" rule needs 4 failures in total (the app marks
`v=out` after 3 on one class). When run from the repository it also compares the result with the lists in StrategyRouter.kt.
Standard library only (a .docx is read with zipfile).
"""
import argparse
import json
import math
import re
import sys
import zipfile

# fmt=1 rows end "seen=D s=..."; fmt=2 rows may carry " v=top|out" and " tag=preset|excluded" before " s=". Digest lines ("net=wifi lb=79 ok=...")
# repeat rows that are already there and match neither pattern, so nothing is counted twice.
LONG = re.compile(r"net=(\w+) rate=\d+% test=(\d+)/(\d+) real=(\d+)/(\d+) stall=(\d+) avg=(\d+) best=\d+ last=\d+ used=\S+ first=\S+ seen=\S+(?: v=\w+)?(?: tag=\w+)? s=(.*)$")
SHORT = re.compile(r"net=(\w+) ok=(\d+) fail=(\d+) stall=(\d+) rate=\d+%(?: tag=\w+)? s=(.*)$")

# The rules (keep in step with StrategyVerdict.kt).
Z = 1.64            # Wilson lower bound, about 90% confidence
REAL_WEIGHT = 2     # a real use counts double a test
STALL_WEIGHT = 0.5  # a weak failure counts half a failure
TOP_MIN_OK = 3      # at least this many weighted successes on the class
TOP_MIN_LOWER = 0.5
DENY_MIN_FAILS = 4  # failed tests + real failures, summed over every report and class, with no success anywhere


def text_of(path):
    if path.lower().endswith(".docx"):
        with zipfile.ZipFile(path) as z:
            xml = z.read("word/document.xml").decode("utf-8")
        xml = re.sub(r"</w:p>", "\n", xml)
        xml = re.sub(r"<[^>]+>", "", xml)
        return xml.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", '"').replace("&apos;", "'")
    with open(path, encoding="utf-8") as f:
        return f.read()


def parse(text):
    rows = []
    for raw in text.splitlines():
        line = raw.strip()
        m = LONG.match(line)
        if m:
            net, tw, tt, ro, rb, st, avg, s = m.groups()
            rows.append(dict(net=net, tests=int(tt), tests_ok=int(tw), real_ok=int(ro), real_bad=int(rb), stall=int(st), s=s.strip()))
            continue
        m = SHORT.match(line)
        if m:
            net, ok, fail, st, s = m.groups()
            rows.append(dict(net=net, tests=int(ok) + int(fail), tests_ok=int(ok), real_ok=0, real_bad=0, stall=int(st), s=s.strip()))
    return rows


def wilson_lower(successes, n, z=Z):
    if n <= 0:
        return 0.0
    p = successes / n
    return (p + z * z / (2 * n) - z * math.sqrt((p * (1 - p) + z * z / (4 * n)) / n)) / (1 + z * z / n)


class Agg:
    def __init__(self):
        self.tests = self.tests_ok = self.real_ok = self.real_bad = self.stall = self.reports = 0

    def add(self, r):
        self.tests += r["tests"]; self.tests_ok += r["tests_ok"]; self.real_ok += r["real_ok"]; self.real_bad += r["real_bad"]; self.stall += r["stall"]
        self.reports += 1

    @property
    def ok(self):
        return self.tests_ok + self.real_ok

    @property
    def fails(self):
        return (self.tests - self.tests_ok) + self.real_bad

    @property
    def weighted_ok(self):
        return (self.tests_ok + REAL_WEIGHT * self.real_ok)

    @property
    def weighted_n(self):
        return self.tests + REAL_WEIGHT * (self.real_ok + self.real_bad) + STALL_WEIGHT * self.stall

    @property
    def lower(self):
        return wilson_lower(self.weighted_ok, self.weighted_n)


def merge(files):
    table = {}  # (net, line) -> Agg
    for path in files:
        for r in parse(text_of(path)):
            table.setdefault((r["net"], r["s"]), Agg()).add(r)
    return table


def current_lists(path):
    """The preset and exclusion lines now in StrategyRouter.kt: every dash-led string literal inside each object."""
    try:
        with open(path, encoding="utf-8") as f:
            src = f.read()
    except OSError:
        return None, None
    def literals(start_marker, end_marker):
        a = src.find(start_marker)
        if a < 0:
            return []
        b = src.find(end_marker, a + 1) if end_marker else len(src)
        b = len(src) if b < 0 else b
        return [m for m in re.findall(r'"(-[^"\n]*)"', src[a:b])]
    preset = literals("object StrategyPriority", "object StrategyDenylist")
    denied = literals("object StrategyDenylist", None)
    return list(dict.fromkeys(preset)), list(dict.fromkeys(denied))


def conflicts(table, preset, denied):
    """What the reports say against the lists the app has now."""
    per_line = {}
    for (net, line), agg in table.items():
        t = per_line.setdefault(line, dict(ok=0, fails=0))
        t["ok"] += agg.ok; t["fails"] += agg.fails
    out = []
    for line in preset or []:
        t = per_line.get(line)
        if t and t["ok"] == 0 and t["fails"] >= 3:
            out.append(("preset line never worked", t["fails"], line))
    for line in denied or []:
        t = per_line.get(line)
        if t and t["ok"] > 0:
            out.append(("excluded line worked", t["ok"], line))
    return out


def kotlin_list(name, lines):
    out = ["    val %s: List<String> = listOf(" % name]
    out += ["        %s%s" % (json.dumps(l, ensure_ascii=False).replace("$", "\\$"), "," if i < len(lines) - 1 else "") for i, l in enumerate(lines)]
    out.append("    )")
    return "\n".join(out)


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("files", nargs="+")
    ap.add_argument("--top", type=int, default=8)
    ap.add_argument("--worst", type=int, default=10)
    ap.add_argument("--min-reports", type=int, default=1, help="a strategy must appear in at least this many report rows to be cut")
    ap.add_argument("--min-lower", type=float, default=TOP_MIN_LOWER)
    ap.add_argument("--router", default="app/src/main/java/com/kinescope/app/StrategyRouter.kt", help="where the current lists are read from")
    ap.add_argument("--json", action="store_true")
    a = ap.parse_args(argv)
    table = merge(a.files)
    nets = sorted({n for n, _ in table})
    result = {"top": {}, "worst": []}
    for net in nets:
        ranked = [(agg.lower, line, agg) for (n, line), agg in table.items()
                  if n == net and agg.weighted_ok >= TOP_MIN_OK and agg.lower >= a.min_lower and agg.reports >= a.min_reports]
        ranked.sort(key=lambda t: (-t[0], -t[2].weighted_ok, t[1]))
        result["top"][net] = [(l, round(lo, 2), g) for lo, l, g in ranked[:a.top]]
    # worst: no success anywhere, summed over classes
    by_line = {}
    for (n, line), agg in table.items():
        t = by_line.setdefault(line, dict(ok=0, fails=0, stall=0, nets=set(), reports=0))
        t["ok"] += agg.ok; t["fails"] += agg.fails; t["stall"] += agg.stall; t["nets"].add(n); t["reports"] += agg.reports
    worst = [(t["fails"], t["stall"], len(t["nets"]), line) for line, t in by_line.items()
             if t["ok"] == 0 and t["fails"] >= DENY_MIN_FAILS and t["reports"] >= a.min_reports]
    worst.sort(key=lambda t: (-t[0], -t[1], -t[2], t[3]))
    result["worst"] = worst[:a.worst]
    if a.json:
        print(json.dumps({"top": {n: [(l, lo) for l, lo, _ in v] for n, v in result["top"].items()}, "worst": [w[3] for w in result["worst"]]}, indent=1))
        return 0
    print("reports: %s  strategies (class x line): %d" % (", ".join(a.files), len(table)))
    for net in nets:
        print("\n== best on %s (lower bound >= %.2f, weighted ok >= %d)" % (net, a.min_lower, TOP_MIN_OK))
        for l, lo, g in result["top"][net]:
            print("  %.2f  tests %d/%d real %d/%d stall %d  %s" % (lo, g.tests_ok, g.tests, g.real_ok, g.real_bad, g.stall, l[:100]))
    print("\n== worst (no success anywhere, >= %d failures in total)" % DENY_MIN_FAILS)
    for fails, st, nn, line in result["worst"]:
        print("  fails %d stall %d on %d class(es)  %s" % (fails, st, nn, line[:100]))
    preset, denied = current_lists(a.router)
    if preset is not None:
        tops = {l for v in result["top"].values() for l, _, _ in v}
        print("\n== against %s" % a.router)
        for kind, count, line in conflicts(table, preset, denied):
            print("  CONFLICT %s (%d)  %s" % (kind, count, line[:100]))
        print("  new candidates (best now, not in the preset):  %d" % len([l for l in tops if l not in preset]))
        for l in sorted(tops - set(preset)):
            print("    + %s" % l[:110])
        print("  drop candidates (in the preset, not among the best):  %d" % len([l for l in preset if l not in tops]))
        for l in preset:
            if l not in tops:
                print("    - %s" % l[:110])
    print("\n// ---- paste into StrategyRouter.kt ----")
    for net in nets:
        print(kotlin_list(net.upper() + "_CUT", [l for l, _, _ in result["top"][net]]))
    print(kotlin_list("DENY_CUT", [w[3] for w in result["worst"]]))
    return 0


if __name__ == "__main__":
    sys.exit(main())
'''
TOOL_TEST = r'''import io, os, sys, tempfile, unittest, zipfile, contextlib
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import strategy_cut as sc

LONG1 = """#kinescope-strategies fmt=1
net=wifi rate=100% test=8/8 real=1/0 stall=0 avg=90 best=95 last=90 used=3m first=2026-11-01 seen=2026-12-01 s=-good
net=wifi rate=0% test=0/5 real=0/0 stall=0 avg=0 best=0 last=0 used=0m first=2026-11-01 seen=2026-12-01 s=-bad
net=mobile rate=100% test=1/1 real=0/0 stall=0 avg=60 best=60 last=60 used=0m first=2026-11-01 seen=2026-12-01 s=-lucky
"""
LONG2 = """net=wifi rate=100% test=3/3 real=0/0 stall=0 avg=90 best=95 last=90 used=3m first=2026-11-01 seen=2026-12-01 v=top tag=preset s=-good
#best net=wifi n=1 of 1
net=wifi lb=79 ok=3 fail=0 stall=0 tag=preset s=-good
net=wifi rate=0% test=0/1 real=0/0 stall=0 avg=0 best=0 last=0 used=0m first=2026-11-01 seen=2026-12-01 v=out tag=excluded s=-bad
net=mobile ok=2 fail=0 stall=0 rate=100% tag=excluded s=-bad
"""


def tmp(text, suffix=".txt"):
    f = tempfile.NamedTemporaryFile("w", suffix=suffix, delete=False, encoding="utf-8")
    f.write(text); f.close()
    return f.name


class CutTest(unittest.TestCase):
    def test_parses_both_report_formats_and_ignores_digest_lines(self):
        rows = sc.parse(LONG2)
        self.assertEqual(3, len(rows))
        self.assertEqual({"-good", "-bad"}, {r["s"] for r in rows})
        self.assertEqual(2, sc.parse(LONG1.replace("-lucky", "-bad"))[1]["tests_ok"] + 2)

    def test_wilson_matches_the_apps_numbers(self):
        self.assertAlmostEqual(0.788, sc.wilson_lower(10, 10), places=2)
        self.assertAlmostEqual(0.527, sc.wilson_lower(3, 3), places=2)
        self.assertEqual(0.0, sc.wilson_lower(0, 0))

    def test_merge_sums_reports_per_class_and_line(self):
        t = sc.merge([tmp(LONG1), tmp(LONG2)])
        g = t[("wifi", "-good")]
        self.assertEqual((11, 11, 2), (g.tests, g.tests_ok, g.reports))

    def test_best_and_worst_cut(self):
        out = io.StringIO()
        with contextlib.redirect_stdout(out):
            sc.main([tmp(LONG1), "--router", "/nonexistent"])
        text = out.getvalue()
        self.assertIn("-good", text.split("== worst")[0])
        self.assertIn("-bad", text.split("== worst")[1])
        self.assertNotIn("-lucky", text.split("== worst")[1])

    def test_a_docx_is_read(self):
        path = tempfile.mktemp(suffix=".docx")
        body = "".join("<w:p><w:r><w:t>%s</w:t></w:r></w:p>" % l.replace("&", "&amp;") for l in LONG1.splitlines())
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("word/document.xml", "<w:document><w:body>%s</w:body></w:document>" % body)
        self.assertEqual(3, len(sc.parse(sc.text_of(path))))

    def test_conflicts_with_the_current_lists(self):
        router = tmp('internal object StrategyPriority {\n  val A = listOf("-good", "-bad")\n}\ninternal object StrategyDenylist {\n  val L = listOf("-lucky")\n}\n', ".kt")
        preset, denied = sc.current_lists(router)
        self.assertEqual((["-good", "-bad"], ["-lucky"]), (preset, denied))
        found = sc.conflicts(sc.merge([tmp(LONG1)]), preset, denied)
        self.assertEqual({"preset line never worked", "excluded line worked"}, {k for k, _, _ in found})

    def test_kotlin_output_escapes_dollar(self):
        self.assertIn('\\$', sc.kotlin_list("X", ["-a $b"]))


if __name__ == "__main__":
    unittest.main()
'''

ROUTER = "app/src/main/java/com/kinescope/app/StrategyRouter.kt"
LEDGER = "app/src/main/java/com/kinescope/app/StrategyLedger.kt"
SHARE = "app/src/main/java/com/kinescope/app/StrategyShare.kt"
REPORT = "app/src/main/java/com/kinescope/app/StrategyReport.kt"
WREPORT = "windows/src/main/kotlin/com/kinescope/desktop/core/StrategyReports.kt"
TDIR = "app/src/test/java/com/kinescope/app/"

DIGEST_CODE = '''    /** Patch 85: one digest line, `net=wifi lb=79 ok=9 fail=0 stall=0 tag=preset s=<the whole strategy>`. */
    fun digestLine(e: LedgerEntry): String =
        "net=${e.net} lb=${StrategyVerdict.lowerPercent(e)} ok=${e.successes} fail=${StrategyVerdict.fails(e)} stall=${e.softBad}" +
            (StrategyVerdict.listTag(e.line)?.let { " tag=$it" } ?: "") + " s=${e.line}"

    /**
     * Patch 85: the best and the worst of every class at the top of the report, so that they survive a paste that is cut short (the rows are
     * best first, so a cut loses the worst ones). `#best net=wifi n=5 of 12` then up to [StrategyVerdict.DIGEST_SIZE] lines: the highest lower
     * bound first; `#worst`: the most failures first. Wi-Fi first, then every other class by name.
     */
    fun digest(ledger: Map<String, LedgerEntry>): List<String> {
        val entries = ledger.values
        val lines = mutableListOf<String>()
        for (net in entries.map { it.net }.distinct().sortedWith(compareBy({ if (it == "wifi") 0 else 1 }, { it }))) {
            val own = entries.filter { it.net == net }
            val top = own.filter { StrategyVerdict.of(it) == Verdict.TOP }
            val out = own.filter { StrategyVerdict.of(it) == Verdict.OUT }
            val best = top.sortedWith(
                compareByDescending<LedgerEntry> { StrategyVerdict.lowerBound(it) }.thenByDescending { it.successes }.thenBy { it.line }
            ).take(StrategyVerdict.DIGEST_SIZE)
            val worst = out.sortedWith(
                compareByDescending<LedgerEntry> { StrategyVerdict.fails(it) }.thenByDescending { it.softBad }.thenBy { it.line }
            ).take(StrategyVerdict.DIGEST_SIZE)
            if (best.isNotEmpty()) {
                lines += "#best net=$net n=${best.size} of ${top.size}"
                best.forEach { lines += digestLine(it) }
            }
            if (worst.isNotEmpty()) {
                lines += "#worst net=$net n=${worst.size} of ${out.size}"
                worst.forEach { lines += digestLine(it) }
            }
        }
        return lines
    }

'''
LEGEND_ANCHOR = '    const val LEGEND: String =\n        "#legend net=connection class (wifi|mobile) rate=successes/attempts test=worked/tests real=ok/failed in real use " +\n'
LEGEND_TAIL_OLD = '            "used=time the tunnel ran on it first/seen=first and latest day s=the whole strategy"\n'
LEGEND_TAIL_NEW = ('            "used=time the tunnel ran on it first/seen=first and latest day " +\n'
                   '            "v=top (enough successes and a high lower bound) or out (never worked, 3+ failures) " +\n'
                   '            "tag=preset|excluded when the app\'s own lists hold the line lb=lower confidence bound of the success rate, % " +\n'
                   '            "(a real use counts twice, a stall half a failure) #best/#worst=the digest, up to 5 per class s=the whole strategy"\n')

ROWS_OLD = '                    "first=${dateOf(e.firstAt)} seen=${dateOf(e.lastUsedAt)} s=${e.line}"\n'
ROWS_NEW = '                    "first=${dateOf(e.firstAt)} seen=${dateOf(e.lastUsedAt)}${StrategyVerdict.marks(e)} s=${e.line}"\n'
REPORT_OLD = "                rows(ledger, dateOf).forEach { append(it).append('\\n') }\n"
REPORT_NEW = "                digest(ledger).forEach { append(it).append('\\n') }\n                rows(ledger, dateOf).forEach { append(it).append('\\n') }\n"

SHARE_LINE_OLD = '        "net=${entry.net} ok=${ok(entry)} fail=${fail(entry)} stall=${stall(entry)} rate=${rate(entry)}% s=${entry.line}"\n'
SHARE_LINE_NEW = ('        "net=${entry.net} ok=${ok(entry)} fail=${fail(entry)} stall=${stall(entry)} rate=${rate(entry)}%" +\n'
                  '            (StrategyVerdict.listTag(entry.line)?.let { " tag=$it" } ?: "") + " s=${entry.line}"\n')
SHARE_LEGEND_OLD = '            "stall=weak failures (waited 7 s) rate=ok over everything it did s=the whole strategy; " +\n'
SHARE_LEGEND_NEW = '            "stall=weak failures (waited 7 s) rate=ok over everything it did tag=preset|excluded when the app\'s own lists hold the line s=the whole strategy; " +\n'

LEDGER_TEST_OLD = '''        assertEquals(
            "net=wifi rate=100% test=1/1 real=1/0 stall=0 avg=100 best=100 last=100 used=1h05m first=d2 seen=d3 s=-d1 -s1+s -a1",
            lines[3]
        )
        assertTrue(lines[4].startsWith("net=wifi rate=0% test=0/1 "))
        assertTrue(lines[4].endsWith(" s=-f-1 -Qr"))
'''
LEDGER_TEST_NEW = '''        // Patch 85: the digest sits under the summary, then the rows; the leader earned v=top.
        assertEquals("#best net=wifi n=1 of 1", lines[3])
        assertEquals("net=wifi lb=52 ok=2 fail=0 stall=0 s=-d1 -s1+s -a1", lines[4])
        assertEquals(
            "net=wifi rate=100% test=1/1 real=1/0 stall=0 avg=100 best=100 last=100 used=1h05m first=d2 seen=d3 v=top s=-d1 -s1+s -a1",
            lines[5]
        )
        assertTrue(lines[6].startsWith("net=wifi rate=0% test=0/1 "))
        assertTrue(lines[6].endsWith(" s=-f-1 -Qr"))
'''


def main():
    if not os.path.isfile(path(ROUTER)):
        die("run this from the repository root (app/ not found)")
    if "internal object StrategyDenylist" not in read(ROUTER):
        die("patch 84 is not applied yet: run 84_strategy_preset.py first")

    print("New files")
    new_file("app/src/main/java/com/kinescope/app/StrategyVerdict.kt", VERDICT_KT)
    new_file(TDIR + "StrategyVerdictTest.kt", VERDICT_TEST)
    new_file("tools/strategy_cut.py", TOOL)
    new_file("tools/test_strategy_cut.py", TOOL_TEST)
    edit("windows/shared-sources.txt", "StrategyShare.kt\n", "StrategyShare.kt\nStrategyVerdict.kt\n", "StrategyVerdict.kt\n")
    edit("windows/shared-tests.txt", "StrategyShareTest.kt\n", "StrategyShareTest.kt\nStrategyVerdictTest.kt\n", "StrategyVerdictTest.kt\n")

    print("Router: lists recut from both reports")
    edit(ROUTER, KDOC84, KDOC85, "ten for Wi-Fi and four for mobile data")
    edit(ROUTER, P84, P85, "Patch 84, recut in patch 85: strategies that are no longer offered")

    print("Report: verdicts, digest, tags (fmt=2)")
    edit(LEDGER, ROWS_OLD, ROWS_NEW, "${StrategyVerdict.marks(e)} s=")
    edit(LEDGER, LEGEND_ANCHOR, DIGEST_CODE + LEGEND_ANCHOR, "fun digest(ledger")
    edit(LEDGER, LEGEND_TAIL_OLD, LEGEND_TAIL_NEW, "lb=lower confidence bound of the success rate")
    edit(LEDGER, REPORT_OLD, REPORT_NEW, "digest(ledger).forEach")
    edit(SHARE, SHARE_LINE_OLD, SHARE_LINE_NEW, "StrategyVerdict.listTag(entry.line)")
    edit(SHARE, SHARE_LEGEND_OLD, SHARE_LEGEND_NEW, "tag=preset|excluded when the app's own lists hold the line s=")
    edit(REPORT, 'append(tag).append(" fmt=1 platform=android app=")', 'append(tag).append(" fmt=2 platform=android app=")', 'fmt=2 platform=android')
    edit(WREPORT, '"$tag fmt=1 platform=windows', '"$tag fmt=2 platform=windows', 'fmt=2 platform=windows')

    print("Tests")
    rewrite(TDIR + "StrategyPresetTest.kt", PRESET_TEST84_HASH, PRESET_TEST85)
    edit(TDIR + "StrategyPriorityTest.kt", "assertEquals(7, StrategyPriority.WIFI.size)", "assertEquals(10, StrategyPriority.WIFI.size)", "assertEquals(10, StrategyPriority.WIFI.size)")
    edit(TDIR + "StrategyLedgerTest.kt", LEDGER_TEST_OLD, LEDGER_TEST_NEW, '"#best net=wifi n=1 of 1"')

    print("Docs")
    edit("STRATEGY_ROUTER.md", SEC7F84, SEC7F85, "## 7f. The preset and the exclusion list (patches 84-85)")
    edit("ROADMAP.md", ROAD84, ROAD85, "**Patches 84-85 (strategy preset, exclusion list, report digest")
    insert_before_first_heading("CHANGELOG.md", CHANGELOG85, "## Patch 85 -- Strategy lists recut")
    print("Patch 85 applied.")


def insert_before_first_heading(rel, text, marker):
    cur = read(rel)
    if marker in cur:
        print("  = " + rel + " [" + marker[:40] + "] (already applied)")
        return
    m = re.search(r"^## Patch \d+", cur, flags=re.M)
    if not m:
        die(rel + ": no '## Patch' heading found")
    write(rel, cur[:m.start()] + text + cur[m.start():])
    print("  ~ " + rel + " [" + marker[:40] + "]")


if __name__ == "__main__":
    main()
