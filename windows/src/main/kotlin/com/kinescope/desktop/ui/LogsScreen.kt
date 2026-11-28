package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import com.kinescope.desktop.platform.Str
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

/** The log of the last hours (the shared AppLog keeps 240 minutes) with a button that copies it, ready to paste into a bug report. */
@Composable
fun LogsScreen(onBack: () -> Unit) {
    var lines by remember { mutableStateOf(AppLog.readLines()) }
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack) { Text(Str("back")) }
            OutlinedButton(onClick = { lines = AppLog.readLines() }) { Text(Str("logs_refresh")) }
            OutlinedButton(onClick = {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(lines.joinToString("\n")), null)
            }) { Text(Str("logs_copy")) }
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
