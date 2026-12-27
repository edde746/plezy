package com.edde746.plezy.downloads.android

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import androidx.annotation.RequiresApi
import com.edde746.plezy.PlezyApplication
import com.edde746.plezy.log.Log
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * The downloads' transfers as a user-initiated data transfer job (Android 14+). The system gives a foreground `dataSync`
 * service, the [DownloadWorker]'s, six hours a day; it stops a job too (after 6 to 12 hours, or as its network goes), but
 * runs it again from the background, unless the user stopped it. The job runs them ([runDownloads]) with the downloads'
 * notification. The app can schedule one only while it is on screen ([schedule]).
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
internal class DownloadJobService : JobService() {
    private val scope = MainScope()
    private var run: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        // Before the downloader is installed, whose tasks ask for a run at once.
        running = params.extras.getBoolean(WIFI_ONLY)
        val downloads = (application as PlezyApplication).downloads
        downloads.ensureInstalled()
        downloads.notifications.ensureChannel()
        setNotification(params, DownloadNotifications.ID, downloads.notifications.foreground(waitingForNetwork = false), JOB_END_NOTIFICATION_POLICY_REMOVE)
        run = scope.launch {
            // A task that came as the transfers ended found this job running, so none was scheduled: it is served here.
            var again: Boolean
            do {
                again = runDownloads(downloads)
            } while (downloads.active.value)
            running = null
            jobFinished(params, again)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        Log.i(TAG) { "Download job stopped (reason ${params.stopReason})" }
        run?.cancel()
        running = null
        return params.stopReason != JobParameters.STOP_REASON_USER
    }

    /** The transfers' connections go over the app's default network, and one that breaks is tried again. */
    override fun onNetworkChanged(params: JobParameters) = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "Downloads"
        private const val WIFI_ONLY = "wifiOnly"
        private const val JOB = 1
        private const val RETRY_MILLIS = 30_000L

        /** The running job's Wi-Fi only; null while none runs. Main thread. */
        private var running: Boolean? = null

        /** The downloads' own jobs, apart from WorkManager's, which numbers its own from 0. */
        private fun scheduler(context: Context): JobScheduler =
            context.getSystemService(JobScheduler::class.java).forNamespace("downloads")

        /**
         * Has a job run the transfers on a network [network] describes, unless one does already; false when the system
         * takes none now (the app isn't on screen), with none left then. Main thread.
         */
        fun schedule(context: Context, wifiOnly: Boolean, network: NetworkRequest): Boolean {
            if (running == wifiOnly) return true
            val job = JobInfo.Builder(JOB, ComponentName(context, DownloadJobService::class.java))
                .setUserInitiated(true)
                .setRequiredNetwork(network)
                .setBackoffCriteria(RETRY_MILLIS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
                .setPersisted(true)
                .setExtras(PersistableBundle().apply { putBoolean(WIFI_ONLY, wifiOnly) })
                .build()
            val scheduler = scheduler(context)
            if (scheduler.schedule(job) == JobScheduler.RESULT_SUCCESS) {
                Log.i(TAG) { "Scheduled the download job (wifiOnly=$wifiOnly)" }
                return true
            }
            scheduler.cancel(JOB)
            return false
        }
    }
}
