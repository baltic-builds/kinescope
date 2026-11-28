package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kinescope.app.DownloadQueueBus
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.Library
import com.kinescope.desktop.core.LibraryItem
import com.kinescope.desktop.platform.Str
import java.text.DateFormat
import java.util.Date

/** The finished downloads: what is in the download folder. Refreshes when a download completes. */
@Composable
fun LibraryScreen() {
    val version by DownloadQueueBus.completionVersion.collectAsState()
    val dir = remember(version) { DesktopSettings.downloadDir(AppServices.context) }
    var items by remember { mutableStateOf<List<LibraryItem>>(emptyList()) }
    var toDelete by remember { mutableStateOf<LibraryItem?>(null) }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(version, tick) { items = Library.list(dir) }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(dir.path, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { dir.mkdirs(); runCatching { java.awt.Desktop.getDesktop().open(dir) } }) { Text(Str("library_open_folder")) }
        }
        if (items.isEmpty()) {
            Text(Str("library_empty"), style = MaterialTheme.typography.bodyLarge)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(items, key = { it.file.path }) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.file.name, style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                            Text(
                                humanSize(item.sizeBytes) + " · " + DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(item.modifiedMillis)),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { Library.open(item.file) }) { Text(Str("library_play")) }
                                TextButton(onClick = { Library.showInFolder(item.file) }) { Text(Str("library_show")) }
                                TextButton(onClick = { toDelete = item }) { Text(Str("library_delete")) }
                            }
                        }
                    }
                }
            }
        }
    }
    toDelete?.let { item ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            title = { Text(Str("library_delete_title")) },
            text = { Text(item.file.name) },
            confirmButton = { TextButton(onClick = { Library.delete(item.file); toDelete = null; tick++ }) { Text(Str("library_delete")) } },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text(Str("cancel")) } }
        )
    }
}
