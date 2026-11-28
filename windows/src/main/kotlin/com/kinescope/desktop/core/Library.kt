package com.kinescope.desktop.core

import java.awt.Desktop
import java.io.File

/** A finished file in the download folder. */
data class LibraryItem(val file: File, val sizeBytes: Long, val modifiedMillis: Long, val isAudio: Boolean)

/** The library is simply the download folder: no database to get out of step with what is on disk. */
object Library {
    private val audioExt = setOf("mp3", "m4a", "opus", "ogg", "wav", "flac", "aac")
    private val mediaExt = audioExt + setOf("mp4", "mkv", "webm", "mov", "avi")

    fun list(dir: File): List<LibraryItem> =
        dir.listFiles()?.filter { it.isFile && it.extension.lowercase() in mediaExt }
            ?.map { LibraryItem(it, it.length(), it.lastModified(), it.extension.lowercase() in audioExt) }
            ?.sortedByDescending { it.modifiedMillis }
            .orEmpty()

    /** Moves a finished file into [dir] under a name that does not overwrite anything. */
    fun moveInto(source: File, dir: File): File {
        dir.mkdirs()
        var target = File(dir, source.name)
        var n = 1
        while (target.exists()) {
            target = File(dir, "${source.nameWithoutExtension} ($n).${source.extension}")
            n++
        }
        if (!source.renameTo(target)) {
            source.copyTo(target)
            source.delete()
        }
        return target
    }

    /** The finished media files a workspace holds (partial and side files are left out). */
    fun finishedIn(workspace: File): List<File> =
        workspace.listFiles()?.filter { it.isFile && it.extension.lowercase() in mediaExt }?.sortedBy { it.name }.orEmpty()

    fun open(file: File): Boolean = runCatching { Desktop.getDesktop().open(file); true }.getOrDefault(false)

    fun showInFolder(file: File): Boolean = runCatching {
        ProcessBuilder("explorer.exe", "/select,", file.path).start()
        true
    }.getOrDefault(false)

    fun delete(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)
}
