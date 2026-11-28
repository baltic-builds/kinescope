package android.util

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException

/**
 * Desktop shim for android.util.AtomicFile with the same contract: a write goes to a side file and replaces the real one only when
 * [finishWrite] succeeds, so a crash in the middle leaves the previous content (or the backup of it) readable.
 */
class AtomicFile(val baseFile: File) {
    private val newName = File(baseFile.path + ".new")
    private val backup = File(baseFile.path + ".bak")

    fun delete() {
        baseFile.delete()
        newName.delete()
        backup.delete()
    }

    @Throws(IOException::class)
    fun startWrite(): FileOutputStream {
        if (baseFile.exists()) {
            // Keep the last good content aside; a leftover .new from a crashed write is simply overwritten.
            if (!backup.exists() && !baseFile.renameTo(backup)) {
                // Could not move it (a reader holds it open on Windows): copy instead so the old content survives.
                baseFile.copyTo(backup, overwrite = true)
            }
        }
        baseFile.parentFile?.mkdirs()
        return FileOutputStream(newName)
    }

    @Throws(IOException::class)
    fun finishWrite(out: FileOutputStream?) {
        if (out == null) return
        out.flush()
        runCatching { out.fd.sync() }
        out.close()
        baseFile.delete()
        if (!newName.renameTo(baseFile)) newName.copyTo(baseFile, overwrite = true).also { newName.delete() }
        backup.delete()
    }

    fun failWrite(out: FileOutputStream?) {
        runCatching { out?.close() }
        newName.delete()
        if (!baseFile.exists() && backup.exists()) backup.renameTo(baseFile)
        backup.delete()
    }

    @Throws(IOException::class)
    fun openRead(): FileInputStream {
        if (backup.exists() && !baseFile.exists()) backup.renameTo(baseFile)
        return FileInputStream(baseFile)
    }

    @Throws(IOException::class)
    fun readFully(): ByteArray = openRead().use { it.readBytes() }
}
