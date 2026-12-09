package com.music.spotui.data.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.myspoti.host.android.AppLog
import com.music.spotui.data.preferences.LikedSyncStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * OS-scheduled background worker for two-way Spotify <-> YouTube Music Liked Music sync.
 * Runs periodically (even after app closure or device reboot) and on network reconnection retries.
 */
class LikedSyncJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val ctx = applicationContext
        if (!LikedSyncStore.forContext(ctx).snapshot.enabled) {
            return false
        }
        activeJob?.cancel()
        activeJob = scope.launch {
            var retryNeeded = false
            try {
                val report = LikedMusicSync.runBackgroundSync(ctx)
                retryNeeded = report == null || report.error != null
            } catch (t: Throwable) {
                AppLog.d("liked sync bg job error: ${t.message}")
                retryNeeded = true
            } finally {
                jobFinished(params, params.jobId == JOB_ID_RETRY && retryNeeded)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        activeJob?.cancel()
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val JOB_ID_PERIODIC = 4107
        private const val JOB_ID_RETRY = 4108
        private const val PERIODIC_INTERVAL_MS = 15 * 60_000L

        fun schedulePeriodic(context: Context) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            if (scheduler.getPendingJob(JOB_ID_PERIODIC) != null) return
            val info = JobInfo.Builder(JOB_ID_PERIODIC, ComponentName(app, LikedSyncJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(PERIODIC_INTERVAL_MS)
                .setPersisted(true)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun scheduleRetry(context: Context, delayMs: Long = 5_000L) {
            val app = context.applicationContext
            val scheduler = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            val info = JobInfo.Builder(JOB_ID_RETRY, ComponentName(app, LikedSyncJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setMinimumLatency(delayMs.coerceAtLeast(1_000L))
                .setOverrideDeadline(15 * 60_000L)
                .build()
            runCatching { scheduler.schedule(info) }
        }

        fun cancelAll(context: Context) {
            val scheduler = context.applicationContext.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
            runCatching {
                scheduler.cancel(JOB_ID_PERIODIC)
                scheduler.cancel(JOB_ID_RETRY)
            }
        }
    }
}
