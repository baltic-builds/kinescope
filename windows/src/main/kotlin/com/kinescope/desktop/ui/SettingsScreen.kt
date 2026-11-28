package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.Autostart
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.Tools
import com.kinescope.desktop.platform.Str
import java.io.File

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Switch(checked = checked, onCheckedChange = onChange)
        Text(label, modifier = Modifier.weight(1f))
    }
}

/** Settings: bypass, browser, downloads, accounts (cookies), application, tools. */
@Composable
fun SettingsScreen(onOpenLogs: () -> Unit) {
    val ctx = AppServices.context
    val search by AppServices.bypass.search.collectAsState()
    var bypassDownloads by remember { mutableStateOf(DesktopSettings.bypassForDownloads(ctx)) }
    var closeToTray by remember { mutableStateOf(DesktopSettings.closeToTray(ctx)) }
    var autostart by remember { mutableStateOf(if (Autostart.isSupported()) Autostart.isEnabled() else false) }
    var dir by remember { mutableStateOf(DesktopSettings.downloadDir(ctx).path) }
    var browser by remember { mutableStateOf(DesktopSettings.watchBrowser(ctx)) }
    var cookiesBrowser by remember { mutableStateOf(DesktopSettings.cookiesBrowser(ctx)) }
    var cookiesFile by remember { mutableStateOf(DesktopSettings.cookiesFile(ctx)) }
    var language by remember { mutableStateOf(DesktopSettings.language(ctx)) }
    var versions by remember { mutableStateOf<String?>(null) }
    var updating by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Section(Str("settings_bypass")) {
            SwitchRow(Str("settings_bypass_downloads"), bypassDownloads) { bypassDownloads = it; DesktopSettings.setBypassForDownloads(ctx, it) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { AppServices.bypass.startSearch(full = false) }, enabled = !search.running) { Text(Str("settings_check_quick")) }
                OutlinedButton(onClick = { AppServices.bypass.startSearch(full = true) }, enabled = !search.running) { Text(Str("settings_check_full")) }
                if (search.running) OutlinedButton(onClick = { AppServices.bypass.stopSearch() }) { Text(Str("home_stop_check")) }
            }
            if (search.text.isNotEmpty()) Text(search.text, style = MaterialTheme.typography.bodySmall)
        }

        Section(Str("settings_watch")) {
            Text(Str("settings_watch_hint"), style = MaterialTheme.typography.bodySmall)
            ChoiceButton(
                selected = browserLabel(browser),
                options = listOf("default", "edge", "chrome", "firefox").map { browserLabel(it) to it },
                onPick = { browser = it; DesktopSettings.setWatchBrowser(ctx, it) }
            )
        }

        Section(Str("settings_downloads")) {
            Text(dir, style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = {
                pickFolder(File(dir))?.let { DesktopSettings.setDownloadDir(ctx, it); dir = it.path }
            }) { Text(Str("settings_choose_folder")) }
        }

        Section(Str("settings_account")) {
            Text(Str("settings_account_hint"), style = MaterialTheme.typography.bodySmall)
            ChoiceButton(
                selected = if (cookiesBrowser.isEmpty()) Str("settings_cookies_none") else browserLabel(cookiesBrowser),
                options = listOf("" to "", "edge" to "edge", "firefox" to "firefox", "chrome" to "chrome", "brave" to "brave")
                    .map { (if (it.first.isEmpty()) Str("settings_cookies_none") else browserLabel(it.first)) to it.second },
                onPick = { cookiesBrowser = it; DesktopSettings.setCookiesBrowser(ctx, it) }
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    pickFile(null)?.let { DesktopSettings.setCookiesFile(ctx, it.path); cookiesFile = it.path }
                }) { Text(Str("settings_cookies_file")) }
                if (cookiesFile.isNotEmpty()) {
                    Text(File(cookiesFile).name, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { DesktopSettings.setCookiesFile(ctx, ""); cookiesFile = "" }) { Text(Str("settings_cookies_clear")) }
                }
            }
        }

        Section(Str("settings_app")) {
            ChoiceButton(
                selected = Str("settings_language_" + language),
                options = listOf("auto", "en", "ru").map { Str("settings_language_$it") to it },
                onPick = {
                    language = it
                    DesktopSettings.setLanguage(ctx, it)
                    UiState.languageVersion++
                }
            )
            SwitchRow(Str("settings_close_to_tray"), closeToTray) { closeToTray = it; DesktopSettings.setCloseToTray(ctx, it) }
            if (Autostart.isSupported()) {
                SwitchRow(Str("settings_autostart"), autostart) { autostart = Autostart.set(it) && it }
            }
        }

        Section(Str("settings_tools")) {
            Text(versions ?: Str("settings_tools_hint"), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    updating = true
                    Thread {
                        val result = Tools.updateYtDlp()
                        versions = "yt-dlp " + (Tools.ytDlpVersion() ?: "?") + (result?.let { "\n$it" } ?: "")
                        updating = false
                    }.start()
                }, enabled = !updating) { Text(Str("settings_update_ytdlp")) }
                OutlinedButton(onClick = onOpenLogs) { Text(Str("settings_logs")) }
            }
        }
    }
}

private fun browserLabel(key: String): String = when (key) {
    "edge" -> "Microsoft Edge"
    "chrome" -> "Google Chrome"
    "firefox" -> "Mozilla Firefox"
    "brave" -> "Brave"
    else -> Str("settings_browser_default")
}
