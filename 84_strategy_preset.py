#!/usr/bin/env python3
"""Patch 84 -- strategy preset (proven strategies first, for new users) and an exclusion list (proven-useless strategies out of the router).

WHERE THE LISTS COME FROM: one tester's `kinescope-strategies` report (app 0.14.0, OnePlus A5000, one Wi-Fi network and one mobile network,
108 strategies seen, 125 tests, 9 successes, 7 distinct strategies with any success; every one of the ~90 tests on the mobile network failed,
while 3 strategies that were never tested there carried real traffic). The evidence table is in STRATEGY_ROUTER.md ("The preset").

WHAT
  * `StrategyPriority` is now the PRESET: 7 lines for Wi-Fi and 3 for mobile, best first, each with real evidence (real use or a passed test).
    The preset is ALWAYS on offer (a downloaded list that dropped a line cannot take it away: four of the seven winners are already gone
    from upstream's list), it is tested first, wins ties among never-tested strategies, and seeds the untested starting chain of a fresh
    install. A preset is a prior, not a verdict: evidence beats it (the existing +10 bonus rule is unchanged).
  * `StrategyDenylist`: ten strategies that failed every test on BOTH connection classes and never carried real traffic are no longer
    offered, so checks and refreshes skip them. The preset is exempt; a pin and the evidence already stored are untouched.
  * The bundled snapshot is replaced by upstream's current list (ByeByeDPI commit 6a722c9, 2026-11-24: fixes to split cancel, offsets
    order and syntax errors changed about half of the lines). 59 distinct lines (upstream lists one twice): the refresh does not get longer.
  * Tests: `StrategyPresetTest` (new, also in shared-tests.txt so the Windows build runs it), `StrategyPriorityTest` updated.

WHAT IT DOES NOT DO: add engine options. Every one of upstream's 60 lines already parses with `DpiStrategyParser`; upstream ByeDPI has `-l/--fake-data`
that the parser does not accept, but no list line uses it and the vendored engine's support for it is unchecked (ROADMAP.md).

Applies on the repository with or without patch 83. Idempotent: every edit is an exact-match guarded replacement with a marker only the
replacement contains; the asset is replaced only when it is the expected old version.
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
    sys.exit("PATCH 84 STOPPED: " + msg)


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


ROUTER = "app/src/main/java/com/kinescope/app/StrategyRouter.kt"
STORE = "app/src/main/java/com/kinescope/app/DpiStrategyStore.kt"
ASSET = "app/src/main/assets/dpi_strategies_bundled.txt"
PRIORITY_TEST = "app/src/test/java/com/kinescope/app/StrategyPriorityTest.kt"
PRESET_TEST = "app/src/test/java/com/kinescope/app/StrategyPresetTest.kt"
ASSET_OLD_HASH = "811dcc05bfbabb3b"
NEW_ASSET = r'''# Bundled snapshot of the community ByeDPI strategy list, so the full set is available offline
# on a fresh install without pressing "Update" first. One strategy per line.
# Source: https://raw.githubusercontent.com/romanvht/ByeByeDPI/master/app/src/main/assets/proxytest_strategies.list
# Captured: 2026-12-06 (59 strategies: upstream lists one line twice; commit 6a722c9 of 2026-11-24, "Fix split cancel, offsets order and syntax errors", changed about half of the lines of the 2026-11-03 snapshot).
# Every line is re-validated by DpiStrategyParser when it is read. "Update" in Settings downloads the current list
# and uses it INSTEAD of this snapshot (it is not stacked on top of it, so the app always mirrors the source).
-s3:5:2+sm -f-200 -Qr -a1 -At,r,s,c -d1 -s4+sm -s8+sm -d10:3:4+sm -a1 -At,r,s,c -o2 -f-30 -At,r,s,c -Mh -r6+s -s2:7:2+sm -s16:6:3+sm -f-250 -a1 -At,r,s,c -s3+sm -s6+sm -s7+sm -q30+sm -a1
-d1 -d3:5:3+s -r1+s -a1
-q2 -s4 -s3+s -r3+s -s5+s -s6+s -s7+s -s9+s -Mh,d,r -a1 -At,r,s,c -s2+s -r2+s -d4+s -d5+s -s6+s -s7+s -d8+s -a1
-o1 -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -r1+s -a1 -At,r,s,c -s1 -s5+s -s10+s -s15+s -s20+s -a1
-n {sni} -Qr -s1+sm -f-204 -a1 -At,r,s,c -d1 -s3+s -s5+s -a1 -At,r,s,c -o2 -f-43 -a1 -At,r,s,c -r6 -Mh -s1+s -s3+sm -a1
-n {sni} -Qr -f-205 -a1 -At,r,s,c -s1:3:2+sm -a1 -At,r,s,c -s5:8:2+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -f-43 -a1
-d1+s -s50+s -a1 -At,r,s,c -f20 -r2+s -a1 -At,r,s,c -d2 -s1+s -s5+s -s10+s -s15+s -s25+s -s35+s -s50+s -s60+s -a1
-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -d1+sm -a1 -At,r,s,c -n {sni} -Qr -f1 -d1+sm -s2+sm -S -a1
-d1 -q2 -a1 -At,r,s,c -s5 -o1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1
-f1+nm -t6 -a1 -At,r,s,c -s1+sm -a1 -At,r,s,c -s5+sm -a1 -At,r,s,c -d3 -q7 -r6 -Mh -a1
-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1
-d1 -s1+s -d2+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1
-o1 -a1 -At,r,s,c -f-1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -r1+s -f-1 -t6 -a1
-d1 -s1+s -s3+s -s6+s -s9+s -s12+s -s15+s -s20+s -s30+s -a1
-d1 -d3+s -s5+s -d6+s -s7+s -d8+s -s10+s -a1 -t12 -At,r,s,c -r6
-q1 -f2 -q3+h -n {sni} -Qr -r1+s -t15 -a1
-n {sni} -o2 -d2:5:2+h -o50+s -f-4 -r2+s -a1
-f-1 -Qr -a1 -At,r,s,c -r1+s -d8+s -a1
-r-1+s -s3:7:2+sm -d16:3:1+sm -o20+sm -f300+s -f-1 -Qr -a1
-o2 -O4 -a1 -At,r,s,c -s5 -o1+s -r20+s -a1
-o1 -r-5+se -a1 -At,r,s,c -d1 -n {sni} -Qr -f-1 -a1
-f-1 -a1
-n {sni} -Qr -d2 -o3 -f6 -d11 -f9+hm -t7 -a1
-r5+s -s25+s -a1 -At,r,s,c -s50 -r5+s -s50+s -a1
-d1 -d3+s -s6+s -d9+s -s20+s -d25+s -s30+s -a1
-d9+s -q20+s -s25+s -t5 -a1 -At,r,s,c -r1+s -a1
-q1+s -o5+s -s14+s -s29+s -s30+s -f-1 -S -a1
-d1 -s1+s -o2+s -r1+s -e1 -m1 -f-1 -t2 -a1
-d1 -o2 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1
-d1 -s4 -d8 -s1+s -d5+s -s10+s -d20+s -a1
-f-1 -n {sni} -Qr -r6 -t4 -a1
-d5+sm -t4 -a1
-o1 -a1 -At,r,s,c -q1 -a1 -At,r,s,c -f-1 -r1+s -a1
-q1 -a1 -At,r,s,c -o1 -a1 -At,r,s,c -f-1 -r1+s -a1
-s4+s -r9+s -a1
-o1 -r1+s -s1+s -d3+s -a1
-q1+s -o5+s -s29+s -f-1 -S -a1
-n {sni} -Qr -m2 -f-1 -a1
-d1 -s1+s -r1+s -f-1 -t8 -a1
-o1 -a1 -At,r,s,c -f1+nm -t6 -a1
-n {sni} -Qr -f-1 -r1+s -a1
-n {sni} -Qr -d1 -f-1 -a1
-s1 -d3+s -a1 -At,r,s,c -r1+s -a1
-f-1 -t8 -n {sni} -a1
-f64+se -n {sni} -t5 -a1
-o1 -a1 -At,r,s,c -d1 -a1
-d1+s -r6 -a1
-r8 -o2 -s7 -q4+s -a1
-o1 -f-1 -r-5+se -a1
-o2 -d6+s -q5+hm -a1
-s5+s -s35+s -m3 -a1
-f-1+sm -t7 -m2 -a1
-o1 -r-5+se -a1
-o1+s -d3+s -a1
-o1 -s4 -s6 -a1
-q1 -r25+s -a1
-d1 -s3+s -a1
-o3 -d7 -a1
-d7 -a1
'''


NEW_PRESET_TEST = r'''package com.kinescope.app

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Patch 84: the preset (`StrategyPriority`: seven Wi-Fi lines, three mobile lines, from a tester's report) and the exclusion list
 * (`StrategyDenylist`: ten lines that failed every test on both classes). The evidence table is in STRATEGY_ROUTER.md section 7f.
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
    fun thePresetHasSevenWifiAndThreeMobileLinesAllAcceptedByTheStrictParser() {
        assertEquals(7, StrategyPriority.WIFI.size)
        assertEquals(3, StrategyPriority.MOBILE.size)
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
        assertEquals(both, StrategyPriority.MOBILE.take(2))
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

PRIORITY_TEST_EDITS = [
    ('''    fun bothPriorityStrategiesAreAcceptedByTheStrictParser() {
        assertEquals(2, StrategyPriority.WIFI.size)
        for (line in StrategyPriority.WIFI) {''',
     '''    fun everyPresetStrategyIsAcceptedByTheStrictParser() {
        assertEquals(7, StrategyPriority.WIFI.size)
        for (line in StrategyPriority.ALL) {''', "fun everyPresetStrategyIsAcceptedByTheStrictParser"),
    ('''    fun onlyTheWifiGroupHasPriorityStrategies() {
        assertEquals(StrategyPriority.WIFI, StrategyPriority.forClass(NetClass.WIFI))
        assertTrue(StrategyPriority.forClass(NetClass.MOBILE).isEmpty())
    }''',
     '''    fun eachClassHasItsOwnPreset() {
        assertEquals(StrategyPriority.WIFI, StrategyPriority.forClass(NetClass.WIFI))
        assertEquals(StrategyPriority.MOBILE, StrategyPriority.forClass(NetClass.MOBILE))
    }''', "fun eachClassHasItsOwnPreset"),
    ('''    fun theyAreOnTheCommunityListAlreadySoTheTotalStaysSeventyTwo() {
        val bundled = DpiStrategyParser.parseList(asset.readText())
        assertTrue(StrategyPriority.WIFI.all { it in bundled })
        val offered = StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled, emptyList()))
        assertEquals(72, offered.size)
        assertEquals(StrategyPriority.WIFI, offered.take(2))
    }''',
     '''    fun thePresetIsOfferedFirstAndAddsOnlyWhatTheListLacks() {
        val bundled = DpiStrategyParser.parseList(asset.readText())
        val offered = StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled, emptyList()))
        assertEquals((StrategyPriority.ALL + DpiBuiltInStrategies.lines + bundled).distinct().size, offered.size)
        assertEquals(StrategyPriority.ALL, offered.take(StrategyPriority.ALL.size))
    }''', "fun thePresetIsOfferedFirstAndAddsOnlyWhatTheListLacks"),
    ('''        assertEquals(StrategyPriority.WIFI, offered.take(2))
        assertEquals(DpiBuiltInStrategies.lines.size + downloaded.size + 2, offered.size)''',
     '''        assertEquals(StrategyPriority.ALL, offered.take(StrategyPriority.ALL.size))
        assertEquals(DpiBuiltInStrategies.lines.size + downloaded.size + StrategyPriority.ALL.size, offered.size)''',
     "DpiBuiltInStrategies.lines.size + downloaded.size + StrategyPriority.ALL.size"),
]

BUNDLED_TEST_EDITS = [
    ("    fun builtInsPlusBundledListGiveAllSeventyTwoStrategies() {", "    fun builtInsPlusBundledListGiveAllSeventyOneStrategies() {", "fun builtInsPlusBundledListGiveAllSeventyOneStrategies"),
    ("        assertEquals(60, bundled.size)\n", "        assertEquals(59, bundled.size) // upstream's list holds one line twice\n", "upstream's list holds one line twice"),
    ("        assertEquals(72, (DpiBuiltInStrategies.lines + bundled).distinct().size)\n", "        assertEquals(71, (DpiBuiltInStrategies.lines + bundled).distinct().size)\n", "assertEquals(71, (DpiBuiltInStrategies.lines"),
    ("        assertTrue(StrategyPriority.WIFI.all { it in bundled })\n    }\n", "        // Patch 84: the preset keeps the proven OLDER forms of some lines (-As, -At,r,s), so it is not a subset of the snapshot any more.\n    }\n", "so it is not a subset of the snapshot any more"),
]


LATER_PRESET_TEST_HASHES = ["b91fde4219dee117"]  # patch 85's version of the same file: re-running the series after 85 must not stop here


def edit_unless(rel, old, new, marker, also):
    """Like edit(), but quiet when a LATER patch already replaced the text this one inserts (any marker of [also] present)."""
    if any(a in read(rel) for a in also):
        print("  = " + rel + " [" + marker[:40] + "] (a later patch superseded it)")
        return
    edit(rel, old, new, marker)


def TESTS_HOOK():
    if os.path.exists(path(PRESET_TEST)) and sha(read(PRESET_TEST)) in LATER_PRESET_TEST_HASHES:
        print("  = " + PRESET_TEST + " (patch 85's version)")
    else:
        new_file(PRESET_TEST, NEW_PRESET_TEST)
    for old, new, marker in PRIORITY_TEST_EDITS:
        edit(PRIORITY_TEST, old, new, marker)
    for old, new, marker in BUNDLED_TEST_EDITS:
        edit("app/src/test/java/com/kinescope/app/DpiBundledStrategiesTest.kt", old, new, marker)
    edit("windows/shared-tests.txt", "StrategyPriorityTest.kt\n", "StrategyPresetTest.kt\nStrategyPriorityTest.kt\n", "StrategyPresetTest.kt\n")


SECTION_7F = """## 7f. The preset and the exclusion list (patch 84)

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

"""

ROADMAP_84 = """- **Patch 84 (strategy preset, exclusion list, refreshed snapshot) was never run on a device; its tests ran in the sandbox only.** What it rests on is ONE tester's report (one Wi-Fi network, one mobile network): 7 strategies with a success, ten excluded. Collect more reports (`kinescope-strategies` from Logs -> Strategies) and re-cut both lists; `STRATEGY_ROUTER.md` 7f has the evidence table and the rule. Open: (1) every mobile test in that report failed while three untested lines carried real traffic: check how strict the mobile test is before the next freeze (7f); (2) the preset keeps older forms of lines upstream has changed; if upstream's fixed successors prove better on a device, swap them in; (3) upstream ByeDPI has `-l/--fake-data`, which `DpiStrategyParser` does not accept; no list line uses it, and the vendored engine commit's support for it is unchecked; (4) the preset is not shown as a group in the UI (it only leads the order and seeds a fresh install).
"""

CHANGELOG_84 = """## Patch 84 -- Strategy preset, exclusion list, refreshed snapshot

From one tester's strategy report (one Wi-Fi network, one mobile network; 7 strategies with any success, every mobile test failed).

- **Preset.** `StrategyPriority` now holds seven Wi-Fi lines and three mobile lines, best first, each with evidence (real use or a passed test). Always on offer (four of the seven are no longer on upstream's list), tested first, +10 bonus while rated 50 or more, the untested starting chain of a fresh install. Evidence still beats it.
- **Exclusion list.** `StrategyDenylist`: ten lines that failed every test on both classes and never carried real traffic are no longer offered; the preset is exempt; pins, chains and stored ratings are untouched.
- **Snapshot.** The bundled list is upstream's current one (ByeByeDPI 6a722c9, 2026-11-24; about half of the lines changed): 59 distinct lines.
- **Tests.** `StrategyPresetTest` (11 tests, also run by the Windows build); `StrategyPriorityTest` and `DpiBundledStrategiesTest` updated to the new design (counts 59 and 71, a seven-line preset).
- **Found, not fixed.** All mobile tests failed while real use worked on three untested lines: the mobile test may be too strict (STRATEGY_ROUTER.md 7f). No new engine options: every upstream line already parses.

Sandbox: the shared core compiled with kotlinc and the shared tests ran green (see the run counts in the hand-over message). Not run on a device.

"""


def DOCS_HOOK():
    edit("STRATEGY_ROUTER.md", "## 8. Reachability (patch 54)\n", SECTION_7F + "## 8. Reachability (patch 54)\n", "## 7f. The preset and the exclusion list")
    edit("STRATEGY_ROUTER.md", "**Priority strategies** (`StrategyPriority`): per class, strategies that lead by default.",
         "**Priority strategies** (`StrategyPriority`; widened into the preset by patch 84, section 7f): per class, strategies that lead by default.", "widened into the preset by patch 84")
    edit("STRATEGY_ROUTER.md", "| Priority bonus (Wi-Fi: 2 strategies) |", "| Priority bonus (preset: 7 Wi-Fi, 3 mobile lines) |", "| Priority bonus (preset: 7 Wi-Fi")
    insert_before_first_heading("CHANGELOG.md", CHANGELOG_84, "## Patch 84 -- Strategy preset")
    edit_unless("ROADMAP.md", "## Technical debt\n\n", "## Technical debt\n\n" + ROADMAP_84, "**Patch 84 (strategy preset, exclusion list", ("**Patches 84-85 (strategy preset",))


# ---- the lines (copied byte for byte from the tester's report; each is accepted by DpiStrategyParser) ---------------------------------
KOTLIN_PRIORITY = '''internal object StrategyPriority {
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

KDOC_OLD = (" * Patch 59: strategies that lead a connection class by default, before the app has learned anything about them. Today only the\n"
            " * Wi-Fi group has any: two long split/disorder lines that the user's own ByeByeDPI runs on Wi-Fi (both are in the community list\n"
            " * already; here they are put first). A priority is a PRIOR, not a verdict: evidence beats it.\n")
KDOC_NEW = (" * Patch 59, widened in patch 84 (\"the preset\"): strategies that lead a connection class by default, before the app has learned anything\n"
            " * about them: seven for Wi-Fi and three for mobile data, each with real evidence from a tester's report, always on offer even when a\n"
            " * downloaded list dropped them. A priority is a PRIOR, not a verdict: evidence beats it.\n")

PRIORITY_OLD = '''internal object StrategyPriority {
    val WIFI: List<String> = listOf(
        "-d1 -s1+s -d3+s -s6+s -d9+s -s12+s -d15+s -s20+s -d25+s -s30+s -d35+s -a1",
        "-d1 -s1+s -d1+s -s3+s -d6+s -s12+s -d14+s -s20+s -d24+s -s30+s -a1"
    )

    /** Points added to the rating of a priority strategy when strategies are put in order (the shown rating is not changed). */
    const val BONUS = 10

    /** The strategies that lead [cls] by default. */
    fun forClass(cls: NetClass): List<String> = if (cls == NetClass.WIFI) WIFI else emptyList()

    /** [BONUS] for a strategy of [priority] that is not rated below [StrategyRating.ELIGIBLE] ([rating] null = unknown), else 0. */
    fun bonus(line: String, rating: Int?, priority: Collection<String>): Int =
        if (line in priority && (rating ?: StrategyRating.NEUTRAL) >= StrategyRating.ELIGIBLE) BONUS else 0

    /** The strategies on offer with the Wi-Fi priority ones first; a priority line missing from [candidates] is added. */
    fun withPriority(candidates: List<String>): List<String> = (WIFI + candidates).distinct()
}
'''

STORE_OLD = '''        // Patch 59: the Wi-Fi priority strategies are always on offer, and first (they are on the community list already).
        StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled(context), downloaded(context)))
'''
STORE_NEW = '''        // Patch 59/84: the preset is always on offer, and first; the excluded strategies are not offered at all (the preset is exempt).
        StrategyDenylist.filter(StrategyPriority.withPriority(mergeStrategyLists(DpiBuiltInStrategies.lines, bundled(context), downloaded(context))))
'''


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


def main():
    if not os.path.isfile(path(ROUTER)):
        die("run this from the repository root (app/ not found)")

    print("Router: the preset and the exclusion list")
    edit(ROUTER, KDOC_OLD, KDOC_NEW, "widened in patch 84")
    edit(ROUTER, PRIORITY_OLD, KOTLIN_PRIORITY, "internal object StrategyDenylist")
    print("Store: what is offered")
    edit(STORE, STORE_OLD, STORE_NEW, "StrategyDenylist.filter(StrategyPriority.withPriority(")
    print("Bundled snapshot: upstream's current list")
    rewrite(ASSET, ASSET_OLD_HASH, NEW_ASSET)
    print("Tests")
    TESTS_HOOK()
    print("Docs")
    DOCS_HOOK()
    print("Patch 84 applied.")


if __name__ == "__main__":
    main()
