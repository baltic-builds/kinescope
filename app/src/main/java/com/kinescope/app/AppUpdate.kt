package com.kinescope.app

import android.content.Context

// Patch 51: what happens when the app itself is installed or updated. Patch 55: the same for both.
//
// - A FRESH INSTALL or AN UPDATE: yt-dlp is updated (`YtOfflineApp`) and the community strategy list is refreshed (`AppUpdate.refreshStrategyListIfDue`:
//   once per version and every 30 days). Patch 65: whether the STRATEGIES are tested is decided by the network, not by the version
//   (`LaunchUpdate`: first launch, first launch on mobile data, a new Wi-Fi network). The per-version class checks are gone.

internal enum class LaunchKind { FIRST_INSTALL, UPDATED, SAME }

internal object AppUpdate {
    /**
     * Pure rule (unit-tested). [seenVersion] is the version code this logic last saw (0 = never); [initialSearchDone]
     * is the old marker of the first-run check, which tells a build that predates this logic from a fresh install.
     */
    fun classify(seenVersion: Long, currentVersion: Long, initialSearchDone: Boolean): LaunchKind = when {
        currentVersion <= 0L -> LaunchKind.SAME
        seenVersion == currentVersion -> LaunchKind.SAME
        seenVersion == 0L && !initialSearchDone -> LaunchKind.FIRST_INSTALL
        else -> LaunchKind.UPDATED
    }

    /** Called once per start of the main process: classifies this start and remembers the version. */
    fun onProcessStart(context: Context): LaunchKind {
        val current = DpiSearchService.appVersionCode(context)
        val kind = classify(DpiPrefs.seenVersion(context), current, DpiPrefs.hasRunInitialSearch(context))
        if (current > 0L) DpiPrefs.setSeenVersion(context, current)
        AppLog.i("AppUpdate", "launch kind=${kind.name.lowercase()} v=$current")
        return kind
    }

    /**
     * Patch 63: one line saying what the router still knows at this launch, so a report after an update shows that nothing was lost:
     * per connection class the chain, the stored test results and the real-use record, and the size of the long ledger. Blocking (reads
     * the preference files): call it off the main thread.
     */
    fun logKeptKnowledge(context: Context, kind: LaunchKind) {
        val perClass = NetClass.entries.joinToString(" ") { cls ->
            "${cls.key}:chain=${DpiStrategyStore.verifiedChain(context, cls).size},results=${DpiResultsStore.load(context, cls).size}," +
                "learned=${DpiPrefs.learned(context, cls).size}"
        }
        AppLog.i("AppUpdate", "kept kind=${kind.name.lowercase()} $perClass ledger=${DpiLedgerStore.load(context).size}")
    }

    /**
     * Blocking: refreshes the community strategy list from the repository, once for each version of the app (the first check of
     * a fresh install and the first check after an update both call it; the second finds the version recorded and does nothing).
     * A failed refresh is not recorded, so the next check tries again; the list that is already there keeps working.
     */
    fun refreshStrategyListIfDue(context: Context, now: Long = System.currentTimeMillis()) {
        val current = DpiSearchService.appVersionCode(context)
        // Patch 64: due when this version has not refreshed it yet, or when the last successful refresh is 30 days old
        // (the list had no calendar before: it was refreshed once per version only).
        val versionDone = current > 0L && DpiPrefs.listRefreshedVersion(context) == current
        if (versionDone && !MaintenanceSchedule.isStale(DpiPrefs.listUpdatedAt(context), now)) return
        refreshList(context)
    }

    /**
     * Patch 64: what the automatic update (`LaunchUpdate`) does before it tests the strategies: the community list, whatever the calendar says,
     * and yt-dlp (unless it was refreshed a moment ago, as a fresh install does at process start). Blocking.
     */
    fun refreshEverything(context: Context, now: Long = System.currentTimeMillis()) {
        // One block (the lock is reentrant): nothing else slips in between the list and the tool.
        synchronized(chainLock) {
            refreshList(context)
            refreshTool(context, now)
        }
    }

    /**
     * Patch 92: one step of the chain after an install or an update (`UpdateChain`): the community list, whatever the calendar says.
     * Returns its one-line outcome. Serialised with [refreshTool] and with the same steps run at the start of the process, so the list is
     * always finished before the download tool is touched and both are finished before a check starts.
     */
    fun refreshList(context: Context): String = synchronized(chainLock) { refreshStrategyList(context, DpiSearchService.appVersionCode(context)) }

    /** Patch 92: the other step: yt-dlp, unless it was refreshed a moment ago. Returns its outcome (the updater's status, `skipped` or `ERROR:...`). */
    fun refreshTool(context: Context, now: Long = System.currentTimeMillis(), force: Boolean = false): String = synchronized(chainLock) {
        if (force || now - Settings.getLastUpdateTimestamp(context) > RECENT_YTDLP_MS) YtDlpUpdater.updateBlocking(context) else "skipped (fresh)"
    }

    private val chainLock = Any()

    /** An update of yt-dlp newer than this is not repeated by the automatic update: ten minutes. */
    private const val RECENT_YTDLP_MS = 10L * 60L * 1000L

    private fun refreshStrategyList(context: Context, current: Long): String {
        val outcome = when (val result = DpiStrategyStore.update(context)) {
            is StrategyListUpdate.Updated -> {
                if (current > 0L) DpiPrefs.setListRefreshedVersion(context, current)
                "updated added=${result.added} total=${result.total}"
            }
            is StrategyListUpdate.Unchanged -> {
                if (current > 0L) DpiPrefs.setListRefreshedVersion(context, current)
                "same total=${result.total}"
            }
            is StrategyListUpdate.Failed -> "failed ${LogFormat.shortReason(result.reason)}"
        }
        AppLog.i("AppUpdate", "list $outcome")
        return outcome
    }
}
