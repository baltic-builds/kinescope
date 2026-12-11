package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.AppLog
import com.kinescope.app.BypassVpnController
import com.kinescope.app.DpiBypass
import com.kinescope.app.DpiEngine
import com.kinescope.app.DpiEngineSession
import com.kinescope.app.DpiPrefs
import com.kinescope.app.DpiResultsStore
import com.kinescope.app.DpiStrategyParser
import com.kinescope.app.DpiStrategyStore
import com.kinescope.app.NetClassWatcher
import com.kinescope.app.RandomCheck
import com.kinescope.app.Reach
import com.kinescope.app.SearchGoal
import com.kinescope.app.StrategyListUpdate
import com.kinescope.app.StrategyOutcome
import com.kinescope.app.UpdateChain
import com.kinescope.app.UpdateReason
import com.kinescope.desktop.platform.Str
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * What the strategy check shows on screen. [text] is already in the user's language. Patch 83: [failed] is true when the check ended
 * with nothing usable (no route to the hosts, no strategy, a crash): Home then shows its "all strategies failed" screen.
 */
data class SearchState(
    val running: Boolean = false,
    val text: String = "",
    val fraction: Float? = null,
    val finished: Boolean = false,
    val failed: Boolean = false
)

/** Patch 83: one strategy of the router's chain as Home lists it: its flower name, its 0-100 rating and the handshake time of its last test. */
data class StrategyRow(val line: String, val name: String, val rating: Int?, val handshakeMs: Int?)

/**
 * The bypass of the Windows app: the strategy check (the same shared search, ranking and router as on the phone) and the YouTube
 * route ("Watch YouTube"): one long-lived engine on a fixed local port that a dedicated browser window uses.
 *
 * The route watches itself: a health probe through the engine every [MONITOR_SECONDS]; two failures in a row mark the strategy as
 * weak evidence against it in the shared memory, and the engine restarts on the SAME port with the next strategy of the chain, so
 * the open browser window just carries on.
 */
class BypassManager(private val context: Context, private val downloads: DownloadManager) {
    private val searchMutable = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = searchMutable.asStateFlow()

    private val stopSearch = AtomicBoolean(false)
    private val searching = AtomicBoolean(false)

    @Volatile private var routeSession: DpiEngineSession? = null
    @Volatile private var routeLine: String? = null
    @Volatile var routePort: Int = 0
        private set
    private val routeStop = AtomicBoolean(false)
    private var monitor: Thread? = null

    // ---- strategy check --------------------------------------------------------------------------------------------

    fun isSearching(): Boolean = searching.get()

    /** Starts the check in the background: [full] tests every strategy, otherwise it stops at three good ones. No-op while one runs. */
    fun startSearch(full: Boolean) {
        if (!searching.compareAndSet(false, true)) return
        stopSearch.set(false)
        searchMutable.value = SearchState(running = true, text = Str("bypass_search_starting"))
        Thread({ runSearch(full) }, "strategy-search").apply { isDaemon = true }.start()
    }

    fun stopSearch() {
        stopSearch.set(true)
    }

    private fun runSearch(full: Boolean) {
        val resume = downloads.suspendAll()
        try {
            val cls = NetClassWatcher.current(context)
            val directWorks = DpiBypass.directConnectionWorks()
            val probeLine = (DpiStrategyStore.verifiedChain(context, cls) + DpiStrategyStore.candidates(context)).firstOrNull()
            if (probeLine != null && DpiBypass.reach(context, cls, probeLine) { stopSearch.get() } == Reach.NO_ROUTE) {
                finish(Str("bypass_search_no_route"))
                return
            }
            val results = DpiBypass.search(
                context,
                cls,
                goal = if (full) null else SearchGoal.GOOD,
                isCancelled = { stopSearch.get() },
                onProgress = { snapshot ->
                    val fraction = if (snapshot.total > 0) snapshot.index.toFloat() / snapshot.total else null
                    searchMutable.value = SearchState(
                        running = true,
                        text = Str("bypass_search_progress", snapshot.index, snapshot.total, snapshot.good),
                        fraction = fraction
                    )
                }
            )
            if (!DpiBypass.recordSearch(context, cls, results)) {
                finish(Str("bypass_search_network_changed"))
                return
            }
            if (stopSearch.get()) {
                val kept = results.any { it.fullPass && it.deepOk } &&
                    DpiBypass.applySearchResults(context, cls, results, keepProven = false, partial = true)
                finish(Str(if (kept) "bypass_search_partial" else "bypass_search_stopped"))
                return
            }
            DpiPrefs.setHasRunInitialSearch(context, true)
            DpiPrefs.setLastSearchAt(context, System.currentTimeMillis())
            if (DpiBypass.applySearchResults(context, cls, results, keepProven = false)) {
                DpiPrefs.setEnabled(context, true)
                finish(Str(if (directWorks) "bypass_search_found_direct" else "bypass_search_found"))
            } else {
                finish(Str("bypass_search_none"))
            }
        } catch (e: Exception) {
            AppLog.e("Bypass", "Strategy check failed", e)
            finish(Str("bypass_operation_failed"))
        } finally {
            searching.set(false)
            resume()
        }
    }

    /** The strategy in use by the route, or null when it is off. */
    fun activeLine(): String? = routeLine

    /**
     * Patch 79: the Home button, as on the phone (`DpiSearchService.startRefresh`): every way is a candidate in random order and the check
     * ends when three are confirmed at 85 or more (`SearchGoal.REFRESH`) or the list is used up; what works joins the router's list, what
     * does not leaves it. Downloads step aside while it runs. No-op while another check runs.
     */
    fun startRefresh() = startRandom(updateFirst = false)

    /**
     * Patch 79: the automatic update of the phone's rule (`LaunchUpdatePolicy`): on the first launch and on a network not updated on yet the
     * strategy list and yt-dlp are refreshed, then the strategies. Returns true when one was started (the 30-day upkeep then is not needed).
     */
    fun launchUpdateIfDue(): Boolean {
        if (!com.kinescope.desktop.platform.EngineBinary.file().isFile) return false
        if (DesktopLaunchUpdate.reason(context) == UpdateReason.NONE) return false
        startRandom(updateFirst = true)
        return searching.get()
    }

    private fun startRandom(updateFirst: Boolean) {
        if (!searching.compareAndSet(false, true)) return
        stopSearch.set(false)
        searchMutable.value = SearchState(running = true, text = Str("bypass_search_starting"))
        Thread({ runRandom(updateFirst); startRouteIfAsked() }, "strategy-refresh").apply { isDaemon = true }.start()
    }

    private fun runRandom(updateFirst: Boolean) {
        val resume = downloads.suspendAll()
        try {
            val cls = NetClassWatcher.current(context)
            val key = if (updateFirst) DesktopLaunchUpdate.currentKey() else null
            if (updateFirst) DesktopLaunchUpdate.markAttempt(context)
            // Patch 92: after an install or an update the order is fixed: the list, then yt-dlp, then EVERY strategy of the refreshed list
            // (`UpdateChain`, as on the phone); the Home button's refresh keeps its goal (three confirmed at 85 or more).
            val check = {
                RandomCheck.run(
                    context,
                    cls,
                    active = routeLine,
                    count = Int.MAX_VALUE,
                    goal = SearchGoal.REFRESH,
                    isCancelled = { stopSearch.get() },
                    waitIfPaused = {},
                    onProgress = { snapshot ->
                        val fraction = if (snapshot.total > 0) snapshot.index.toFloat() / snapshot.total else null
                        searchMutable.value = SearchState(
                            running = true,
                            text = Str("bypass_search_progress", snapshot.index, snapshot.total, snapshot.good),
                            fraction = fraction
                        )
                    },
                    full = updateFirst
                )
            }
            val report = if (updateFirst) {
                UpdateChain.run(
                    list = {
                        when (val result = DpiStrategyStore.update(context)) {
                            is StrategyListUpdate.Updated -> "updated added=${result.added} total=${result.total}"
                            is StrategyListUpdate.Unchanged -> "same total=${result.total}"
                            is StrategyListUpdate.Failed -> "failed ${result.reason}"
                        }
                    },
                    tool = {
                        val line = Tools.updateYtDlp()
                        DesktopSettings.setLastToolsUpdate(context, System.currentTimeMillis())
                        line ?: "failed"
                    },
                    check = check,
                    log = { AppLog.i("AppUpdate", it) }
                ).check
            } else {
                check()
            }
            // The update counts as done when it was not stopped and the engine could reach the hosts at all (the phone's rule).
            if (key != null && !stopSearch.get() && report.status != RandomCheck.NO_ROUTE && report.status != RandomCheck.NET_CHANGED) {
                DesktopLaunchUpdate.markDone(context, key)
            }
            if (report.tested > 0 || report.status == RandomCheck.DONE) {
                DpiPrefs.setHasRunInitialSearch(context, true)
                DpiPrefs.setLastSearchAt(context, System.currentTimeMillis())
            }
            finish(
                when {
                    stopSearch.get() && report.tested == 0 -> Str("bypass_search_stopped")
                    report.tested > 0 -> Str("bypass_search_found")
                    report.status == RandomCheck.NO_ROUTE -> Str("bypass_search_no_route")
                    else -> Str("bypass_search_none")
                }
            )
        } catch (e: Exception) {
            AppLog.e("Bypass", "Strategy refresh failed", e)
            finish(Str("bypass_operation_failed"))
        } finally {
            searching.set(false)
            resume()
        }
    }

    private fun finish(text: String) {
        // A check that found nothing usable (no route to the hosts, no strategy, a crash) is what Home calls "all strategies failed".
        val failed = text == Str("bypass_search_none") || text == Str("bypass_search_no_route") || text == Str("bypass_operation_failed")
        searchMutable.value = SearchState(running = false, text = text, finished = true, failed = failed)
    }

    private val enableAfterSearch = AtomicBoolean(false)

    /**
     * Patch 83: Home's "Find a way and enable" (and "Try again"): the refresh check, and when it leaves a strategy in the chain the
     * route comes up by itself (the browser window opens only when the setting asks for it, as with "Enable Route").
     */
    fun setUpAndEnable() {
        enableAfterSearch.set(true)
        startRefresh()
    }

    private fun startRouteIfAsked() {
        if (!enableAfterSearch.getAndSet(false)) return
        if (stopSearch.get() || isRouteActive()) return
        if (DpiStrategyStore.chain(context, NetClassWatcher.current(context)).isEmpty()) return // Home says why: the check found nothing
        watchYouTube()
    }

    /** Patch 83: the chain with ratings and test latency, best first, for the strategy card. */
    fun strategyRows(): List<StrategyRow> {
        val cls = NetClassWatcher.current(context)
        val book = DpiStrategyStore.names(context)
        val ratings = DpiPrefs.ratings(context, cls)
        val tests = DpiResultsStore.load(context, cls)
        return DpiStrategyStore.chain(context, cls).map { line ->
            StrategyRow(line, book.nameOf(line), ratings[line], tests[line]?.handshakeMs?.takeIf { it > 0 })
        }
    }

    // ---- strategy choice -----------------------------------------------------------------------------------------

    /** True while the router chooses: nothing is pinned for the current connection class. */
    fun isAutomatic(): Boolean = DpiPrefs.pinned(context, NetClassWatcher.current(context)) == null

    fun setAutomatic(on: Boolean) {
        val cls = NetClassWatcher.current(context)
        if (on) DpiPrefs.unpin(context, cls)
        else (DpiStrategyStore.chain(context, cls).firstOrNull())?.let { DpiPrefs.pin(context, cls, it) }
        if (isRouteActive()) restartRoute()
    }

    fun pinStrategy(line: String) {
        DpiPrefs.pin(context, NetClassWatcher.current(context), line)
        if (isRouteActive()) restartRoute()
    }

    /** The strategies of the current chain with their flower names, best first. */
    fun chainWithNames(): List<Pair<String, String>> {
        val cls = NetClassWatcher.current(context)
        val book = DpiStrategyStore.names(context)
        return DpiStrategyStore.chain(context, cls).map { it to book.nameOf(it) }
    }

    // ---- the YouTube route ---------------------------------------------------------------------------------------

    fun isRouteActive(): Boolean = BypassVpnController.state.value.active

    /**
     * Starts the route (if it is not up). Patch 80: the browser window opens only when the setting asks for it (or [forceOpen]); otherwise
     * the person watches in their own browser, pointed at the proxy shown on Home. Returns a message key when something failed, else null.
     */
    fun watchYouTube(forceOpen: Boolean = false): String? {
        if (!isRouteActive() && !startRoute()) {
            return BypassVpnController.state.value.errorKey ?: "bypass_route_failed"
        }
        if (!forceOpen && !DesktopSettings.watchOpenBrowser(context)) return null
        return if (BrowserLauncher.launch(DesktopSettings.watchBrowser(context), routePort)) null else "bypass_no_browser"
    }

    /** Patch 80: the Stop button of Home (the phone's Stop): ends a running check and turns the route off. */
    fun stopAll() {
        stopSearch.set(true)
        stopRoute()
    }

    @Synchronized
    fun startRoute(): Boolean {
        if (isRouteActive()) return true
        // A new attempt wipes the verdict of the last check, so a stale "failed" cannot come back when the route is later turned off.
        if (searchMutable.value.failed) searchMutable.value = searchMutable.value.copy(failed = false)
        BypassVpnController.update { it.copy(starting = true, errorKey = null) }
        routeStop.set(false)
        val ok = bringUpOnChain(null)
        BypassVpnController.update { it.copy(starting = false, active = ok, errorKey = if (ok) null else "bypass_route_failed") }
        if (ok) {
            monitor = Thread(::monitorLoop, "route-monitor").apply { isDaemon = true; start() }
        }
        return ok
    }

    @Synchronized
    fun stopRoute() {
        routeStop.set(true)
        monitor?.interrupt()
        monitor = null
        routeSession?.close()
        routeSession = null
        routeLine = null
        DpiEngine.reclaimVpn()
        BypassVpnController.update { it.copy(starting = false, active = false) }
    }

    private fun restartRoute() {
        stopRoute()
        startRoute()
    }

    /** Starts the engine with the first strategy of the chain that comes up and passes a health probe; [skip] is tried last. */
    private fun bringUpOnChain(skip: String?): Boolean {
        val cls = NetClassWatcher.current(context)
        val chain = DpiStrategyStore.chain(context, cls).let { c -> if (skip != null && c.size > 1) c.filterNot { it == skip } + skip else c }
        for (line in chain) {
            val parsed = DpiStrategyParser.parse(line) as? DpiStrategyParser.Parsed.Ok ?: continue
            val session = DpiEngine.startForVpn(context, parsed.args, preferredPort = routePort.takeIf { it > 0 }) ?: continue
            if (DpiBypass.checkHealth(session.port).ok) {
                routeSession = session
                routeLine = line
                routePort = session.port
                AppLog.i("Route", "up port=${session.port}")
                return true
            }
            DpiPrefs.recordOutcome(context, cls, line, StrategyOutcome.SOFT_BAD)
            session.close()
        }
        return false
    }

    private fun monitorLoop() {
        var failures = 0
        while (!routeStop.get()) {
            try {
                Thread.sleep(MONITOR_SECONDS * 1_000L)
            } catch (_: InterruptedException) {
                return
            }
            if (routeStop.get()) return
            val session = routeSession
            val alive = session != null && session.isAlive && DpiBypass.checkHealth(session.port, tries = 1).ok
            if (alive) {
                failures = 0
                routeLine?.let { DpiPrefs.recordOutcome(context, NetClassWatcher.current(context), it, StrategyOutcome.REAL_OK) }
                continue
            }
            failures++
            if (failures < 2) continue
            failures = 0
            val bad = routeLine
            AppLog.w("Route", "route unhealthy, switching strategy")
            if (bad != null) DpiPrefs.recordOutcome(context, NetClassWatcher.current(context), bad, StrategyOutcome.SOFT_BAD)
            synchronized(this) {
                if (routeStop.get()) return
                routeSession?.close()
                routeSession = null
                DpiEngine.reclaimVpn()
                val ok = bringUpOnChain(bad)
                BypassVpnController.update { it.copy(active = ok, errorKey = if (ok) null else "bypass_route_failed") }
                if (!ok) return
            }
        }
    }

    // ---- maintenance ---------------------------------------------------------------------------------------------

    /** Every 30 days: refresh the strategy list and update yt-dlp. Runs in the background; a failure is only logged. */
    fun maintenanceIfDue(now: Long = System.currentTimeMillis()) {
        if (now - DesktopSettings.lastToolsUpdate(context) < THIRTY_DAYS_MS) return
        Thread({
            runCatching { DpiStrategyStore.update(context) }.onFailure { AppLog.e("Maintenance", "Strategy list refresh failed", it) }
            runCatching { Tools.updateYtDlp() }
            DesktopSettings.setLastToolsUpdate(context, System.currentTimeMillis())
        }, "maintenance").apply { isDaemon = true }.start()
    }

    private companion object {
        const val MONITOR_SECONDS = 20L
        const val THIRTY_DAYS_MS = 30L * 24 * 60 * 60 * 1000
    }
}
