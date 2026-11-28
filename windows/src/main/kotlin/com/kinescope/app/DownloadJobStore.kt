package com.kinescope.app

import android.content.Context
import android.util.AtomicFile
import com.kinescope.desktop.platform.Str
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** One accepted download, as kept in the journal. Progress ticks are intentionally not persisted. */
data class StoredDownloadJob(
    val id: String,
    val canonicalUrl: String,
    val videoId: String,
    val qualityId: QualityId,
    val state: JobState,
    val failureKind: FailureKind? = null,
    val destinationSubfolder: String,
    val createdAtMillis: Long,
    val updatedAtMillis: Long
)

/**
 * Windows build of the atomic job journal. Same file name, JSON layout and recovery rule as the phone app (a job that was queued or
 * running when the app died comes back INTERRUPTED, never silently restarted); it just has no MediaStore "pending" row to clean.
 */
object DownloadJobStore {
    private const val FILE_NAME = "download-jobs.json"
    private const val FORMAT_VERSION = 1
    private const val MAX_JOBS = 64
    const val DEFAULT_SUBFOLDER = "Kinescope"

    private val EXECUTION_STATES = setOf(JobState.PREPARING, JobState.RUNNING, JobState.PROCESSING, JobState.SAVING)
    private val TERMINAL_STATES = setOf(JobState.DONE, JobState.STOPPED)

    @Synchronized
    fun load(context: Context): List<StoredDownloadJob> {
        val file = journalFile(context)
        if (!file.exists()) return emptyList()
        return try {
            decode(AtomicFile(file).openRead().bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            val quarantine = File(context.filesDir, "$FILE_NAME.corrupt-${System.currentTimeMillis()}")
            runCatching { file.renameTo(quarantine) }
            AppLog.e("JobStore", "Job journal was corrupt; quarantined and starting empty", e)
            emptyList()
        }
    }

    @Synchronized
    fun find(context: Context, id: String): StoredDownloadJob? = load(context).firstOrNull { it.id == id }

    @Synchronized
    fun findActiveDuplicate(context: Context, videoId: String): StoredDownloadJob? =
        load(context).firstOrNull { it.videoId == videoId && it.state !in TERMINAL_STATES }

    @Synchronized
    fun upsert(context: Context, job: StoredDownloadJob) {
        val current = load(context).filterNot { it.id == job.id }.toMutableList()
        current += job
        write(context, current.sortedBy { it.createdAtMillis }.takeLast(MAX_JOBS))
    }

    @Synchronized
    fun update(context: Context, id: String, transform: (StoredDownloadJob) -> StoredDownloadJob): StoredDownloadJob? {
        val current = load(context).toMutableList()
        val index = current.indexOfFirst { it.id == id }
        if (index < 0) return null
        val updated = transform(current[index]).copy(updatedAtMillis = System.currentTimeMillis())
        current[index] = updated
        write(context, current)
        return updated
    }

    @Synchronized
    fun remove(context: Context, id: String) {
        write(context, load(context).filterNot { it.id == id })
    }

    /** Rebuilds the queue projection at start: every unfinished job is merged into the bus, running ones as INTERRUPTED. */
    @Synchronized
    fun restoreToBus(context: Context) {
        val persisted = load(context).filterNot { it.state in TERMINAL_STATES }.sortedBy { it.createdAtMillis }
        val normalized = persisted.map { original ->
            var job = original
            if (job.state == JobState.QUEUED || job.state in EXECUTION_STATES) {
                job = job.copy(state = JobState.INTERRUPTED, failureKind = FailureKind.CANCELLED, updatedAtMillis = System.currentTimeMillis())
            }
            if (job != original) upsert(context, job)
            job
        }
        normalized.forEach { job ->
            DownloadQueueBus.upsert(
                DownloadJobStatus(
                    id = job.id,
                    url = job.canonicalUrl,
                    qualityLabel = Str(qualityPreset(job.qualityId).labelKey),
                    state = job.state,
                    progressText = restoredStatusText(job),
                    progressFraction = null,
                    failureKind = job.failureKind
                )
            )
        }
        cleanupOrphanedWorkspaces(context, normalized.mapTo(mutableSetOf()) { it.id })
        if (normalized.isNotEmpty()) AppLog.i("JobStore", "Restored ${normalized.size} recoverable job(s)")
    }

    fun workspaceDir(context: Context, id: String): File = File(context.cacheDir, "jobs/$id")

    fun cleanupWorkspace(context: Context, id: String) {
        runCatching { workspaceDir(context, id).deleteRecursively() }
            .onFailure { AppLog.e("JobStore", "Could not clean workspace job=$id", it) }
    }

    private fun cleanupOrphanedWorkspaces(context: Context, liveIds: Set<String>) {
        File(context.cacheDir, "jobs").listFiles()?.filter { it.isDirectory && it.name !in liveIds }?.forEach { directory ->
            runCatching { directory.deleteRecursively() }.onFailure { AppLog.e("JobStore", "Could not clean orphan workspace", it) }
        }
    }

    private fun restoredStatusText(job: StoredDownloadJob): String = when {
        job.state == JobState.PAUSED && job.failureKind == FailureKind.YOUTUBE_VERIFICATION -> Str("error_youtube_verification")
        job.state == JobState.PAUSED && job.failureKind == FailureKind.INSTAGRAM_LOGIN -> Str("error_instagram_login")
        job.state == JobState.PAUSED -> Str("status_paused")
        job.state == JobState.INTERRUPTED -> Str("status_interrupted")
        else -> Str("status_retry_available")
    }

    private fun write(context: Context, jobs: List<StoredDownloadJob>) {
        val atomic = AtomicFile(journalFile(context))
        val payload = JSONObject().apply {
            put("version", FORMAT_VERSION)
            put("jobs", JSONArray().apply { jobs.forEach { put(it.toJson()) } })
        }.toString()
        val stream = atomic.startWrite()
        try {
            stream.write(payload.toByteArray(Charsets.UTF_8))
            stream.flush()
            atomic.finishWrite(stream)
        } catch (e: Exception) {
            atomic.failWrite(stream)
            throw e
        }
    }

    private fun decode(text: String): List<StoredDownloadJob> {
        val root = JSONObject(text)
        check(root.optInt("version", -1) == FORMAT_VERSION) { "Unsupported job-journal version" }
        val array = root.optJSONArray("jobs") ?: JSONArray()
        return buildList {
            for (index in 0 until array.length()) {
                val obj = array.getJSONObject(index)
                val failure = obj.optString("failureKind").takeIf { it.isNotBlank() }
                    ?.let { runCatching { FailureKind.valueOf(it) }.getOrNull() }
                add(
                    StoredDownloadJob(
                        id = obj.getString("id"),
                        canonicalUrl = obj.getString("canonicalUrl"),
                        videoId = obj.getString("videoId"),
                        qualityId = QualityId.fromPersisted(obj.optString("qualityId")) ?: QualityId.VIDEO_1080,
                        state = runCatching { JobState.valueOf(obj.getString("state")) }.getOrDefault(JobState.INTERRUPTED),
                        failureKind = failure,
                        destinationSubfolder = obj.optString("destinationSubfolder", DEFAULT_SUBFOLDER),
                        createdAtMillis = obj.optLong("createdAtMillis", System.currentTimeMillis()),
                        updatedAtMillis = obj.optLong("updatedAtMillis", System.currentTimeMillis())
                    )
                )
            }
        }
    }

    private fun StoredDownloadJob.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("canonicalUrl", canonicalUrl)
        put("videoId", videoId)
        put("qualityId", qualityId.persistedValue)
        put("state", state.name)
        put("failureKind", failureKind?.name ?: "")
        put("destinationSubfolder", destinationSubfolder)
        put("createdAtMillis", createdAtMillis)
        put("updatedAtMillis", updatedAtMillis)
    }

    private fun journalFile(context: Context) = File(context.filesDir, FILE_NAME)
}
