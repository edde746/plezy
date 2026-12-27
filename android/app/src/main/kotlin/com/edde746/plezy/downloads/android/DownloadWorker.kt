package com.edde746.plezy.downloads.android

import android.content.Context
import android.os.Build
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.edde746.plezy.PlezyApplication
import com.edde746.plezy.log.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.seconds

/**
 * The worker downloads run in where no [DownloadJobService] can ([DownloadScheduler] enqueues it): a foreground
 * `dataSync` service with the downloads' notification ([DownloadNotifications]) while tasks are under way, the transfers
 * running in its coroutine ([runDownloads]). When tasks wait for the network or for their server at the end, it ends as
 * a retry, so WorkManager runs it again after its backoff (30 s, doubling) once its network constraint holds, starting
 * the process if it has to.
 * The system stopping it (the constraint gone, a time limit) cancels it: the transfers stop keeping their bytes, the
 * downloader queues them again, and they carry on in the next run.
 *
 * Started in a process WorkManager launched for it (the app was killed), it has the app install its downloader
 * ([AndroidDownloads.ensureInstalled]), which reschedules the tasks the last process left. Android 12+ refuses a
 * foreground service started from the background: the worker then runs as plain work (the system's time limit applies)
 * and goes to the foreground when the app next does.
 */
internal class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val downloads = (applicationContext as PlezyApplication).downloads
        withContext(Dispatchers.Main) { downloads.ensureInstalled() }
        try {
            val again = runDownloads(downloads) {
                // Refused in the background: try again each time the app comes to the foreground.
                var seen = downloads.foregrounds.value
                while (!goForeground(downloads)) {
                    seen = downloads.foregrounds.first { it > seen }
                    delay(FOREGROUND_SETTLE)
                }
            }
            return if (again) Result.retry() else Result.success()
        } finally {
            // WorkManager knows the reason from Android 12 on.
            if (isStopped) {
                val reason = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) " (reason $stopReason)" else ""
                Log.i(TAG) { "Download worker stopped$reason" }
            }
        }
    }

    private suspend fun goForeground(downloads: AndroidDownloads): Boolean = try {
        setForeground(withContext(Dispatchers.Main) { downloads.notifications.foregroundInfo(downloads.waitingForNetwork()) })
        true
    } catch (e: IllegalStateException) {
        // ForegroundServiceStartNotAllowedException: the app is in the background (Android 12+).
        Log.w(TAG) { "Downloads can't start their foreground service now: ${e::class.simpleName}" }
        false
    }

    private companion object {
        const val TAG = "Downloads"
        val FOREGROUND_SETTLE = 1.seconds
    }
}
