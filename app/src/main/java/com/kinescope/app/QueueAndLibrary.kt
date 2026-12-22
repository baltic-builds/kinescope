package com.kinescope.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.text.DateFormat
import java.util.Date

// The two list rows of the queue and library screens (a queue job, a library file) and the library file actions.
// Patch 40: moved out of MainActivity.kt unchanged. Patch 41: on a TV (no touch) a queue row gets an explicit
// remove button instead of the swipe gesture, and a library row shows Play/Share/Delete in the row itself
// instead of an overflow menu; both get focus rings.

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QueueRow(
    job: DownloadJobStatus,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onStop: (String) -> Unit,
    onFormat: (String, QualityId) -> Unit
) {
    // Patch 52: the removal (Stop) is a button on every layout, now that the queue has a screen of its own; before, a
    // touch screen had only the swipe, which nothing on the row hints at. A row in SAVING cannot be removed.
    val onRemove: (() -> Unit)? = if (job.state != JobState.SAVING) ({ onStop(job.id) }) else null
    if (LocalAdaptive.current.isTv) {
        // A D-pad cannot swipe: the button is the only way.
        QueueRowCard(job = job, onPause = onPause, onResume = onResume, onRemove = onRemove, onFormat = { onFormat(job.id, it) })
        return
    }
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart && job.state != JobState.SAVING) {
                onStop(job.id)
                true
            } else {
                false
            }
        },
        positionalThreshold = { distance -> distance * 0.35f }
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = job.state != JobState.SAVING,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 2.dp)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(end = 20.dp),
                contentAlignment = Alignment.CenterEnd
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.cd_remove_download),
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    ) {
        QueueRowCard(job = job, onPause = onPause, onResume = onResume, onRemove = onRemove, onFormat = { onFormat(job.id, it) })
    }
}

/** The card of one queue job. [onRemove] is null where removal is not allowed (a row in SAVING). */
@Composable
private fun QueueRowCard(
    job: DownloadJobStatus,
    onPause: (String) -> Unit,
    onResume: (String) -> Unit,
    onRemove: (() -> Unit)?,
    onFormat: (QualityId) -> Unit
) {
    // Patch 51: compact rows (the queue was taking too much of Home): tighter padding, a 32dp tile, a small status line.
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        tonalElevation = 0.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    // Patch 64: the format has its own button now.
                    text = job.url,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val statusColor = when (job.state) {
                    JobState.QUEUED, JobState.STOPPED -> MaterialTheme.colorScheme.onSurfaceVariant
                    JobState.PREPARING, JobState.RUNNING, JobState.PROCESSING, JobState.SAVING ->
                        MaterialTheme.colorScheme.onPrimaryContainer
                    JobState.PAUSED, JobState.INTERRUPTED -> YtOfflineExtras.colors.warning
                    JobState.DONE -> YtOfflineExtras.colors.success
                    JobState.FAILED -> MaterialTheme.colorScheme.error
                }
                Text(
                    text = stringResource(R.string.job_status_line, jobStateLabel(job.state), job.progressText),
                    style = MaterialTheme.typography.bodySmall,
                    color = statusColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // Kinescope 001: avoid constructing a set for every progress tick.
                if (
                    job.state == JobState.PREPARING ||
                    job.state == JobState.RUNNING ||
                    job.state == JobState.PROCESSING ||
                    job.state == JobState.SAVING
                ) {
                    Spacer(modifier = Modifier.height(4.dp))
                    val progressFraction = job.progressFraction
                    if (progressFraction != null) {
                        LinearProgressIndicator(
                            progress = { progressFraction },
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
            }
            // Patch 64: a small button with the job's format; another choice restarts the download in it (a job being saved keeps its format).
            if (job.state != JobState.SAVING) FormatButton(label = job.qualityLabel, onPick = onFormat)
            when (job.state) {
                JobState.RUNNING -> {
                    FocusRing {
                        IconButton(onClick = { onPause(job.id) }) {
                            Icon(painterResource(R.drawable.ic_pause), contentDescription = stringResource(R.string.cd_pause))
                        }
                    }
                }
                JobState.PAUSED, JobState.INTERRUPTED, JobState.FAILED -> {
                    FocusRing {
                        IconButton(onClick = { onResume(job.id) }) {
                            Icon(Icons.Default.PlayArrow, contentDescription = stringResource(R.string.cd_resume))
                        }
                    }
                }
                else -> Unit
            }
            if (onRemove != null) {
                FocusRing {
                    IconButton(onClick = onRemove) {
                        Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.cd_remove_download))
                    }
                }
            }
        }
    }
}

/** Patch 64: the format of a queue row, with a menu of the others. */
@Composable
private fun FormatButton(label: String, onPick: (QualityId) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FocusRing(shape = MaterialTheme.shapes.small) {
            TextButton(
                onClick = { expanded = true },
                contentPadding = PaddingValues(horizontal = 8.dp),
                modifier = Modifier.heightIn(min = 36.dp)
            ) {
                Text(text = label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (preset in qualityPresets) {
                val text = stringResource(preset.labelRes)
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        if (text != label) onPick(preset.id)
                    }
                )
            }
        }
    }
}

@Composable
private fun jobStateLabel(state: JobState): String = stringResource(
    when (state) {
        JobState.QUEUED -> R.string.job_state_queued
        JobState.PREPARING -> R.string.job_state_preparing
        JobState.RUNNING -> R.string.job_state_running
        JobState.PROCESSING -> R.string.job_state_processing
        JobState.SAVING -> R.string.job_state_saving
        JobState.PAUSED -> R.string.job_state_paused
        JobState.INTERRUPTED -> R.string.job_state_interrupted
        JobState.DONE -> R.string.job_state_done
        JobState.FAILED -> R.string.job_state_failed
        JobState.STOPPED -> R.string.job_state_stopped
    }
)

@Composable
internal fun LibraryRow(
    item: LibraryItem,
    onPlay: () -> Unit,
    onShare: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    if (LocalAdaptive.current.isTv) {
        // TV: the whole row is the Play target (OK on the remote); Share and Delete are the next two stops to
        // the right, so no menu has to be opened and navigated.
        FocusRing(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.medium
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onPlay)
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LibraryRowText(item = item, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    FocusRing {
                        IconButton(onClick = onShare) {
                            Icon(Icons.Default.Share, contentDescription = stringResource(R.string.share))
                        }
                    }
                    FocusRing {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    } else {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                LibraryRowText(item = item, modifier = Modifier.weight(1f))
                IconButton(onClick = onPlay) {
                    Icon(
                        Icons.Default.PlayArrow,
                        contentDescription = stringResource(R.string.cd_play),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.cd_more_options))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share)) },
                            leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                            onClick = { menuExpanded = false; onShare() }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = { menuExpanded = false; confirmDelete = true }
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_confirm_title)) },
            text = { Text(stringResource(R.string.delete_confirm_body)) },
            confirmButton = {
                FocusRing {
                    TextButton(onClick = {
                        confirmDelete = false
                        onDelete()
                    }) { Text(stringResource(R.string.delete)) }
                }
            },
            dismissButton = {
                FocusRing {
                    TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.cancel)) }
                }
            }
        )
    }
}

/** The file name and its type, size and date; the same text in every layout. */
@Composable
private fun LibraryRowText(item: LibraryItem, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = item.displayName,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val mediaType = when {
            item.mimeType.startsWith("audio/") -> stringResource(R.string.media_type_audio)
            item.mimeType.startsWith("video/") -> stringResource(R.string.media_type_video)
            else -> item.mimeType
        }
        val mediaDate = if (item.dateAddedSeconds > 0) {
            DateFormat.getDateInstance(DateFormat.SHORT).format(Date(item.dateAddedSeconds * 1_000L))
        } else {
            "—"
        }
        Text(
            text = stringResource(R.string.library_meta, mediaType, formatFileSize(item.sizeBytes), mediaDate),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatFileSize(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576.0)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024.0)
    bytes > 0 -> "$bytes B"
    else -> "—"
}

/**
 * [tv] is the interface the screen is drawn for (LocalAdaptive.isTv), so a "TV" or "Touch" override in Settings
 * changes the hint too; before patch 48 only the hardware decided which no-player message was shown.
 */
internal fun playItem(context: Context, item: LibraryItem, tv: Boolean) {
    // Patch 64: the player chosen in Settings for this kind of file (video or audio); without one, Android chooses as before.
    val intent = LibraryPlayers.viewIntent(context, item)
    try {
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            // The chosen player cannot open this file (it was changed or removed): let Android choose instead of failing.
            if (intent.`package` == null) throw e
            AppLog.w("Library", "The chosen player could not open the item; letting Android choose")
            context.startActivity(Intent(intent).setPackage(null))
        }
        AppLog.i("Library", "Opened library item")
    } catch (e: ActivityNotFoundException) {
        // A TV box often ships without any video player; say what to do about it.
        Toast.makeText(
            context,
            if (tv) R.string.no_player_tv else R.string.no_player,
            Toast.LENGTH_LONG
        ).show()
        AppLog.e("Library", "No player for library item", e)
    }
}

internal fun shareItem(context: Context, item: LibraryItem) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = item.mimeType
        putExtra(Intent.EXTRA_STREAM, item.uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    try {
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_file, item.displayName)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, R.string.no_share_app, Toast.LENGTH_SHORT).show()
        AppLog.e("Library", "No share target for library item", e)
    }
}
