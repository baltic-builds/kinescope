package com.kinescope.desktop.core

import com.kinescope.app.AppLog
import com.kinescope.app.DpiPrefs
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

    /** True when no other copy of the app is running (a lock file in the data folder; released when the process ends). */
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
        Tools.seed(version)
        NetClassWatcher.start(context)
        DpiStrategyStore.seedStartingChains(context)
        downloads = DownloadManager(context) { title, text -> notifier(title, text) }
        bypass = BypassManager(context, downloads)
        downloads.start()
        bypass.maintenanceIfDue()
        AppLog.i("App", "started v=$version os=${System.getProperty("os.name")} ${System.getProperty("os.version")}")
        // First launch: look for working strategies automatically (the same quick check as the phone's first launch).
        if (!DpiPrefs.hasRunInitialSearch(context) && com.kinescope.desktop.platform.EngineBinary.file().isFile) bypass.startSearch(full = false)
    }

    fun shutdown() {
        runCatching { bypass.stopRoute() }
        runCatching { com.kinescope.app.DpiEngine.stopAll() }
    }
}
