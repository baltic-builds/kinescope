package com.kinescope.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DownloadQueueBusTest {
    @Test
    fun completionRemovesTheQueueRowAndSignalsLibraryRefresh() {
        DownloadQueueBus.replace(emptyList())
        val before = DownloadQueueBus.completionVersion.value
        DownloadQueueBus.upsert(
            DownloadJobStatus(
                id = "job-1",
                url = "https://www.youtube.com/watch?v=abcdefghijk",
                qualityLabel = "1080p",
                state = JobState.SAVING,
                progressText = "Saving"
            )
        )

        DownloadQueueBus.complete("job-1")

        assertNull(DownloadQueueBus.find("job-1"))
        assertEquals(before + 1L, DownloadQueueBus.completionVersion.value)
    }
}

/** Kinescope 001: progress updates must not change the queue's order. */
class QueueProjection001Test {
    private fun row(id: String) = DownloadJobStatus(
        id = id,
        url = id,
        qualityLabel = "720p",
        state = JobState.QUEUED,
        progressText = ""
    )

    @org.junit.Test
    fun updatingOneJobKeepsAllOtherRowsInPlace() {
        val previous = DownloadQueueBus.jobs.value
        try {
            val first = row("first")
            val second = row("second")
            DownloadQueueBus.replace(listOf(first, second))
            DownloadQueueBus.update("first") {
                it.copy(state = JobState.RUNNING, progressFraction = 0.5f)
            }

            val current = DownloadQueueBus.jobs.value
            org.junit.Assert.assertEquals(listOf("first", "second"), current.map { it.id })
            org.junit.Assert.assertEquals(JobState.RUNNING, current.first().state)
            org.junit.Assert.assertEquals(second, current.last())
        } finally {
            DownloadQueueBus.replace(previous)
        }
    }

    @org.junit.Test
    fun missingUpdatesNeverRecreateRemovedJobs() {
        val previous = DownloadQueueBus.jobs.value
        try {
            DownloadQueueBus.replace(listOf(row("remaining")))
            DownloadQueueBus.update("missing") {
                throw AssertionError("The missing job must not be transformed")
            }
            DownloadQueueBus.remove("missing")
            org.junit.Assert.assertEquals(
                listOf("remaining"),
                DownloadQueueBus.jobs.value.map { it.id }
            )
        } finally {
            DownloadQueueBus.replace(previous)
        }
    }
}
