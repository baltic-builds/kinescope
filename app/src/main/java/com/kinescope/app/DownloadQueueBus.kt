package com.kinescope.app

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class JobState {
    QUEUED,
    PREPARING,
    RUNNING,
    PROCESSING,
    SAVING,
    PAUSED,
    INTERRUPTED,
    DONE,
    FAILED,
    STOPPED
}

enum class FailureKind {
    NO_INTERNET,
    CONNECTION_BLOCKED,
    YOUTUBE_VERIFICATION,
    INSTAGRAM_LOGIN,
    PRIVATE_VIDEO,
    AGE_RESTRICTED,
    UNAVAILABLE,
    STORAGE,
    ENGINE,
    CANCELLED,
    OTHER
}

data class DownloadJobStatus(
    val id: String,
    val url: String,
    val qualityLabel: String,
    val state: JobState,
    val progressText: String,
    val progressFraction: Float? = null,
    val failureKind: FailureKind? = null
)

/**
 * In-process projection of the durable download journal. DownloadJobStore is
 * the source of truth across process death; this flow only drives Compose UI.
 */
object DownloadQueueBus {
    private val _jobs = MutableStateFlow<List<DownloadJobStatus>>(emptyList())
    val jobs = _jobs.asStateFlow()

    private val _completionVersion = MutableStateFlow(0L)
    val completionVersion = _completionVersion.asStateFlow()

    fun replace(statuses: List<DownloadJobStatus>) {
        _jobs.value = statuses
    }

    fun upsert(status: DownloadJobStatus) {
        _jobs.update { current -> current.filterNot { it.id == status.id } + status }
    }

    fun update(id: String, transform: (DownloadJobStatus) -> DownloadJobStatus) {
        // Kinescope 001: preserve order and avoid no-op list allocations.
        _jobs.update change@{ current ->
            val index = current.indexOfFirst { it.id == id }
            if (index < 0) return@change current
            val previous = current[index]
            val next = transform(previous)
            if (next == previous) current
            else current.toMutableList().also { it[index] = next }
        }
    }

    fun remove(id: String) {
        _jobs.update { current ->
            if (current.none { it.id == id }) current
            else current.filterNot { it.id == id }
        }
    }

    /** Removes a successful job from the queue and tells the UI to refresh the published library. */
    fun complete(id: String) {
        remove(id)
        _completionVersion.update { it + 1L }
    }

    fun find(id: String): DownloadJobStatus? = _jobs.value.firstOrNull { it.id == id }
}
