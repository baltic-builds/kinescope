package com.kinescope.app

import android.app.Application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class YtOfflineApp : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    var isReady: Boolean = false
        private set

    override fun onCreate() {
        super.onCreate()
        // The ":dpi" and ":dpi_vpn" engine-host processes (DpiEngineService /
        // DpiVpnEngineService) also run Application.onCreate(). Without this guard they
        // repeated queue recovery, MediaStore cleanup and the yt-dlp updater every time an
        // engine process spawned, racing the real download worker in the main process over
        // the shared job journal. Only the main process continues past this point.
        if (Application.getProcessName() != packageName) return
        AppLog.init(this)
        installCrashLogger()
        // Patch 53: follow the connection (Wi-Fi or mobile data): Home shows the strategies of the one the phone is on.
        NetClassWatcher.start(this)
        // Patch 51: a fresh install, an update or the same build (see AppUpdate). Patch 55: an install and an update both refresh
        // yt-dlp below; the strategies are checked by MainActivity (the community list is refreshed just before that check).
        val launch = AppUpdate.onProcessStart(this)
        // Patch 88: a new version of the app puts the whole bundled strategy list on offer at once (a list stored by an older build is dropped;
        // the update below downloads the current one) and starts the strategy record again. Small preference files, so done here, before
        // the first screen reads the list.
        val versionKey = DpiSearchService.appVersionCode(this).toString()
        DpiStrategyStore.adoptVersion(this, versionKey)
        DpiLedgerStore.resetIfNewVersion(this, versionKey)

        appScope.launch {
            AppUpdate.logKeptKnowledge(this@YtOfflineApp, launch)
            // Rebuild the visible queue without doing journal/MediaStore I/O
            // on the main thread. Any job that died mid-execution is exposed
            // as INTERRUPTED and requires an explicit retry.
            DownloadJobStore.restoreToBus(this@YtOfflineApp)
            isReady = EngineController.ensureReady(this@YtOfflineApp)
            if (isReady) {
                // Best-effort freshness without hitting the updater on every
                // process start. Patch 46: every 25 days (MaintenanceSchedule),
                // not every 12 hours. Recovery inside DownloadService can still
                // force an immediate nightly refresh after a YouTube block, and
                // Settings has a manual Update.
                val lastUpdate = Settings.getLastUpdateTimestamp(this@YtOfflineApp)
                // Patch 51: an app update refreshes yt-dlp at once, whatever the calendar says. Patch 55: so does the first launch.
                // Patch 92: an install or an update refreshes the list FIRST and yt-dlp second (`AppUpdate.refreshEverything`, one step after
                // the other and serialised with the automatic update's own steps); the check of the strategies starts after both.
                if (launch != LaunchKind.SAME) {
                    AppUpdate.refreshEverything(this@YtOfflineApp)
                } else if (MaintenanceSchedule.isStale(lastUpdate, System.currentTimeMillis())) {
                    AppUpdate.refreshTool(this@YtOfflineApp, force = true)
                }
            }
            // Patch 64: the community strategy list follows the same calendar (30 days) and an install or an update; it needs no engine.
            AppUpdate.refreshStrategyListIfDue(this@YtOfflineApp)
        }
    }

    private fun installCrashLogger() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            AppLog.e("Crash", "Uncaught exception on ${thread.name}", throwable)
            previous?.uncaughtException(thread, throwable)
        }
    }
}
