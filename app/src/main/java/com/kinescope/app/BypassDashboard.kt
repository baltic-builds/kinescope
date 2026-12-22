package com.kinescope.app

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

// The home surface shows live tunnel status, automatic selection and the round power button (patch 92: the "Watch YouTube" button is gone).
// Patch 58: automatic off reveals five manual choices for the current class; Settings keeps the full list.
// Patch 56: a refresh button in the card's top-right corner (five random ways are checked, the working ones join the router's list),
// the router's last change under "Way N of M", a soft glow on the card in both states, a pill-shaped main button. The two strategy
// groups are drawn by their own card (`StrategyGroupsCard.kt`).

/** The result messages of a finished search that still make sense on a card that says "not set up". */
private val SETUP_MESSAGES = setOf(
    R.string.bypass_search_none,
    R.string.bypass_search_no_route,
    R.string.bypass_search_stopped,
    R.string.bypass_operation_failed
)

/** The preferences the dashboard reads; they are plain SharedPreferences, not a flow. */
private class DashPrefs(
    /** The connection the strategies below are for (Wi-Fi or mobile data), patch 53. */
    val cls: NetClass,
    val waysReady: Int,
    val verifiedAt: Long,
    /** The strategy the user pinned; null while the choice is automatic. */
    val pinned: String?,
    /** The pinned one, else the tunnel's actual route when known, else the chain head. */
    val selected: String?,
    /** Patch 58: this class's five best manual choices and the ratings their labels show. */
    val choices: List<String>,
    val ratings: Map<String, Int>
)

private data class DashPalette(val container: Color, val primary: Color, val secondary: Color, val divider: Color)

@Composable
internal fun BypassDashboard(
    tunnel: BypassVpnUiState,
    jobs: List<DownloadJobStatus>,
    onStopTunnel: () -> Unit,
    onOpenApp: () -> Unit,
    requestNotifications: () -> Unit
) {
    val context = LocalContext.current
    val search by DpiSearchController.state.collectAsState()
    val traffic by BypassVpnController.traffic.collectAsState()
    val activeLine by BypassVpnController.activeLine.collectAsState()
    val routerEvent by BypassVpnController.lastEvent.collectAsState()
    // Patch 53: the card shows the strategies of the connection the phone is on, and follows a change from Wi-Fi to mobile data.
    val netClass by NetClassWatcher.state.collectAsState()
    val cls = netClass ?: NetClass.WIFI

    val activeDownloads = jobs.count {
        it.state == JobState.PREPARING || it.state == JobState.RUNNING ||
            it.state == JobState.PROCESSING || it.state == JobState.SAVING
    }

    // Read again whenever something that can change them happens: a search starting or finishing, the tunnel coming
    // up or going down (an "Update" from its notification can change the chain), or a pick on this card.
    var prefsVersion by remember { mutableIntStateOf(0) }
    val prefs = remember(
        search.running, search.resultMessageRes, search.randomResult, tunnel.active,
        activeLine, routerEvent, prefsVersion, cls
    ) {
        // chain() first: a connection that was never tested borrows the other one's chain here.
        val chain = DpiStrategyStore.chain(context, cls)
        val pinned = DpiPrefs.pinned(context, cls)
        // Automatic off must pin the route that is really carrying the tunnel, not a stale chain head.
        val selected = pinned ?: activeLine?.takeIf { it in chain } ?: chain.firstOrNull()
        val ratings = if (pinned == null) emptyMap() else DpiPrefs.ratings(context, cls)
        val choices = if (pinned == null) {
            emptyList()
        } else {
            StrategyRank.manualChoices(
                DpiStrategyStore.candidates(context),
                ratings,
                DpiResultsStore.load(context, cls),
                StrategyPriority.forClass(cls)
            )
        }
        DashPrefs(
            cls = cls,
            waysReady = chain.size,
            verifiedAt = DpiPrefs.verifiedAt(context, cls),
            pinned = pinned,
            selected = selected,
            choices = choices,
            ratings = ratings
        )
    }

    val model = bypassDashboardModel(
        BypassDashInputs(
            waysReady = prefs.waysReady,
            tunnel = when {
                tunnel.active -> TunnelPhase.ACTIVE
                tunnel.starting -> TunnelPhase.STARTING
                else -> TunnelPhase.OFF
            },
            flow = traffic.verdict,
            searching = search.running,
            // Patch 56: a refresh is quiet: the controls stay, only the strip shows it.
            searchBackground = search.random,
            activeDownloads = activeDownloads,
            tunnelError = tunnel.errorRes != null
        )
    )

    val startCheck: () -> Unit = {
        AppLog.i("BypassDashboard", "home check start ways=${prefs.waysReady}")
        // The search runs in a foreground service: its notification needs the permission first (as in Settings).
        requestNotifications()
        ForceRefresh.start(context, RefreshKind.GOAL)
    }
    val startRefresh: () -> Unit = {
        AppLog.i("BypassDashboard", "home refresh start net=${prefs.cls.key}")
        // Patch 64: stops the downloads, the tunnel and any search, refreshes until three ways are confirmed at 85 or more, then starts
        // them again (`ForceRefresh`). Like any search it runs in a foreground service whose notification needs the permission.
        requestNotifications()
        ForceRefresh.start(context, RefreshKind.GOAL)
    }
    val setAuto: (Boolean) -> Unit = setAuto@{ on ->
        if (on) {
            DpiPrefs.unpin(context, prefs.cls)
        } else {
            DpiPrefs.pin(context, prefs.cls, prefs.selected ?: return@setAuto)
        }
        prefsVersion++
        AppLog.i("BypassDashboard", "home auto=${if (on) "on" else "off"}")
        Toast.makeText(
            context,
            if (on) R.string.strategy_unpinned else R.string.strategy_pinned_done,
            Toast.LENGTH_SHORT
        ).show()
    }

    val selectStrategy: (String) -> Unit = { line ->
        DpiPrefs.pin(context, prefs.cls, line)
        // Patch 64: a running tunnel is taken down and built again on the chosen strategy.
        BypassVpnService.rebuild(context)
        prefsVersion++
        AppLog.i("BypassDashboard", "home manual net=${prefs.cls.key}")
        Toast.makeText(context, R.string.strategy_pinned_done, Toast.LENGTH_SHORT).show()
    }

    val scheme = MaterialTheme.colorScheme

    // Kinescope 001: one primary control, one readable status.
    val power = dashPower(model, tunnel.errorRes != null)
    val connected = model.tunnel == DashTunnelState.ON
    val warning = model.tunnel == DashTunnelState.NO_ANSWER
    val starting = model.tunnel == DashTunnelState.STARTING
    val failed = tunnel.errorRes != null && !tunnel.active && !tunnel.starting

    val palette = DashPalette(
        container = scheme.surface,
        primary = scheme.onSurface,
        secondary = scheme.onSurfaceVariant,
        divider = scheme.outlineVariant
    )

    val headline = when {
        starting -> R.string.bypass_starting_short
        warning -> R.string.dash_pulse_lost
        model.headline == DashHeadline.CHECKING -> R.string.dash_headline_checking
        model.headline == DashHeadline.SETUP -> R.string.dash_headline_setup
        connected -> R.string.dash_headline_on
        else -> R.string.dash_headline_off
    }

    val headlineText = stringResource(headline)
    val actionDescription = when (power.tap) {
        DashTap.START_CHECK -> stringResource(R.string.dash_check_ways)
        DashTap.STOP_CHECK -> stringResource(R.string.bypass_stop_search)
        DashTap.STOP_TUNNEL -> stringResource(R.string.dash_tunnel_off)
        DashTap.OPEN_APP -> stringResource(R.string.dash_youtube_label)
    }

    val setupMessage = search.resultMessageRes?.takeIf { it in SETUP_MESSAGES }
    val errorRes = tunnel.errorRes

    val detail = when {
        failed && errorRes != null -> stringResource(errorRes)
        warning -> stringResource(R.string.dash_youtube_no_answer)
        starting -> stringResource(R.string.bypass_notification_starting)
        model.headline == DashHeadline.CHECKING -> null
        model.headline == DashHeadline.SETUP ->
            stringResource(setupMessage ?: R.string.dash_sub_setup)
        netClass == null -> stringResource(R.string.error_no_internet)
        connected && traffic.position > 0 && traffic.total > 0 ->
            stringResource(prefs.cls.labelRes()) + " · " +
                stringResource(R.string.dash_way, traffic.position, traffic.total)
        else -> stringResource(prefs.cls.labelRes()) + " · " + waysReadyText(prefs)
    }

    val statusColor = when {
        failed || warning -> scheme.error
        connected -> YtOfflineExtras.colors.success
        else -> palette.primary
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = palette.container,
        tonalElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                PowerCircle(
                    state = power,
                    description = "$headlineText. $actionDescription"
                ) {
                    when (power.tap) {
                        DashTap.START_CHECK -> startCheck()
                        DashTap.STOP_CHECK -> DpiSearchService.stop(context)
                        DashTap.OPEN_APP -> onOpenApp()
                        DashTap.STOP_TUNNEL -> onStopTunnel()
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            Text(
                text = headlineText,
                style = MaterialTheme.typography.headlineSmall,
                color = statusColor,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            if (detail != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (failed || warning) scheme.error else palette.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (model.showSetupAction) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.dash_check_ways),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (model.checkEnabled) scheme.primary else palette.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                CheckHint(model.checkHint, palette)
            }

            if (model.showSearchStrip) {
                Spacer(Modifier.height(12.dp))
                SearchStrip(
                    progress = search.progress,
                    random = search.random,
                    full = search.full,
                    palette = palette,
                    onStop = { DpiSearchService.stop(context) }
                )
            }

            if (model.showControls) {
                Spacer(Modifier.height(14.dp))
                HorizontalDivider(color = palette.divider)

                AutomaticStrategySection(
                    prefs = prefs,
                    model = model,
                    palette = palette,
                    onAuto = setAuto,
                    onSelect = selectStrategy
                )
            }

            if (model.showRefresh) {
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.dash_refresh_cd),
                        style = MaterialTheme.typography.labelLarge,
                        color = palette.secondary,
                        modifier = Modifier.weight(1f)
                    )
                    RefreshButton(
                        enabled = model.refreshEnabled,
                        palette = palette,
                        onClick = startRefresh
                    )
                }
            }

            val randomResult = search.randomResult
            if (!search.running && randomResult != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (randomResult.tested > 0) {
                        stringResource(
                            R.string.dash_refresh_result,
                            randomResult.tested,
                            randomResult.works,
                            randomResult.added,
                            randomResult.removed
                        )
                    } else {
                        stringResource(
                            search.resultMessageRes ?: R.string.dash_refresh_nothing
                        )
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            val lastEvent = routerEvent
            if ((connected || warning) && lastEvent != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = routerEventText(lastEvent),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondary,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun waysReadyText(prefs: DashPrefs): String {
    if (prefs.verifiedAt <= 0L) return stringResource(R.string.dash_ways_ready, prefs.waysReady)
    return stringResource(R.string.dash_ways_ready_checked, prefs.waysReady, agoText(prefs.verifiedAt))
}

/** Patch 56: the refresh button of the card: a round, tonal touch target (48dp) with the refresh arrow; it checks five random ways. */
@Composable
private fun RefreshButton(enabled: Boolean, palette: DashPalette, onClick: () -> Unit) {
    FocusRing {
        Surface(shape = CircleShape, color = palette.primary.copy(alpha = 0.10f)) {
            IconButton(onClick = onClick, enabled = enabled) {
                Icon(
                    painter = painterResource(R.drawable.ic_refresh),
                    contentDescription = stringResource(R.string.dash_refresh_cd),
                    tint = if (enabled) palette.primary else palette.secondary.copy(alpha = 0.5f)
                )
            }
        }
    }
}

/** Patch 56: the router's last change in a line: when, and why (see [RouterEventKind]). */
@Composable
private fun routerEventText(event: RouterEvent): String {
    val ago = agoText(event.at)
    val reason = when (event.kind) {
        RouterEventKind.RECONNECTED -> return stringResource(R.string.dash_event_reconnected, ago)
        RouterEventKind.PROBE -> R.string.switch_reason_probe
        RouterEventKind.ONE_WAY -> R.string.switch_reason_oneway
        RouterEventKind.TRANSPORT -> R.string.switch_reason_transport
        RouterEventKind.NETWORK -> R.string.switch_reason_network
        RouterEventKind.UPDATE -> R.string.switch_reason_update
    }
    return stringResource(R.string.dash_event_switched, ago, stringResource(reason))
}

@Composable
private fun CheckHint(hint: DashCheckHint, palette: DashPalette) {
    if (hint == DashCheckHint.WAIT_DOWNLOAD) {
        Text(
            text = stringResource(R.string.dash_wait_download_check),
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondary,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/**
 * Progress of a running strategy search: how many ways were tried, a bar and Stop.
 */
@Composable
private fun SearchStrip(
    progress: SearchProgress?,
    random: Boolean,
    full: Boolean,
    palette: DashPalette,
    onStop: () -> Unit
) {
    val total = progress?.total ?: 0
    val done = (progress?.index ?: 0).coerceIn(0, total)
    // Patch 55: a check ends when it has found enough, not when it has tried everything, so it reports what it found.
    // Patch 62: and the good ones (real traffic, score 80 or more) are what it counts.
    // Patch 64: the refresh (`random`) counts the ways confirmed at 85 or more, like its goal does.
    val goal = if (random) SearchGoal.REFRESH.working else SearchGoal.GOOD.working
    val working = (if (random) progress?.strong(SearchGoal.REFRESH_SCORE) ?: 0 else progress?.good ?: 0).coerceAtMost(goal)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = if (full) {
                // Patch 62: the full scan of Settings has no goal; it reports how far through the list it is. Patch 92: so does the
                // check after an install or an update (it is quiet like a refresh, `random`, but it tests the whole list).
                stringResource(R.string.dash_full_progress, done, total, progress?.good ?: 0)
            } else if (random) {
                // Patch 64: the refresh reports how many ways it has tried and how many of the three it needs are confirmed.
                stringResource(R.string.dash_refresh_progress, done, working, goal)
            } else {
                stringResource(R.string.dash_check_progress, done, working, goal)
            },
            style = MaterialTheme.typography.bodySmall,
            color = palette.secondary,
            modifier = Modifier.weight(1f)
        )
        FocusRing {
            TextButton(onClick = onStop) { Text(stringResource(R.string.stop)) }
        }
    }
    if (progress != null && total > 0) {
        LinearProgressIndicator(
            progress = { (if (full) done.toFloat() / total else maxOf(done.toFloat() / total, working.toFloat() / goal)).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surface,
            // Patch 64: no dot at the end of the track (Material 3's "stop indicator", drawn in the primary orange).
            drawStopIndicator = {}
        )
    } else {
        LinearProgressIndicator(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surface
        )
    }
}

/** Patch 58: the automatic switch and, while it is off, the current class's five best manual choices. */
@Composable
private fun AutomaticStrategySection(
    prefs: DashPrefs,
    model: BypassDashboardModel,
    palette: DashPalette,
    onAuto: (Boolean) -> Unit,
    onSelect: (String) -> Unit
) {
    val auto = prefs.pinned == null
    FocusRing(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large) {
        Row(
            modifier = Modifier.fillMaxWidth().toggleable(
                value = auto,
                enabled = model.strategiesEnabled,
                role = Role.Switch,
                onValueChange = onAuto
            ).padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.dash_strategy_auto_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.primary
                )
                if (!auto) {
                    Text(
                        text = stringResource(R.string.dash_strategy_auto_off),
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondary
                    )
                }
            }
            KinescopeSwitch(checked = auto, onCheckedChange = null, enabled = model.strategiesEnabled)
        }
    }
    if (!auto && prefs.choices.isNotEmpty()) {
        ManualStrategyDropdown(prefs, palette, model.strategiesEnabled, onSelect)
    }
}

@Composable
private fun ManualStrategyDropdown(
    prefs: DashPrefs,
    palette: DashPalette,
    enabled: Boolean,
    onSelect: (String) -> Unit
) {
    val selected = prefs.pinned ?: return
    val context = LocalContext.current
    var expanded by remember(prefs.cls) { mutableStateOf(false) }
    val names = remember(prefs.choices, prefs.pinned) { DpiStrategyStore.names(context) }
    @Composable
    fun label(line: String): String {
        val name = names.nameOf(line).ifBlank { line }
        val rating = prefs.ratings[line]
        return if (rating == null) name else name + " · " + stringResource(R.string.strategy_rating, rating)
    }

    Spacer(modifier = Modifier.height(4.dp))
    Text(
        text = stringResource(R.string.dash_strategy_manual),
        style = MaterialTheme.typography.labelSmall,
        color = palette.secondary
    )
    FocusRing(modifier = Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
        Box {
            Surface(
                modifier = Modifier.fillMaxWidth().clickable(
                    enabled = enabled,
                    role = Role.Button,
                    onClick = { expanded = true }
                ),
                shape = MaterialTheme.shapes.medium,
                color = palette.primary.copy(alpha = 0.08f)
            ) {
                Text(
                    text = label(selected),
                    style = MaterialTheme.typography.titleSmall,
                    color = palette.primary,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                for (line in prefs.choices) {
                    FocusRing {
                        DropdownMenuItem(
                            text = { Text(label(line)) },
                            enabled = enabled,
                            onClick = {
                                expanded = false
                                if (line != selected) onSelect(line)
                            }
                        )
                    }
                }
            }
        }
    }
}
