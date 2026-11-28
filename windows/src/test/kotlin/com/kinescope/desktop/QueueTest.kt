package com.kinescope.desktop

import com.kinescope.app.DownloadJobStore
import com.kinescope.app.JobState
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.DownloadManager
import com.kinescope.desktop.core.EnqueueResult
import com.kinescope.desktop.core.Library
import com.kinescope.desktop.platform.DesktopContext
import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Test

/** The queue against a fake `yt-dlp` shell script (Unix only; on Windows the real tools are exercised by the release smoke test). */
class QueueTest {
    @Test
    fun aLinkIsDownloadedMovedToTheLibraryAndJournalled() {
        assumeFalse("needs a POSIX shell", System.getProperty("os.name").orEmpty().startsWith("Windows"))
        val home = Files.createTempDirectory("kinescope-queue").toFile()
        // AppDirs follows LOCALAPPDATA, which the Gradle test task points at a scratch folder (see build.gradle.kts).
        val tools = com.kinescope.desktop.platform.AppDirs.tools
        File(tools, "yt-dlp.exe").apply {
            writeText("#!/bin/bash\necho \"[download]  50.0% of 5MiB at 1MiB/s ETA 00:01\"\necho \"\$@\" > \"fake [abc].mp4\"\n")
            setExecutable(true)
        }
        listOf("qjs.exe", "ffmpeg.exe").forEach { File(tools, it).apply { writeText("#!/bin/sh\n"); setExecutable(true) } }

        val ctx = DesktopContext(File(home, "data"), File(home, "cache"))
        val out = File(home, "out")
        DesktopSettings.setBypassForDownloads(ctx, false)
        DesktopSettings.setDownloadDir(ctx, out)
        val manager = DownloadManager(ctx)
        manager.start()
        assertTrue(manager.enqueue("not a link") is EnqueueResult.NotALink)
        val added = manager.enqueue("https://www.youtube.com/watch?v=dQw4w9WgXcQ") as EnqueueResult.Added
        assertTrue(manager.enqueue("https://youtu.be/dQw4w9WgXcQ") is EnqueueResult.Duplicate)
        var waited = 0
        while (waited < 150 && DownloadJobStore.find(ctx, added.id)?.state != JobState.DONE) { Thread.sleep(100); waited++ }
        assertEquals(JobState.DONE, DownloadJobStore.find(ctx, added.id)?.state)
        assertEquals(1, Library.list(out).size)
    }
}
