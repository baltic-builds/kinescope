package com.kinescope.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.DpSize
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.platform.Str
import com.kinescope.desktop.ui.HomeScreen
import com.kinescope.desktop.ui.KinescopeIcon
import com.kinescope.desktop.ui.KinescopeTheme
import com.kinescope.desktop.ui.NavGlyph
import com.kinescope.desktop.ui.NavIcon
import com.kinescope.desktop.ui.LibraryScreen
import com.kinescope.desktop.ui.LogsScreen
import com.kinescope.desktop.ui.QueueScreen
import com.kinescope.desktop.ui.SettingsScreen
import com.kinescope.desktop.ui.UiState
import com.kinescope.desktop.ui.clipboardText
import kotlin.system.exitProcess

private enum class Screen { HOME, QUEUE, LIBRARY, SETTINGS, LOGS }

fun main(args: Array<String>) {
    if (!AppServices.acquireSingleInstance()) exitProcess(0)
    val version = System.getProperty("kinescope.version") ?: "0.0.0"
    AppServices.init(version)
    UiState.zoomPercent = DesktopSettings.zoomPercent(AppServices.context)
    val startMinimized = args.contains("--minimized")

    application {
        var visible by remember { mutableStateOf(!startMinimized) }
        val trayState = rememberTrayState()
        val windowState = rememberWindowState(size = DpSize(1000.dp, 720.dp))

        LaunchedEffect(Unit) {
            AppServices.notifier = { title, text ->
                trayState.sendNotification(androidx.compose.ui.window.Notification(title, text))
            }
        }

        Tray(
            state = trayState,
            icon = KinescopeIcon,
            tooltip = "Kinescope",
            onAction = { visible = true },
            menu = {
                Item(Str("tray_open"), onClick = { visible = true })
                Item(Str("tray_add_clipboard"), onClick = { AppServices.downloads.enqueue(clipboardText()) })
                Item(Str("tray_exit"), onClick = {
                    AppServices.shutdown()
                    exitApplication()
                })
            }
        )

        Window(
            onCloseRequest = {
                if (DesktopSettings.closeToTray(AppServices.context)) visible = false
                else {
                    AppServices.shutdown()
                    exitApplication()
                }
            },
            visible = visible,
            state = windowState,
            title = "Kinescope",
            icon = KinescopeIcon
        ) {
            key(UiState.languageVersion) {
                // Patch 81: the interface zoom (Settings -> Application, 70..130%): every dp and sp is scaled by one factor.
                val base = LocalDensity.current
                val zoom = UiState.zoomPercent / 100f
                CompositionLocalProvider(LocalDensity provides Density(base.density * zoom, base.fontScale)) {
                    KinescopeTheme { AppRoot() }
                }
            }
        }
    }
}

/** One destination of the navigation. [target] null = the Add button, which downloads the clipboard link instead of opening a screen. */
private data class NavItem(val target: Screen?, val icon: NavIcon, val label: String)

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val items = listOf(
        NavItem(Screen.HOME, NavIcon.HOME, Str("nav_home")),
        NavItem(Screen.QUEUE, NavIcon.QUEUE, Str("nav_queue")),
        NavItem(null, NavIcon.ADD, Str("nav_add")),
        NavItem(Screen.LIBRARY, NavIcon.LIBRARY, Str("nav_library")),
        NavItem(Screen.SETTINGS, NavIcon.SETTINGS, Str("nav_settings"))
    )
    val selected = if (screen == Screen.LOGS) Screen.SETTINGS else screen
    // The phone's "+": a link on the clipboard is queued at once with the default format; anything else opens the Queue screen to paste one.
    val add: () -> Unit = {
        val text = clipboardText()
        val queued = text.isNotBlank() && AppServices.downloads.enqueue(text) is com.kinescope.desktop.core.EnqueueResult.Added
        if (!queued) screen = Screen.QUEUE
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val body: @Composable () -> Unit = {
                when (screen) {
                    Screen.HOME -> HomeScreen()
                    Screen.QUEUE -> QueueScreen()
                    Screen.LIBRARY -> LibraryScreen()
                    Screen.SETTINGS -> SettingsScreen(onOpenLogs = { screen = Screen.LOGS })
                    Screen.LOGS -> LogsScreen(onBack = { screen = Screen.SETTINGS })
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize().padding(12.dp)) {
                    NavStrip(vertical = true) {
                        items.forEach { item -> NavButton(item, selected == item.target, 56.dp, showLabel = true) { item.target?.let { screen = it } ?: add() } }
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.weight(1f).fillMaxSize()) { body() }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { body() }
                    Spacer(Modifier.height(8.dp))
                    NavStrip(vertical = false) {
                        items.forEach { item -> NavButton(item, selected == item.target, 48.dp, showLabel = false) { item.target?.let { screen = it } ?: add() } }
                    }
                }
            }
        }
    }
}

/** The floating strip both layouts stand on: the phone's `GlassStrip` (border, 28dp shape, tint). */
@Composable
private fun NavStrip(vertical: Boolean, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.36f), MaterialTheme.shapes.extraLarge),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 3.dp,
        shadowElevation = 5.dp
    ) {
        if (vertical) {
            Column(Modifier.width(84.dp).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) { content() }
        } else {
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) { content() }
        }
    }
}

/** A round button with a 24dp icon (the phone's `NavButton`); the Add button is the accent one; the rail also shows the label. */
@Composable
private fun NavButton(item: NavItem, selected: Boolean, size: Dp, showLabel: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val primary = item.target == null
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(
                    when {
                        primary -> colors.primary.copy(alpha = 0.96f)
                        selected -> colors.primaryContainer.copy(alpha = 0.78f)
                        else -> Color.Transparent
                    }
                )
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            NavGlyph(item.icon, tint = if (primary) colors.onPrimary else colors.onSurface, size = 24.dp)
        }
        if (showLabel) {
            Text(
                item.label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }
    }
}
