package com.kinescope.desktop.core

import android.content.Context
import com.kinescope.app.AppLog
import com.kinescope.app.DownloadErrorClassifier
import com.kinescope.app.DownloadJobStatus
import com.kinescope.app.DownloadJobStore
import com.kinescope.app.DownloadQueueBus
import com.kinescope.app.DpiBypass
import com.kinescope.app.DpiEngine
import com.kinescope.app.DpiPrefs
import com.kinescope.app.FailureKind
import com.kinescope.app.JobState
import com.kinescope.app.MediaSource
import com.kinescope.app.MediaUrlParser
import com.kinescope.app.NetClassWatcher
import com.kinescope.app.QualityId
import com.kinescope.app.StoredDownloadJob
import com.kinescope.app.StrategyOutcome
import com.kinescope.app.YtdlpLine
import com.kinescope.app.instagramArgs
import com.kinescope.app.mediaSource
import com.kinescope.app.qualityPreset
import com.kinescope.desktop.platform.Str
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** What happened to a link handed to [DownloadManager.enqueue]. */
sealed interface EnqueueResult {
    data class Added(val id: String) : EnqueueResult
    object NotALink : EnqueueResult
    object Duplicate : EnqueueResult
}

/** The yt-dlp client profiles tried in turn (same ladder as the phone app). */
internal enum class Profile(val extractorArgs: String?, val forceIpv4: Boolean, val useCookies: Boolean, val refreshFirst: Boolean = false) {
    DEFAULT(null, false, true),
    AFTER_REFRESH(null, false, true, refreshFirst = true),
    WEB_SAFARI_IPV4("youtube:player_client=web_safari", true, true),
    ANDROID_VR_LOGGED_OUT("youtube:player_client=android_vr", false, false)
}

/**
 * The download queue of the Windows app: one worker, jobs run one at a time in the order they were added. It keeps the phone app's
 * rules: the journal is written before anything runs, a job that was running when the app died comes back INTERRUPTED (never
 * restarted by itself), a stopped download is removed from the queue, a paused one keeps its partial file and resumes.
 *
 * The bypass is used per job exactly as on the phone: the verified strategy chain is tried in order, the first one that passes a
 * health check carries the download, and the outcome is written to the strategy memory (a finished download is real evidence).
 */
class DownloadManager(private val context: Context, private val notify: (String, String) -> Unit = { _, _ -> }) {
    private val queue = LinkedBlockingQueue<String>()
    private val running = AtomicBoolean(false)
    private val control = java.util.concurrent.ConcurrentHashMap<String, Control>()
    @Volatile private var runner: YtDlpRunner? = null
    @Volatile private var currentId: String? = null
    private val worker = Thread(::loop, "download-worker").apply { isDaemon = true }

    private enum class Control { PAUSE, STOP }

    fun start() {
        DownloadJobStore.restoreToBus(context)
        if (!worker.isAlive) worker.start()
    }

    fun enqueue(raw: String, quality: QualityId = DesktopSettings.quality(context)): EnqueueResult {
        val parsed = MediaUrlParser.firstFromText(raw) ?: MediaUrlParser.parse(raw) ?: return EnqueueResult.NotALink
        if (DownloadJobStore.findActiveDuplicate(context, parsed.mediaId) != null) return EnqueueResult.Duplicate
        val now = System.currentTimeMillis()
        val job = StoredDownloadJob(
            id = UUID.randomUUID().toString(),
            canonicalUrl = parsed.canonicalUrl,
            videoId = parsed.mediaId,
            qualityId = quality,
            state = JobState.QUEUED,
            destinationSubfolder = DownloadJobStore.DEFAULT_SUBFOLDER,
            createdAtMillis = now,
            updatedAtMillis = now
        )
        DownloadJobStore.upsert(context, job)
        publish(job, Str("status_queued"))
        queue.put(job.id)
        return EnqueueResult.Added(job.id)
    }

    /** Pause ends the process and keeps the partial file; Resume queues the job again. */
    fun pause(id: String) = interrupt(id, Control.PAUSE)

    /** Stop ends the process and removes the job from the queue. */
    fun stop(id: String) = interrupt(id, Control.STOP)

    fun resume(id: String) {
        val job = DownloadJobStore.update(context, id) { it.copy(state = JobState.QUEUED, failureKind = null) } ?: return
        publish(job, Str("status_queued"))
        queue.put(id)
    }

    /** Restarts a job in another format (the queue's per-row format button). */
    fun restartWithQuality(id: String, quality: QualityId) {
        if (currentId == id) {
            control[id] = Control.PAUSE
            runner?.cancel()
        }
        DownloadJobStore.cleanupWorkspace(context, id)
        val job = DownloadJobStore.update(context, id) { it.copy(qualityId = quality, state = JobState.QUEUED, failureKind = null) } ?: return
        publish(job, Str("status_queued"))
        queue.put(id)
    }

    /** Stops everything that runs (the "refresh" actions do this before they touch the engine) and queues it again afterwards. */
    fun suspendAll(): () -> Unit {
        val active = currentId
        val waiting = DownloadJobStore.load(context).filter { it.state == JobState.QUEUED }.map { it.id }
        if (active != null) {
            control[active] = Control.PAUSE
            runner?.cancel()
        }
        return { (listOfNotNull(active) + waiting).distinct().forEach { resume(it) } }
    }

    private fun interrupt(id: String, action: Control) {
        if (currentId == id) {
            control[id] = action
            runner?.cancel()
            return
        }
        // Not running: change the journal and the screen directly.
        if (action == Control.STOP) {
            DownloadJobStore.cleanupWorkspace(context, id)
            DownloadJobStore.remove(context, id)
            DownloadQueueBus.remove(id)
        } else {
            DownloadJobStore.update(context, id) { it.copy(state = JobState.PAUSED) }?.let { publish(it, Str("status_paused")) }
        }
    }

    private fun loop() {
        while (true) {
            val id = try {
                queue.take()
            } catch (_: InterruptedException) {
                return
            }
            val job = DownloadJobStore.find(context, id) ?: continue
            if (job.state != JobState.QUEUED) continue
            running.set(true)
            currentId = id
            try {
                runJob(job)
            } catch (e: Exception) {
                AppLog.e("Download", "Job crashed job=$id", e)
                fail(job, FailureKind.OTHER, Str("error_download_generic", e.message.orEmpty().take(120)))
            } finally {
                currentId = null
                runner = null
                control.remove(id)
                running.set(false)
            }
        }
    }

    private fun runJob(job: StoredDownloadJob) {
        val missing = Tools.missing()
        if (missing.isNotEmpty()) {
            fail(job, FailureKind.ENGINE, Str("error_tools_missing", missing.joinToString(", ")))
            return
        }
        val preset = qualityPreset(job.qualityId)
        val source = job.mediaSource
        val qualityArgs = if (source == MediaSource.INSTAGRAM) instagramArgs(job.qualityId) else preset.args
        val profiles = if (source == MediaSource.INSTAGRAM) listOf(Profile.DEFAULT, Profile.AFTER_REFRESH)
        else Profile.entries.toList()
        val workspace = DownloadJobStore.workspaceDir(context, job.id)
        var lastError: String? = null

        for ((index, profile) in profiles.withIndex()) {
            control.remove(job.id)?.let { handleControl(job, it); return }
            if (profile.refreshFirst) {
                transition(job, JobState.PREPARING, Str("status_recovering_update"))
                runCatching { Tools.updateYtDlp() }
            }
            if (index > 0) {
                publishText(job, Str("status_recovering_retry", index + 1, profiles.size))
                Thread.sleep((1_500L..3_000L).random())
            }
            transition(job, JobState.RUNNING, Str("status_preparing_download"))
            val outcome = attempt(job, profile, qualityArgs, workspace)
            control.remove(job.id)?.let { handleControl(job, it); return }
            if (outcome.exitCode == 0) {
                finish(job, workspace)
                return
            }
            lastError = outcome.tail
            val recoverable = if (source == MediaSource.INSTAGRAM)
                DownloadErrorClassifier.isRecoverableInstagram(lastError, DesktopSettings.cookiesFile(context).isNotBlank() || DesktopSettings.cookiesBrowser(context).isNotBlank())
            else DownloadErrorClassifier.isRecoverableYoutubeBlock(lastError) || outcome.transportOnly
            AppLog.w("Download", "attempt ${index + 1}/${profiles.size} failed job=${job.id} profile=$profile recoverable=$recoverable")
            if (!recoverable) break
        }
        val kind = if (source == MediaSource.INSTAGRAM) DownloadErrorClassifier.classifyInstagram(lastError) else DownloadErrorClassifier.classify(lastError)
        val text = friendly(kind, lastError)
        if (kind == FailureKind.YOUTUBE_VERIFICATION || kind == FailureKind.INSTAGRAM_LOGIN) {
            DownloadJobStore.update(context, job.id) { it.copy(state = JobState.PAUSED, failureKind = kind) }?.let { publish(it, text) }
        } else {
            fail(job, kind, text)
        }
    }

    private class Attempt(val exitCode: Int, val tail: String, val transportOnly: Boolean)

    /** One run with the bypass chain (when on) and a final direct run when every strategy failed. */
    private fun attempt(job: StoredDownloadJob, profile: Profile, qualityArgs: List<String>, workspace: File): Attempt {
        val cls = NetClassWatcher.current(context)
        val lines = if (DesktopSettings.bypassForDownloads(context)) DpiBypass.activeChain(context, cls).take(3) else emptyList()
        var last = Attempt(-1, "", false)
        for (line in lines) {
            if (control.containsKey(job.id)) return last
            val session = DpiBypass.startLine(context, line, "dl")
            if (session == null) continue
            try {
                if (!DpiBypass.checkHealth(session.port).ok) {
                    DpiPrefs.recordOutcome(context, cls, line, StrategyOutcome.SOFT_BAD)
                    continue
                }
                last = execute(job, profile, qualityArgs, workspace, session.port)
                if (last.exitCode == 0) {
                    DpiPrefs.recordOutcome(context, cls, line, StrategyOutcome.REAL_OK)
                    return last
                }
                if (!last.transportOnly) return last
                DpiPrefs.recordOutcome(context, cls, line, StrategyOutcome.REAL_BAD)
            } finally {
                session.close()
            }
        }
        if (control.containsKey(job.id)) return last
        if (lines.isNotEmpty() && last.exitCode != -1) return last
        return execute(job, profile, qualityArgs, workspace, null)
    }

    private fun execute(job: StoredDownloadJob, profile: Profile, qualityArgs: List<String>, workspace: File, proxyPort: Int?): Attempt {
        val local = YtDlpRunner().also { runner = it }
        val lastOutput = java.util.concurrent.atomic.AtomicLong(System.nanoTime())
        val done = AtomicBoolean(false)
        // Watchdog: a run that prints nothing for 90 s is stuck (a dead route); end it so the next profile or strategy can try.
        val watchdog = Thread({
            while (!done.get()) {
                if (TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - lastOutput.get()) > STALL_SECONDS) {
                    AppLog.w("Download", "stalled job=${job.id}, ending the run")
                    local.cancel()
                    return@Thread
                }
                Thread.sleep(1_000)
            }
        }, "download-watchdog").apply { isDaemon = true }
        watchdog.start()
        val result = try {
            local.run(
                RunSpec(
                    url = job.canonicalUrl,
                    workspace = workspace,
                    qualityArgs = qualityArgs,
                    proxyPort = proxyPort,
                    extractorArgs = if (job.mediaSource == MediaSource.YOUTUBE) profile.extractorArgs else null,
                    forceIpv4 = profile.forceIpv4,
                    cookiesFile = DesktopSettings.cookiesFile(context),
                    cookiesBrowser = DesktopSettings.cookiesBrowser(context),
                    useCookies = profile.useCookies
                )
            ) { line ->
                lastOutput.set(System.nanoTime())
                val parsed = YtdlpLine.parse(line)
                if (parsed.percent != null) {
                    val fraction = (parsed.percent / 100f).coerceIn(0f, 1f)
                    val text = if (parsed.kbps != null) Str("progress_percent_speed", parsed.percent, "${parsed.kbps} KB/s") else Str("progress_percent_only", parsed.percent)
                    DownloadQueueBus.update(job.id) { it.copy(state = JobState.RUNNING, progressFraction = fraction, progressText = text) }
                } else if (com.kinescope.app.YtdlpLine.isQuiet(line)) {
                    DownloadQueueBus.update(job.id) { it.copy(state = JobState.PROCESSING, progressText = Str("status_processing"), progressFraction = null) }
                }
            }
        } finally {
            done.set(true)
        }
        val transport = result.exitCode != 0 && !result.cancelled && DownloadErrorClassifier.isTransportFailure(result.tail)
        return Attempt(if (result.cancelled && result.exitCode == 0) -2 else result.exitCode, result.tail, transport)
    }

    private fun finish(job: StoredDownloadJob, workspace: File) {
        transition(job, JobState.SAVING, Str("status_saving"))
        val files = Library.finishedIn(workspace)
        if (files.isEmpty()) {
            fail(job, FailureKind.ENGINE, Str("error_no_output"))
            return
        }
        val dir = DesktopSettings.downloadDir(context)
        val saved = try {
            files.map { Library.moveInto(it, dir) }
        } catch (e: Exception) {
            AppLog.e("Download", "Could not save job=${job.id}", e)
            fail(job, FailureKind.STORAGE, Str("error_storage"))
            return
        }
        DownloadJobStore.update(context, job.id) { it.copy(state = JobState.DONE, failureKind = null) }
        DownloadJobStore.cleanupWorkspace(context, job.id)
        DownloadQueueBus.complete(job.id)
        notify(Str("notification_done_title"), saved.first().nameWithoutExtension.take(80))
    }

    private fun handleControl(job: StoredDownloadJob, action: Control) {
        if (action == Control.STOP) {
            DownloadJobStore.cleanupWorkspace(context, job.id)
            DownloadJobStore.remove(context, job.id)
            DownloadQueueBus.remove(job.id)
        } else {
            DownloadJobStore.update(context, job.id) { it.copy(state = JobState.PAUSED) }?.let { publish(it, Str("status_paused")) }
        }
    }

    private fun friendly(kind: FailureKind, raw: String?): String = when (kind) {
        FailureKind.NO_INTERNET -> Str("error_no_internet")
        FailureKind.PRIVATE_VIDEO -> Str("error_private_video")
        FailureKind.AGE_RESTRICTED -> Str("error_age_restricted")
        FailureKind.YOUTUBE_VERIFICATION -> Str("error_youtube_verification")
        FailureKind.INSTAGRAM_LOGIN -> Str("error_instagram_login")
        FailureKind.CONNECTION_BLOCKED -> Str("error_connection_blocked", "YouTube")
        else -> Str("error_download_generic", lastErrorLine(raw))
    }

    private fun lastErrorLine(raw: String?): String =
        raw.orEmpty().lines().lastOrNull { it.contains("ERROR", ignoreCase = true) }?.substringAfter("ERROR:")?.trim()?.take(140)
            ?: raw.orEmpty().lines().lastOrNull { it.isNotBlank() }?.take(140).orEmpty()

    private fun fail(job: StoredDownloadJob, kind: FailureKind, text: String) {
        DownloadJobStore.update(context, job.id) { it.copy(state = JobState.FAILED, failureKind = kind) }?.let { publish(it, text) }
        DownloadJobStore.cleanupWorkspace(context, job.id)
        notify(Str("notification_failed_title"), text.take(100))
    }

    private fun transition(job: StoredDownloadJob, state: JobState, text: String) {
        DownloadJobStore.update(context, job.id) { it.copy(state = state, failureKind = null) }
        DownloadQueueBus.update(job.id) { it.copy(state = state, progressText = text, failureKind = null) }
    }

    private fun publishText(job: StoredDownloadJob, text: String) = DownloadQueueBus.update(job.id) { it.copy(progressText = text) }

    private fun publish(job: StoredDownloadJob, text: String) {
        DownloadQueueBus.upsert(
            DownloadJobStatus(
                id = job.id,
                url = job.canonicalUrl,
                qualityLabel = Str(qualityPreset(job.qualityId).labelKey),
                state = job.state,
                progressText = text,
                progressFraction = null,
                failureKind = job.failureKind
            )
        )
    }

    fun isBusy(): Boolean = running.get()

    private companion object {
        const val STALL_SECONDS = 90L
    }
}
