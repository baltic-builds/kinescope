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
import com.kinescope.desktop.core.CrashGuard
import com.kinescope.desktop.core.InstanceSignal
import com.kinescope.desktop.core.StartupLog
import kotlinx.coroutines.delay
import androidx.compose.ui.unit.DpSize
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.GraphicsMode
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
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.semantics.Role
import com.kinescope.desktop.ui.Fluent
import com.kinescope.desktop.ui.fluentFocusRing
import com.kinescope.desktop.ui.clipboardText
import kotlin.system.exitProcess

private enum class Screen { HOME, QUEUE, LIBRARY, SETTINGS, LOGS }

fun main(args: Array<String>) {
    val version = System.getProperty("kinescope.version") ?: "0.0.0"
    // Patch 87: a launch is never silent. Every uncaught error is written to crash.log and a fatal one gets a window; a second launch
    // asks the running copy to show itself and says so when it does not answer.
    CrashGuard.install(version)
    StartupLog.begin()
    StartupLog.note("start v=$version args=${args.joinToString(" ")}")
    try {
        if (!AppServices.acquireSingleInstance()) {
            StartupLog.note("another copy is running")
            if (!InstanceSignal.ask()) CrashGuard.message(CrashGuard.alreadyRunningText(), error = false, wait = true)
            exitProcess(0)
        }
        AppServices.init(version)
        UiState.zoomPercent = DesktopSettings.zoomPercent(AppServices.context)
        // Patch 94: "Simple graphics": the renderer is chosen once, before the first window is created.
        val simpleGraphics = DesktopSettings.simpleGraphics(AppServices.context)
        UiState.simpleGraphics = simpleGraphics
        GraphicsMode.apply(simpleGraphics)
        StartupLog.note("graphics simple=$simpleGraphics api=${System.getProperty(GraphicsMode.RENDER_PROPERTY) ?: System.getenv("SKIKO_RENDER_API") ?: "auto"}")
        runWindow(args, version)
    } catch (t: Throwable) {
        CrashGuard.fatal(version, "main", t)
        exitProcess(1)
    }
}

private fun runWindow(args: Array<String>, version: String) {
    val startMinimized = args.contains("--minimized")
    // Patch 87: `--smoke` (used by the release workflow) opens the window, writes smoke.ok when the first frame is up and exits.
    val smoke = args.contains("--smoke")

    application {
        var visible by remember { mutableStateOf(!startMinimized) }
        var shown by remember { mutableStateOf(false) }
        val trayState = rememberTrayState()
        val windowState = rememberWindowState(size = DpSize(1000.dp, 720.dp))

        // A second launch asks this copy to come to the front (see InstanceSignal).
        LaunchedEffect(Unit) {
            while (true) {
                delay(500)
                if (InstanceSignal.take()) {
                    visible = true
                    windowState.isMinimized = false
                }
            }
        }
        LaunchedEffect(shown) {
            if (!shown) return@LaunchedEffect
            StartupLog.note("window shown")
            if (smoke) {
                delay(1_500)
                runCatching { java.io.File(com.kinescope.desktop.platform.AppDirs.root, "smoke.ok").writeText(version) }
                AppServices.shutdown()
                exitApplication()
            }
        }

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
            LaunchedEffect(Unit) { shown = true }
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
    // Patch 83: the window sits on the Fluent backdrop (the solid colour Windows 11 falls back to; a real Mica layer is open work).
    Surface(Modifier.fillMaxSize(), color = Fluent.tokens.backdrop) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val wide = maxWidth >= 720.dp
            val body: @Composable () -> Unit = {
                when (screen) {
                    Screen.HOME -> HomeScreen(onOpenLogs = { screen = Screen.LOGS })
                    Screen.QUEUE -> QueueScreen()
                    Screen.LIBRARY -> LibraryScreen()
                    Screen.SETTINGS -> SettingsScreen(onOpenLogs = { screen = Screen.LOGS })
                    Screen.LOGS -> LogsScreen(onBack = { screen = Screen.SETTINGS })
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    NavRail {
                        items.forEach { item -> NavItemView(item, selected == item.target) { item.target?.let { screen = it } ?: add() } }
                    }
                    Box(Modifier.weight(1f).fillMaxSize()) { body() }
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) { body() }
                    NavBar {
                        items.forEach { item -> NavItemView(item, selected == item.target) { item.target?.let { screen = it } ?: add() } }
                    }
                }
            }
        }
    }
}

/** The flat rail of a wide window: items stacked from the top, 4dp apart. */
@Composable
private fun NavRail(content: @Composable () -> Unit) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().padding(top = 16.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) { content() }
}

/** The strip of a narrow window, below the content. */
@Composable
private fun NavBar(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) { content() }
}

/**
 * One navigation item, the same size for all five (the Add button included): a 40dp-high slot with a 24dp icon, the 12sp label under it.
 * Selected: the icon turns orange on a pill. Keyboard focus draws the 2dp ring around the whole item.
 */
@Composable
private fun NavItemView(item: NavItem, selected: Boolean, onClick: () -> Unit) {
    val t = Fluent.tokens
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier.width(72.dp)
            .fluentFocusRing(source, 8.dp)
            .clip(shape)
            .hoverable(source)
            .clickable(interactionSource = source, indication = null, role = Role.Tab, onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Box(
            Modifier.size(width = 56.dp, height = 40.dp).clip(RoundedCornerShape(20.dp))
                .background(if (selected) t.navPill else if (hovered) t.controlFill else Color.Transparent),
            contentAlignment = Alignment.Center
        ) {
            NavGlyph(item.icon, tint = if (selected) t.accent else t.text, size = 24.dp)
        }
        Text(
            item.label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) t.text else t.textSecondary,
            maxLines = 1
        )
    }
}
