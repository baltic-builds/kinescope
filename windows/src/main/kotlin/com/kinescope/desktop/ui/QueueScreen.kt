package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kinescope.app.DownloadJobStatus
import com.kinescope.app.DownloadQueueBus
import com.kinescope.app.JobState
import com.kinescope.app.QualityId
import com.kinescope.app.qualityPreset
import com.kinescope.app.qualityPresets
import com.kinescope.desktop.core.AppServices
import com.kinescope.desktop.core.DesktopSettings
import com.kinescope.desktop.core.EnqueueResult
import com.kinescope.desktop.platform.Str

/** Add a link and watch the queue. The "+" in the navigation adds whatever link is on the clipboard with the default format. */
@Composable
fun QueueScreen() {
    val jobs by DownloadQueueBus.jobs.collectAsState()
    var link by remember { mutableStateOf("") }
    var quality by remember { mutableStateOf(DesktopSettings.quality(AppServices.context)) }
    var note by remember { mutableStateOf<String?>(null) }

    fun add(text: String) {
        note = when (AppServices.downloads.enqueue(text, quality)) {
            is EnqueueResult.Added -> { link = ""; null }
            EnqueueResult.Duplicate -> Str("queue_duplicate")
            EnqueueResult.NotALink -> Str("queue_not_a_link")
        }
    }

    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Section(Str("queue_add_title")) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = link,
                    onValueChange = { link = it },
                    singleLine = true,
                    label = { Text(Str("queue_link_hint")) },
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(onClick = { link = clipboardText() }) { Text(Str("queue_paste")) }
                Button(onClick = { add(link) }, enabled = link.isNotBlank()) { Text(Str("queue_add")) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                qualityPresets.forEach { preset ->
                    FilterChip(
                        selected = quality == preset.id,
                        onClick = { quality = preset.id; DesktopSettings.setQuality(AppServices.context, preset.id) },
                        label = { Text(Str(preset.labelKey)) }
                    )
                }
            }
            note?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        }
        if (jobs.isEmpty()) {
            Text(Str("queue_empty"), style = MaterialTheme.typography.bodyLarge)
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f)) {
                items(jobs, key = { it.id }) { job -> JobRow(job) }
            }
        }
    }
}

@Composable
private fun JobRow(job: DownloadJobStatus) {
    var formatMenu by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(job.url, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text("${job.qualityLabel} · ${job.progressText}", style = MaterialTheme.typography.bodySmall)
            val fraction = job.progressFraction
            if (job.state == JobState.RUNNING || job.state == JobState.PROCESSING || job.state == JobState.SAVING) {
                if (fraction != null) LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
                else LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when (job.state) {
                    JobState.PAUSED, JobState.INTERRUPTED, JobState.FAILED ->
                        TextButton(onClick = { AppServices.downloads.resume(job.id) }) { Text(Str("queue_resume")) }
                    JobState.DONE -> Unit
                    else -> TextButton(onClick = { AppServices.downloads.pause(job.id) }) { Text(Str("queue_pause")) }
                }
                TextButton(onClick = { AppServices.downloads.stop(job.id) }) { Text(Str("queue_stop")) }
                Column {
                    TextButton(onClick = { formatMenu = true }) { Text(Str("queue_format")) }
                    androidx.compose.material3.DropdownMenu(expanded = formatMenu, onDismissRequest = { formatMenu = false }) {
                        qualityPresets.forEach { preset ->
                            androidx.compose.material3.DropdownMenuItem(
                                text = { Text(Str(preset.labelKey)) },
                                onClick = { formatMenu = false; AppServices.downloads.restartWithQuality(job.id, preset.id) }
                            )
                        }
                    }
                }
            }
        }
    }
}
