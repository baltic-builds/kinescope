package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 92: after an install or an update the list is refreshed, then yt-dlp, then every strategy is checked (`UpdateChain`, `RandomCheckPolicy.fullPool`). */
class UpdateChainTest {
    @Test
    fun theStepsRunInTheOrderListToolCheck() {
        val seen = mutableListOf<String>()
        val result = UpdateChain.run(
            list = { seen += "list"; "updated added=3 total=66" },
            tool = { seen += "tool"; "ok" },
            check = { seen += "check"; 42 }
        )
        assertEquals(listOf("list", "tool", "check"), seen)
        assertEquals(listOf("list", "tool", "check"), result.order)
        assertEquals("updated added=3 total=66", result.list)
        assertEquals("ok", result.tool)
        assertEquals(42, result.check)
    }

    @Test
    fun theLogLineComesAfterTheListAndTheToolAndBeforeTheCheck() {
        val seen = mutableListOf<String>()
        UpdateChain.run(
            list = { seen += "list"; "same total=66" },
            tool = { seen += "tool"; "ok" },
            check = { seen += "check" },
            log = { seen += "log: $it" }
        )
        assertEquals(listOf("list", "tool", "log: chain list>tool>check list=same total=66 tool=ok", "check"), seen)
    }

    @Test
    fun aFailedStepDoesNotSkipTheNextOnesNorTheCheck() {
        val seen = mutableListOf<String>()
        val result = UpdateChain.run(
            list = { seen += "list"; throw IllegalStateException("no connection") },
            tool = { seen += "tool"; throw RuntimeException("boom") },
            check = { seen += "check"; "checked" }
        )
        assertEquals(listOf("list", "tool", "check"), seen)
        assertTrue(result.list.startsWith("failed"))
        assertTrue(result.tool.startsWith("failed"))
        assertEquals("checked", result.check)
    }

    @Test
    fun theCheckSeesTheWholeListInTheRoutersOrderAndOnlyTheTunnelStrategyIsLeftOut() {
        val order = listOf("a", "b", "c", "d", "b")
        assertEquals(listOf("a", "b", "c", "d"), RandomCheckPolicy.fullPool(order, null))
        assertEquals(listOf("a", "c", "d"), RandomCheckPolicy.fullPool(order, "b"))
        assertEquals(emptyList<String>(), RandomCheckPolicy.fullPool(emptyList(), "b"))
    }

    @Test
    fun theFullPoolKeepsWhatTheRandomPoolSkips() {
        val order = listOf("a", "b", "c")
        val frozen = setOf("c")
        // The refresh (Home button) skips frozen and the last proven strategy; the check after an install or an update does not.
        assertFalse("c" in RandomCheckPolicy.pool(order, frozen, null, keep = "b"))
        assertFalse("b" in RandomCheckPolicy.pool(order, frozen, null, keep = "b"))
        assertEquals(order, RandomCheckPolicy.fullPool(order, null))
    }

    @Test
    fun aNewVersionIsNotHeldBackByAnUnfinishedAttemptOfAnOlderVersion() {
        val now = 1_000_000_000_000L
        val home = NetworkKey.wifi("Home")
        val justNow = now - 60_000L
        // The old rule: any attempt within the gap blocks.
        assertEquals(UpdateReason.NONE, LaunchUpdatePolicy.decide(listOf(home), home, justNow, now, newVersion = true))
        // Patch 92: an attempt made by an older version does not block the update this version is owed...
        assertEquals(
            UpdateReason.NEW_VERSION,
            LaunchUpdatePolicy.decide(listOf(home), home, justNow, now, newVersion = true, attemptFromOlderVersion = true)
        )
        // ...a fresh install after an interrupted first attempt is still a first launch...
        assertEquals(
            UpdateReason.FIRST_LAUNCH,
            LaunchUpdatePolicy.decide(emptyList(), home, justNow, now, newVersion = true, attemptFromOlderVersion = true)
        )
        // ...but without a new version the gap still holds, and no connection still means nothing to do.
        assertEquals(UpdateReason.NONE, LaunchUpdatePolicy.decide(listOf(home), home, justNow, now, newVersion = false, attemptFromOlderVersion = true))
        assertEquals(UpdateReason.NONE, LaunchUpdatePolicy.decide(listOf(home), null, justNow, now, newVersion = true, attemptFromOlderVersion = true))
    }
}
