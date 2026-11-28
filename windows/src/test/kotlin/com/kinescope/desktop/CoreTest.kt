package com.kinescope.desktop

import android.content.Context
import com.kinescope.app.DownloadJobStore
import com.kinescope.app.FailureKind
import com.kinescope.app.JobState
import com.kinescope.app.QualityId
import com.kinescope.app.StoredDownloadJob
import com.kinescope.desktop.platform.DesktopContext
import com.kinescope.desktop.platform.StringTable
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    private fun tempContext(): DesktopContext {
        val root = Files.createTempDirectory("kinescope-test").toFile()
        return DesktopContext(File(root, "data"), File(root, "cache"))
    }

    // ---- shim: preferences keep their types and survive a restart ----

    @Test
    fun preferencesKeepTypesAcrossRestart() {
        val root = Files.createTempDirectory("kinescope-prefs").toFile()
        val first = DesktopContext(File(root, "data"), File(root, "cache"))
        first.getSharedPreferences("p", Context.MODE_PRIVATE).edit()
            .putString("s", "x").putLong("l", 1L shl 40).putInt("i", 7).putBoolean("b", true).putFloat("f", 1.5f)
            .putStringSet("set", setOf("a", "b")).apply()
        val second = DesktopContext(File(root, "data"), File(root, "cache")).getSharedPreferences("p", Context.MODE_PRIVATE)
        assertEquals("x", second.getString("s", null))
        assertEquals(1L shl 40, second.getLong("l", 0))
        assertEquals(7, second.getInt("i", 0))
        assertTrue(second.getBoolean("b", false))
        assertEquals(1.5f, second.getFloat("f", 0f), 0f)
        assertEquals(setOf("a", "b"), second.getStringSet("set", null))
        second.edit().remove("s").apply()
        assertFalse(second.contains("s"))
    }

    @Test
    fun corruptPreferencesFileStartsEmpty() {
        val root = Files.createTempDirectory("kinescope-bad").toFile()
        val file = File(root, "data/prefs/p.json").also { it.parentFile.mkdirs(); it.writeText("{not json") }
        val prefs = DesktopContext(File(root, "data"), File(root, "cache")).getSharedPreferences("p", Context.MODE_PRIVATE)
        assertEquals("d", prefs.getString("k", "d"))
        assertTrue(File(file.path + ".corrupt").exists())
    }

    // ---- strings ----

    @Test
    fun androidEscapesAreUnescaped() {
        assertEquals("It's \"x\"\nok…", StringTable.unescape("It\\'s \\\"x\\\"\\nok\\u2026"))
        assertEquals("quoted text", StringTable.unescape("\"quoted text\""))
    }

    @Test
    fun everyStringTheDesktopCodeAsksForExists() {
        val base = File(System.getProperty("kinescope.windows.dir") ?: ".")
        val sources = File(base, "src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue("sources not found from $base", sources.isNotEmpty())
        val used = sources.flatMap { Regex("""Str\("([a-z0-9_]+)"[,)]"""").findAll(it.readText()).map { m -> m.groupValues[1] }.toList() }.toSet()
        val missing = used.filterNot { StringTable.hasString(it) }
        assertTrue("strings missing: $missing", missing.isEmpty())
    }

    @Test
    fun russianCoversEveryDesktopString() {
        val en = StringTable.load("/desktop-res/values/strings.xml").strings.keys
        val ru = StringTable.load("/desktop-res/values-ru/strings.xml").strings.keys
        assertEquals(emptySet<String>(), en - ru)
        assertEquals(emptySet<String>(), ru - en)
    }

    @Test
    fun flowerPaletteComesFromTheSharedStrings() {
        assertTrue(StringTable.array("strategy_flowers", "en").size >= 50)
        assertTrue(StringTable.array("strategy_flowers", "ru").size >= 50)
    }

    // ---- job journal ----

    private fun job(id: String, state: JobState) = StoredDownloadJob(
        id, "https://www.youtube.com/watch?v=$id", id, QualityId.VIDEO_720, state, null, "Kinescope", 1L, 1L
    )

    @Test
    fun journalRoundTripsAndRecoversRunningJobsAsInterrupted() {
        val ctx = tempContext()
        DownloadJobStore.upsert(ctx, job("aaaaaaaaaaa", JobState.RUNNING))
        DownloadJobStore.upsert(ctx, job("bbbbbbbbbbb", JobState.DONE))
        assertEquals(2, DownloadJobStore.load(ctx).size)
        com.kinescope.app.DownloadQueueBus.replace(emptyList())
        DownloadJobStore.restoreToBus(ctx)
        val recovered = DownloadJobStore.find(ctx, "aaaaaaaaaaa")!!
        assertEquals(JobState.INTERRUPTED, recovered.state)
        assertEquals(FailureKind.CANCELLED, recovered.failureKind)
        assertEquals(JobState.DONE, DownloadJobStore.find(ctx, "bbbbbbbbbbb")!!.state)
        assertEquals(listOf("aaaaaaaaaaa"), com.kinescope.app.DownloadQueueBus.jobs.value.map { it.id })
    }

    @Test
    fun activeDuplicateIsFoundButFinishedOnesAreNot() {
        val ctx = tempContext()
        DownloadJobStore.upsert(ctx, job("ccccccccccc", JobState.QUEUED))
        DownloadJobStore.upsert(ctx, job("ddddddddddd", JobState.STOPPED))
        assertTrue(DownloadJobStore.findActiveDuplicate(ctx, "ccccccccccc") != null)
        assertNull(DownloadJobStore.findActiveDuplicate(ctx, "ddddddddddd"))
    }
}
