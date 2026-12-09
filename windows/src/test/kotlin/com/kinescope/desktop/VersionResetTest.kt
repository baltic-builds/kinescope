package com.kinescope.desktop

import com.kinescope.app.DpiLedgerStore
import com.kinescope.app.DpiStrategyStore
import com.kinescope.app.NetClass
import com.kinescope.app.StrategyOutcome
import com.kinescope.desktop.platform.DesktopContext
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Patch 88: a new version of the app puts the whole bundled strategy list on offer at once and starts the strategy record again. */
class VersionResetTest {
    private fun tempContext(): DesktopContext {
        val root = Files.createTempDirectory("kinescope-version").toFile()
        return DesktopContext(File(root, "data"), File(root, "cache"))
    }

    private fun storeStaleList(context: DesktopContext) {
        File(context.filesDir, "dpi-strategies.txt").writeText("-d1\n-s1+s -d3+s\n")
    }

    @Test
    fun aListStoredByAnOlderBuildIsDroppedOnceAndTheBundledListIsOnOffer() {
        val context = tempContext()
        storeStaleList(context)
        assertEquals(2, DpiStrategyStore.downloaded(context).size)
        assertTrue(DpiStrategyStore.adoptVersion(context, "1.0.0"))
        assertTrue(DpiStrategyStore.downloaded(context).isEmpty())
        // The whole snapshot that ships with the build is on offer, not just the two stale lines.
        assertTrue(DpiStrategyStore.bundled(context).size >= 50)
        assertTrue(DpiStrategyStore.candidates(context).size >= DpiStrategyStore.bundled(context).size - 20)

        // The same version again changes nothing, even when a list was downloaded since.
        storeStaleList(context)
        assertFalse(DpiStrategyStore.adoptVersion(context, "1.0.0"))
        assertEquals(2, DpiStrategyStore.downloaded(context).size)

        // The next version drops it again.
        assertTrue(DpiStrategyStore.adoptVersion(context, "1.1.0"))
        assertTrue(DpiStrategyStore.downloaded(context).isEmpty())
    }

    @Test
    fun anUnknownVersionChangesNothing() {
        val context = tempContext()
        storeStaleList(context)
        assertFalse(DpiStrategyStore.adoptVersion(context, "0"))
        assertFalse(DpiStrategyStore.adoptVersion(context, " "))
        assertEquals(2, DpiStrategyStore.downloaded(context).size)
    }

    @Test
    fun theRecordStartsAgainAfterANewVersionAndNotBefore() {
        val context = tempContext()
        // A fresh install: nothing to clear, the version is only remembered.
        assertFalse(DpiLedgerStore.resetIfNewVersion(context, "1.0.0"))
        DpiLedgerStore.recordReal(context, NetClass.WIFI, "-d1", StrategyOutcome.REAL_OK)
        DpiLedgerStore.recordReal(context, NetClass.WIFI, "-d1", StrategyOutcome.REAL_BAD)
        assertEquals(1, DpiLedgerStore.load(context).size)
        assertFalse(DpiLedgerStore.resetIfNewVersion(context, "1.0.0"))
        assertEquals(1, DpiLedgerStore.load(context).size)
        assertTrue(DpiLedgerStore.resetIfNewVersion(context, "1.1.0"))
        assertTrue(DpiLedgerStore.load(context).isEmpty())
    }

    @Test
    fun aRecordFromABuildThatNeverStoredAVersionIsClearedByTheFirstNewOne() {
        val context = tempContext()
        DpiLedgerStore.recordReal(context, NetClass.WIFI, "-d1", StrategyOutcome.REAL_OK)
        assertTrue(DpiLedgerStore.resetIfNewVersion(context, "1.0.0"))
        assertTrue(DpiLedgerStore.load(context).isEmpty())
    }

    @Test
    fun theHistoryBehindTheColdStartSurvivesTheResetHalved() {
        val context = tempContext()
        assertFalse(DpiLedgerStore.resetIfNewVersion(context, "1.0.0"))
        repeat(4) { DpiLedgerStore.recordReal(context, NetClass.WIFI, "-d1", StrategyOutcome.REAL_OK) }
        assertTrue(DpiLedgerStore.resetIfNewVersion(context, "1.1.0"))
        // The report starts again; the history keeps half of what was found.
        assertTrue(DpiLedgerStore.load(context).isEmpty())
        val kept = DpiLedgerStore.loadHistory(context).values.single()
        assertEquals(2, kept.realOk)
        // New results add to it, and a further version halves the sum again.
        DpiLedgerStore.recordReal(context, NetClass.WIFI, "-d1", StrategyOutcome.REAL_OK)
        assertEquals(3, DpiLedgerStore.loadHistory(context).values.single().realOk)
        assertTrue(DpiLedgerStore.resetIfNewVersion(context, "1.2.0"))
        assertEquals(2, DpiLedgerStore.loadHistory(context).values.single().realOk)
    }
}
