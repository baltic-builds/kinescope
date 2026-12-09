package com.kinescope.desktop

import com.kinescope.desktop.core.CrashGuard
import com.kinescope.desktop.core.InstanceSignal
import com.kinescope.desktop.core.StartupLog
import com.kinescope.desktop.core.Tools
import com.kinescope.desktop.core.formatCrash
import com.kinescope.desktop.platform.AppDirs
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Patch 87: a launch is never silent (crash log, startup log, second launch), and the tools are copied off the interface thread. */
class StartupTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test
    fun aCrashEntryNamesTheBuildTheThreadTheSystemAndTheError() {
        val text = formatCrash("1.2.3", "AWT-EventQueue-0", IllegalStateException("boom"), 0L)
        assertTrue(text, text.startsWith("=== 1970-01-01T00:00:00Z kinescope=1.2.3 thread=AWT-EventQueue-0"))
        assertTrue(text.contains("os=") && text.contains("java="))
        assertTrue(text.contains("java.lang.IllegalStateException: boom"))
    }

    @Test
    fun onlyErrorsThatLeaveTheAppUnusableAreFatal() {
        assertTrue(CrashGuard.isFatal("main", RuntimeException()))
        assertTrue(CrashGuard.isFatal("AWT-EventQueue-0", RuntimeException()))
        assertTrue(CrashGuard.isFatal("worker-3", UnsatisfiedLinkError("skiko")))
        assertFalse(CrashGuard.isFatal("strategy-refresh", RuntimeException()))
        assertFalse(CrashGuard.isFatal("tools-seed", java.io.IOException()))
    }

    @Test
    fun theCrashReportIsWrittenWithoutAWindowWhenAskedNotTo() {
        val dir = tmp.newFolder()
        val file = CrashGuard.report("9.9.9", "main", RuntimeException("x"), dir, showWindow = false)
        assertEquals(StartupLog.crashFile(dir).path, file?.path)
        assertTrue(file!!.readText().contains("kinescope=9.9.9"))
        assertTrue(StartupLog.file(dir).readText().contains("uncaught error in main"))
    }

    @Test
    fun theStartupLogAppendsAndAnOversizedOldOneIsDropped() {
        val dir = tmp.newFolder()
        StartupLog.note("one", dir, 0L)
        StartupLog.note("two", dir, 1_000L)
        assertEquals(2, StartupLog.file(dir).readLines().size)
        StartupLog.file(dir).writeText("x".repeat(300 * 1024))
        StartupLog.begin(dir)
        assertFalse(StartupLog.file(dir).exists())
    }

    @Test
    fun aSecondLaunchIsAnsweredWhenTheRunningCopyTakesTheRequest() {
        val dir = tmp.newFolder()
        var polls = 0
        val answered = InstanceSignal.ask(dir, timeoutMs = 1_000, pollMs = 100, sleep = {
            polls++
            if (polls == 3) assertTrue(InstanceSignal.take(dir))
        })
        assertTrue(answered)
        assertEquals(3, polls)
        assertFalse(InstanceSignal.take(dir))
    }

    @Test
    fun aSecondLaunchGivesUpWhenNobodyAnswersAndLeavesNoRequestBehind() {
        val dir = tmp.newFolder()
        assertFalse(InstanceSignal.ask(dir, timeoutMs = 300, pollMs = 100, sleep = {}))
        assertFalse(InstanceSignal.take(dir))
    }

    @Test
    fun theToolsAreCopiedInTheBackgroundAndNothingWaitsWhenNoneWasStarted() {
        assertTrue(Tools.awaitReady(1))
        val bundled = tmp.newFolder("bundled")
        File(bundled, "zz-first.dll").writeText("one")
        File(bundled, "zz-second.dll").writeText("two")
        val previous = System.getProperty("compose.application.resources.dir")
        System.setProperty("compose.application.resources.dir", bundled.path)
        try {
            Tools.seedInBackground("t-87-a")
            assertTrue(Tools.awaitReady(20_000))
            assertEquals("one", File(AppDirs.tools, "zz-first.dll").readText())
            assertFalse(File(AppDirs.tools, "zz-first.dll.part").exists())

            // A new app version with a changed small program replaces it; an unchanged one is left alone.
            File(bundled, "zz-first.dll").writeText("ONE")
            Tools.seed("t-87-b")
            assertEquals("ONE", File(AppDirs.tools, "zz-first.dll").readText())
            val before = File(AppDirs.tools, "zz-second.dll").lastModified()
            Tools.seed("t-87-c")
            assertEquals(before, File(AppDirs.tools, "zz-second.dll").lastModified())
        } finally {
            if (previous == null) System.clearProperty("compose.application.resources.dir") else System.setProperty("compose.application.resources.dir", previous)
            File(AppDirs.tools, "zz-first.dll").delete()
            File(AppDirs.tools, "zz-second.dll").delete()
        }
    }

    @Test
    fun aBigFileIsComparedBySizeAndASmallOneByItsBytes() {
        val a = tmp.newFile("a.bin")
        val b = tmp.newFile("b.bin")
        a.writeText("same")
        b.writeText("same")
        assertFalse(Tools.needsCopy(a, b))
        b.writeText("diff")
        assertTrue(Tools.needsCopy(a, b))
        b.writeText("longer")
        assertTrue(Tools.needsCopy(a, b))
        assertTrue(Tools.needsCopy(a, File(tmp.root, "missing.bin")))
    }
}
