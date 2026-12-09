package com.kinescope.desktop.core

import com.kinescope.app.AppLog
import com.kinescope.app.DpiStrategyStore
import com.kinescope.app.NetClassWatcher
import com.kinescope.desktop.platform.DesktopContext
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock

/** The services of the running app, created once in [init]. The screens read them from here (one user, one window, one process). */
object AppServices {
    lateinit var context: DesktopContext
        private set
    lateinit var downloads: DownloadManager
        private set
    lateinit var bypass: BypassManager
        private set

    /** Set by the window layer: shows a tray notification. */
    @Volatile var notifier: (String, String) -> Unit = { _, _ -> }

    private var lock: FileLock? = null
    private var lockFile: RandomAccessFile? = null

    /**
     * True when no other copy of the app is running (a lock file in the data folder; released when the process ends).
     * Patch 87: a second launch no longer exits in silence: `Main.kt` asks the running copy to show its window ([InstanceSignal]) and says so
     * when that copy does not answer.
     */
    fun acquireSingleInstance(dir: File = com.kinescope.desktop.platform.AppDirs.root): Boolean {
        return try {
            val raf = RandomAccessFile(File(dir, "app.lock"), "rw")
            val taken = raf.channel.tryLock()
            if (taken == null) {
                raf.close()
                false
            } else {
                lockFile = raf
                lock = taken
                true
            }
        } catch (_: Exception) {
            true
        }
    }

    fun init(version: String) {
        context = com.kinescope.desktop.platform.DesktopContext()
        AppLog.init(context)
        DesktopSettings.applyLanguage(context)
        // Patch 88: a new version puts the whole bundled strategy list on offer at once and starts the strategy record again.
        DpiStrategyStore.adoptVersion(context, version)
        com.kinescope.app.DpiLedgerStore.resetIfNewVersion(context, version)
        StartupLog.note("core up")
        // Patch 87: the copy of the bundled programs runs in the background; the window does not wait for it.
        Tools.seedInBackground(version)
        NetClassWatcher.start(context)
        DpiStrategyStore.seedStartingChains(context)
        downloads = DownloadManager(context) { title, text -> notifier(title, text) }
        bypass = BypassManager(context, downloads)
        downloads.start()
        AppLog.i("App", "started v=$version os=${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        // Patch 79: the phone's rule (LaunchUpdatePolicy): the first launch and a launch on a network not updated on yet refresh the
        // strategy list and yt-dlp and then test the strategies; a known network runs nothing. Off the UI thread: it runs `netsh`.
        StartupLog.note("services up")
        Thread({
            Tools.awaitReady()
            val started = runCatching { bypass.launchUpdateIfDue() }.getOrDefault(false)
            if (!started) bypass.maintenanceIfDue()
        }, "launch-update").apply { isDaemon = true }.start()
    }

    fun shutdown() {
        runCatching { bypass.stopRoute() }
        runCatching { com.kinescope.app.DpiEngine.stopAll() }
    }
}
