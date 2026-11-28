package com.kinescope.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import com.kinescope.desktop.ui.KinescopeTheme
import com.kinescope.desktop.ui.LibraryScreen
import com.kinescope.desktop.ui.LogsScreen
import com.kinescope.desktop.ui.QueueScreen
import com.kinescope.desktop.ui.SettingsScreen
import com.kinescope.desktop.ui.UiState
import com.kinescope.desktop.ui.clipboardText
import kotlin.system.exitProcess

private enum class Screen { HOME, QUEUE, LIBRARY, SETTINGS, LOGS }

/** The app's own icon (a small screen with a play triangle), drawn in code so there is no image file to ship. */
private object AppIcon : Painter() {
    override val intrinsicSize: Size = Size(64f, 64f)
    override fun DrawScope.onDraw() {
        drawRoundRect(Color(0xFF0F766E), size = size, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.width * 0.18f))
        val path = androidx.compose.ui.graphics.Path().apply {
            moveTo(size.width * 0.38f, size.height * 0.28f)
            lineTo(size.width * 0.74f, size.height * 0.5f)
            lineTo(size.width * 0.38f, size.height * 0.72f)
            close()
        }
        drawPath(path, Color.White)
    }
}

fun main(args: Array<String>) {
    if (!AppServices.acquireSingleInstance()) exitProcess(0)
    val version = System.getProperty("kinescope.version") ?: "0.0.0"
    AppServices.init(version)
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
            icon = AppIcon,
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
            icon = AppIcon
        ) {
            key(UiState.languageVersion) {
                KinescopeTheme { AppRoot() }
            }
        }
    }
}

@Composable
private fun AppRoot() {
    var screen by remember { mutableStateOf(Screen.HOME) }
    val items = listOf(
        Triple(Screen.HOME, "⌂", Str("nav_home")),
        Triple(Screen.QUEUE, "☰", Str("nav_queue")),
        Triple(Screen.LIBRARY, "▤", Str("nav_library")),
        Triple(Screen.SETTINGS, "⚙", Str("nav_settings"))
    )
    Surface(Modifier.fillMaxSize()) {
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
            val selected = if (screen == Screen.LOGS) Screen.SETTINGS else screen
            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    NavigationRail {
                        items.forEach { (target, glyph, label) ->
                            NavigationRailItem(
                                selected = selected == target,
                                onClick = { screen = target },
                                icon = { Text(glyph) },
                                label = { Text(label) }
                            )
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxSize()) { body() }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.weight(1f)) { body() }
                    NavigationBar {
                        items.forEach { (target, glyph, label) ->
                            NavigationBarItem(
                                selected = selected == target,
                                onClick = { screen = target },
                                icon = { Text(glyph) },
                                label = { Text(label) }
                            )
                        }
                    }
                }
            }
        }
    }
}
