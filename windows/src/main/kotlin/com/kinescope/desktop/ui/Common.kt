package com.kinescope.desktop.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.io.File
import javax.swing.JFileChooser

/**
 * A titled card; every screen is a column of these. Patch 83: the Fluent card (`FluentCard`: 8dp radius, a few percent of white over the
 * backdrop, a hairline, 24dp inside), the title a 16sp SemiBold line.
 */
@Composable
fun Section(title: String, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    FluentCard(modifier) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = Fluent.tokens.text)
        content()
    }
}

/** The app's one toggle (patch 83: `FluentToggle`, 44x24, orange when on, gray when off). The name is kept so the screens read as before. */
@Composable
fun KinescopeSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    FluentToggle(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
}

/** A button that opens a menu of [options] (label to value); [selected] is shown on the button with a chevron. */
@Composable
fun <T> ChoiceButton(selected: String, options: List<Pair<String, T>>, onPick: (T) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    var open by remember { mutableStateOf(false) }
    Column(modifier) {
        SecondaryButton(onClick = { open = true }, enabled = enabled) {
            Text(selected)
            FluentGlyph(FluentIcon.CHEVRON_DOWN, tint = Fluent.tokens.textSecondary, size = 16.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, value) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(value) })
            }
        }
    }
}

/** The text on the system clipboard, or empty. */
fun clipboardText(): String = try {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String ?: ""
} catch (_: Exception) {
    ""
}

/** A folder picker (Swing); null when cancelled. Call from a click handler. */
fun pickFolder(start: File?): File? {
    val chooser = JFileChooser(start).apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

/** A file picker (Swing); null when cancelled. */
fun pickFile(start: File?): File? {
    val chooser = JFileChooser(start).apply { fileSelectionMode = JFileChooser.FILES_ONLY }
    return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
}

fun humanSize(bytes: Long): String = when {
    bytes >= 1L shl 30 -> String.format("%.1f GB", bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> String.format("%.1f MB", bytes / (1L shl 20).toDouble())
    else -> String.format("%d KB", maxOf(1L, bytes / 1024))
}
