package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kinescope.app.AppLog
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.StrategyReports
import com.kinescope.desktop.platform.Str
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private fun copyToClipboard(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

/**
 * Two tabs, as on the phone (patch 78): the log of the last hours (the shared AppLog keeps 240 minutes) with a button that copies it, and
 * the Strategies tab: every strategy that was tested or used, in three groups (good, mixed, bad) with how many times each worked and
 * failed, and two Copy buttons (the short good/bad list and the full report) for sending to compare devices.
 */
@Composable
fun LogsScreen(onBack: () -> Unit) {
    var strategies by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack) { Text(Str("back")) }
            if (strategies) OutlinedButton(onClick = { strategies = false }) { Text(Str("logs_tab_log")) } else Button(onClick = { strategies = false }) { Text(Str("logs_tab_log")) }
            if (strategies) Button(onClick = { strategies = true }) { Text(Str("logs_tab_strategies")) } else OutlinedButton(onClick = { strategies = true }) { Text(Str("logs_tab_strategies")) }
        }
        if (strategies) StrategiesPanel() else LogPanel()
    }
}

@Composable
private fun LogPanel() {
    var lines by remember { mutableStateOf(AppLog.readLines()) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { lines = AppLog.readLines() }) { Text(Str("logs_refresh")) }
            OutlinedButton(onClick = { copyToClipboard(lines.joinToString("\n")) }) { Text(Str("logs_copy")) }
            OutlinedButton(onClick = { AppLog.clear(); lines = emptyList() }) { Text(Str("logs_clear")) }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                lines.joinToString("\n").ifEmpty { Str("logs_empty") },
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun StrategiesPanel() {
    val version = System.getProperty("kinescope.version") ?: "0.0.0"
    var share by remember { mutableStateOf(StrategyReports.share(AppServices.context, version)) }
    var copied by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                copyToClipboard(share)
                copied = Str("strategy_share_copied")
            }) { Text(Str("copy_strategy_share")) }
            OutlinedButton(onClick = {
                copyToClipboard(StrategyReports.full(AppServices.context, version))
                copied = Str("strategy_report_copied")
            }) { Text(Str("copy_strategy_report")) }
            OutlinedButton(onClick = {
                share = StrategyReports.share(AppServices.context, version)
                copied = null
            }) { Text(Str("logs_refresh")) }
        }
        Text(Str("strategy_report_hint"), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        copied?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(share, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
        }
    }
}
