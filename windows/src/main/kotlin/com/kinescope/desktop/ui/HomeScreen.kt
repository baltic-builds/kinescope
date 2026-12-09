package com.kinescope.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import com.kinescope.desktop.core.Autostart
import androidx.compose.ui.unit.dp
import com.kinescope.app.BypassVpnController
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.StrategyReports
import com.kinescope.desktop.core.StrategyRow
import com.kinescope.desktop.platform.Str
import kotlinx.coroutines.delay

/**
 * The Home screen (patch 83). One H1 and, under it, one status row (a dot and one line). The card below offers ONE main action for the
 * state the route is in (`homeModel` decides which; nothing is shown before its prerequisite), the strategy card is a one-line summary that
 * opens into the list, and "How it works" is a closed accordion.
 */
@Composable
fun HomeScreen(onOpenLogs: () -> Unit) {
    val bypass = AppServices.bypass
    val search by bypass.search.collectAsState()
    val route by BypassVpnController.state.collectAsState()
    var automatic by remember { mutableStateOf(bypass.isAutomatic()) }
    var message by remember { mutableStateOf<String?>(null) }
    var strategiesOpen by remember { mutableStateOf(false) }
    val rows = remember(search.finished, search.running, automatic, route.active) { bypass.strategyRows() }
    val t = Fluent.tokens

    val model = homeModel(
        HomeInputs(
            routeActive = route.active,
            routeStarting = route.starting,
            routeError = route.errorKey != null,
            searching = search.running,
            searchFailed = search.failed,
            waysReady = rows.size
        )
    )
    val statusText = when (model.status) {
        HomeStatus.OFF -> Str("home_status_off")
        HomeStatus.SETUP -> Str("home_status_setup")
        HomeStatus.SEARCHING -> search.text.ifEmpty { Str("bypass_search_starting") }
        HomeStatus.STARTING -> Str("home_status_starting")
        HomeStatus.ACTIVE -> Str("home_status_active")
        HomeStatus.FAILED -> Str("home_status_failed")
    }
    val dot = when (model.status) {
        HomeStatus.OFF, HomeStatus.SETUP -> t.dotOff
        HomeStatus.SEARCHING, HomeStatus.STARTING -> t.dotWarn
        HomeStatus.ACTIVE -> t.dotOk
        HomeStatus.FAILED -> t.dotBad
    }

    val seeding by com.kinescope.desktop.core.Tools.seeding.collectAsState()
    val current = rows.firstOrNull { it.line == bypass.activeLine() } ?: rows.firstOrNull()
    var autostart by remember { mutableStateOf(if (Autostart.isSupported()) Autostart.isEnabled() else false) }
    val tapHint = when (model.status) {
        HomeStatus.OFF -> Str("home_power_tap_on")
        HomeStatus.SETUP -> Str("home_setup_hint")
        HomeStatus.ACTIVE -> Str("home_power_tap_off")
        HomeStatus.SEARCHING, HomeStatus.STARTING -> Str("home_power_tap_stop")
        HomeStatus.FAILED -> Str("home_power_tap_retry")
    }

    PageColumn {
        PageHeader(Str("home_bypass_title"))

        // Patch 90: the dashboard. The big round button is the one control; the status, the strategy in use and the service sit under it.
        FluentCard {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                PowerButton(
                    look = powerLook(model.status),
                    description = statusText,
                    enabled = !seeding || model.status != HomeStatus.OFF
                ) {
                    message = null
                    when (powerTap(model.status)) {
                        PowerTap.ENABLE -> Thread { message = bypass.watchYouTube()?.let { Str(it) } }.start()
                        PowerTap.SETUP_AND_ENABLE -> bypass.setUpAndEnable()
                        PowerTap.TURN_OFF -> Thread { bypass.stopAll() }.start()
                        PowerTap.STOP_CHECK -> bypass.stopSearch()
                        PowerTap.CANCEL_START -> Thread { bypass.stopAll() }.start()
                        PowerTap.RETRY -> bypass.setUpAndEnable()
                    }
                }
            }
            Text(statusText, style = MaterialTheme.typography.titleMedium, color = t.text, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(
                if (seeding && model.status == HomeStatus.OFF) Str("home_preparing_tools") else tapHint,
                style = secondaryStyle(14), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()
            )
            if (model.status == HomeStatus.ACTIVE && current != null) {
                Text(strategySummary(current), style = secondaryStyle(), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                ServiceChip("YouTube", dot)
                SubtleButton(onClick = { bypass.startRefresh() }, enabled = model.refreshEnabled) {
                    FluentGlyph(FluentIcon.REFRESH, tint = t.accent, size = 16.dp)
                    Text(Str("home_refresh"))
                }
            }

            if (model.primary == HomePrimary.WATCH) {
                // Never full width: as wide as its content, at most 60% of the card.
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth(FluentSpacing.CTA_MAX_WIDTH_SHARE)) {
                        PrimaryButton(onClick = { message = null; Thread { message = bypass.watchYouTube(forceOpen = true)?.let { Str(it) } }.start() }, large = true) {
                            FluentGlyph(FluentIcon.PLAY, tint = t.onAccent, size = 20.dp)
                            Text(Str("home_watch_youtube"))
                        }
                    }
                }
            }

            if (model.showProgress) {
                if (search.fraction != null) LinearProgressIndicator(progress = { search.fraction ?: 0f }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (model.status == HomeStatus.STARTING) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

            if (model.showFailedPanel) FailedPanel(
                detail = route.errorKey?.let { Str(it) } ?: search.text,
                onTryAgain = { message = null; bypass.setUpAndEnable() },
                onOpenLogs = onOpenLogs
            )

            if (model.status != HomeStatus.FAILED) message?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }

            // With no window opened by the app, say where the proxy is so the person's own browser can use it.
            if (route.active && !DesktopSettings.watchOpenBrowser(AppServices.context) && bypass.routePort > 0) {
                Text(Str("home_proxy_info", bypass.routePort), style = secondaryStyle())
                SecondaryButton(onClick = {
                    runCatching {
                        java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection("127.0.0.1:${bypass.routePort}"), null)
                    }
                }) { Text(Str("home_proxy_copy")) }
            }
        }

        if (model.showStrategyCard && current != null) {
            FluentCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    StatusDot(qualityColor(strategyQuality(current.rating)), pulsing = false, dotSize = 5.dp)
                    Text(strategySummary(current), style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 1, modifier = Modifier.weight(1f))
                    SubtleButton(onClick = { strategiesOpen = !strategiesOpen }, enabled = true) {
                        Text(Str("home_change"))
                        FluentGlyph(if (strategiesOpen) FluentIcon.CHEVRON_UP else FluentIcon.CHEVRON_DOWN, tint = t.textSecondary, size = 16.dp)
                    }
                }
                ToggleRow(Str("home_auto_strategy"), automatic, model.strategyEditable) {
                    bypass.setAutomatic(it)
                    automatic = bypass.isAutomatic()
                }
                if (Autostart.isSupported()) ToggleRow(Str("settings_autostart"), autostart, true) { autostart = Autostart.set(it) && it }
                AnimatedVisibility(visible = strategiesOpen) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        rows.take(MAX_ROWS).forEach { row ->
                            StrategyRowView(row, selected = row.line == current.line, enabled = model.strategyEditable) {
                                bypass.pinStrategy(row.line)
                                automatic = bypass.isAutomatic()
                            }
                        }
                    }
                }
            }
        }

        FluentAccordion(Str("home_hints_title")) {
            FluentBulletRow(FluentIcon.INFO, Str("home_hint_router"))
            FluentBulletRow(FluentIcon.PLAY, Str("home_hint_watch"))
            FluentBulletRow(FluentIcon.DOWNLOAD, Str("home_hint_downloads"))
        }
    }
}

private const val MAX_ROWS = 12

/** Patch 90: a small pill with a status dot and the name of the service the access is for. */
@Composable
private fun ServiceChip(label: String, dot: Color) {
    val t = Fluent.tokens
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(t.controlFill).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        StatusDot(dot, pulsing = false, dotSize = 4.dp)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = t.text)
    }
}

/** Patch 90: a switch and its label on one line (the same pattern as Settings). */
@Composable
private fun ToggleRow(label: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        KinescopeSwitch(checked = checked, enabled = enabled, onCheckedChange = onChange)
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Fluent.tokens.text, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun qualityColor(q: StrategyQuality): Color {
    val t = Fluent.tokens
    return when (q) {
        StrategyQuality.STABLE -> t.dotOk
        StrategyQuality.GOOD -> t.dotWarn
        StrategyQuality.WEAK -> t.dotBad
        StrategyQuality.UNKNOWN -> t.dotOff
    }
}

private fun qualityWord(q: StrategyQuality): String? = when (q) {
    StrategyQuality.STABLE -> Str("home_quality_stable")
    StrategyQuality.GOOD -> Str("home_quality_good")
    StrategyQuality.WEAK -> Str("home_quality_weak")
    StrategyQuality.UNKNOWN -> null
}

/** "Veresk — stable · 120 ms": the name, how it rates, and the handshake time of its last test when there is one. */
private fun strategySummary(row: StrategyRow): String = buildString {
    append(row.name.ifEmpty { Str("home_strategy_unnamed") })
    qualityWord(strategyQuality(row.rating))?.let { append(" — ").append(it) }
    row.handshakeMs?.let { append(" · ").append(it).append(" ms") }
}

@Composable
private fun StrategyRowView(row: StrategyRow, selected: Boolean, enabled: Boolean, onPick: () -> Unit) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(6.dp)
    Row(
        Modifier.fillMaxWidth()
            .fluentFocusRing(source, 6.dp)
            .clip(shape)
            .background(if (selected) t.navPill else if (hovered && enabled) t.controlFill else Color.Transparent)
            .hoverable(source, enabled)
            .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onPick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (selected) FluentGlyph(FluentIcon.CHECK, tint = t.accent, size = 20.dp) else Spacer(Modifier.size(20.dp))
        Text(row.name.ifEmpty { Str("home_strategy_unnamed") }, style = MaterialTheme.typography.bodyMedium, color = t.text, maxLines = 1, modifier = Modifier.weight(1f))
        val bits = listOfNotNull(row.rating?.let { Str("strategy_rating", it) }, row.handshakeMs?.let { "$it ms" })
        if (bits.isNotEmpty()) Text(bits.joinToString(" · "), style = secondaryStyle())
    }
}

/** The friendly screen for "no strategy worked": what happened in plain words, then the ways forward. */
@Composable
private fun FailedPanel(detail: String, onTryAgain: () -> Unit, onOpenLogs: () -> Unit) {
    val t = Fluent.tokens
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(2_000)
            copied = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
        FluentGlyph(FluentIcon.WARNING, tint = t.dotBad, size = 24.dp)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(Str("home_failed_title"), style = MaterialTheme.typography.titleMedium, color = t.text)
            Text(Str("home_failed_body"), style = secondaryStyle(14))
            if (detail.isNotBlank()) Text(detail, style = secondaryStyle())
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(onClick = onTryAgain, large = true) { Text(Str("home_try_again")) }
        SecondaryButton(onClick = {
            val version = System.getProperty("kinescope.version") ?: "0.0.0"
            runCatching {
                java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(
                    java.awt.datatransfer.StringSelection(StrategyReports.record(AppServices.context, version)),
                    null
                )
                copied = true
            }
        }) { Text(Str(if (copied) "home_report_copied" else "home_copy_report")) }
        SubtleButton(onClick = onOpenLogs) { Text(Str("settings_logs")) }
    }
}
