package com.edde746.plezy.downloads.android

import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.edde746.plezy.log.Log
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Has the downloads run while a queue is active, on the network Wi-Fi only asks for: Wi-Fi or Ethernet (a VPN over them
 * included), else any connected one. On Android 14 and later a [DownloadJobService] runs them where the system takes a
 * job, while the app is on screen; else one [DownloadWorker] stays enqueued (unique work). It is enqueued again
 * (replacing what's there) when there is none, when the constraint changed (the running worker stops; its transfers
 * queue again and continue in the new one), or when it waits out a retry's backoff although the network is back. The
 * worker ends on its own once no queue is active ([DownloadWorker]). Main thread.
 */
internal class DownloadScheduler(private val context: Context) {
    private val workManager: WorkManager by lazy { WorkManager.getInstance(context) }
    private val scope = MainScope()

    /** Wi-Fi only while a queue is active; null while none is. */
    private var active: Boolean? = null

    /** Wi-Fi only while the worker is to run them; null while no queue is active or a job runs them. */
    private val wanted = MutableStateFlow<Boolean?>(null)
    private var started = false

    /** [schedule] was called since the worker was last enqueued. */
    private var asked = false

    /** A queue has work: the job or the worker runs, on an unmetered network when [wifiOnly]. */
    fun schedule(wifiOnly: Boolean) {
        active = wifiOnly
        if (scheduleJob(wifiOnly)) return
        wanted.value = wifiOnly
        asked = true
        if (started) return
        started = true
        scope.launch {
            combine(wanted, workManager.getWorkInfosForUniqueWorkFlow(WORK)) { wifiOnly, infos -> wifiOnly to infos }
                .collect { (wifiOnly, infos) -> if (wifiOnly != null) reconcile(wifiOnly, infos) }
        }
    }

    /**
     * The app came on screen: a job takes over from the worker, or starts again after the user stopped it; where the
     * system takes none, the worker runs them.
     */
    fun onForeground() {
        active?.let(::schedule)
    }

    /** A job runs the transfers instead of the worker; false where none can (before Android 14, or not on screen). */
    private fun scheduleJob(wifiOnly: Boolean): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        if (!DownloadJobService.schedule(context, wifiOnly, network(wifiOnly))) return false
        wanted.value = null
        workManager.cancelUniqueWork(WORK)
        return true
    }

    /** No queue has work: a run ends by itself; one waiting for its network stays for when it's back. */
    fun idle() {
        active = null
        wanted.value = null
    }

    private fun reconcile(wifiOnly: Boolean, infos: List<WorkInfo>) {
        val work = infos.firstOrNull { !it.state.isFinished }
        val replace = when {
            // A worker that failed (it threw) isn't started over and over: only when the queue asks again.
            work == null -> asked || infos.none { it.state == WorkInfo.State.FAILED }
            tag(wifiOnly) !in work.tags -> true
            // A retry waiting for its backoff (DownloadWorker ended while the network was away), and the network is back.
            work.state == WorkInfo.State.ENQUEUED && work.runAttemptCount > 0 -> true
            else -> false
        }
        if (!replace) return
        Log.i(TAG) { "Scheduling the download worker (wifiOnly=$wifiOnly, was ${work?.state})" }
        asked = false
        workManager.enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, request(wifiOnly))
    }

    private fun request(wifiOnly: Boolean) = OneTimeWorkRequestBuilder<DownloadWorker>()
        .setConstraints(constraints(wifiOnly))
        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, RETRY_SECONDS, TimeUnit.SECONDS)
        .addTag(tag(wifiOnly))
        .build()

    // Any network, or Wi-Fi only's. The network types alone (CONNECTED, UNMETERED) ask for one that passed Android's
    // internet check, which a home network cut off from the internet never does although its server is in reach: from
    // Android 9 on, the request asks without it.
    // Wi-Fi only's: an unmetered Wi-Fi or Ethernet network, whether or not a VPN runs over it. The system counts a VPN
    // metered unless its app declares it unmetered, so the unmetered network type alone, which JobScheduler judges on
    // the app's default network (the VPN), would hold the worker back behind most VPNs; this request is met by the
    // network under the VPN. It is met by a metered Wi-Fi (a hotspot) too: the downloader itself holds the tasks back
    // there, and goes on once the Wi-Fi is unmetered.
    private fun constraints(wifiOnly: Boolean): Constraints {
        val type = if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return Constraints.Builder().setRequiredNetworkType(type).build()
        return Constraints.Builder().setRequiredNetworkRequest(network(wifiOnly), type).build()
    }

    private fun network(wifiOnly: Boolean): NetworkRequest = NetworkRequest.Builder().apply {
        addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        if (wifiOnly) {
            addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
        }
    }.build()

    private fun tag(wifiOnly: Boolean): String = if (wifiOnly) TAG_WIFI else TAG_ANY

    private companion object {
        const val TAG = "Downloads"
        const val WORK = "downloads"
        // A worker enqueued with an earlier constraint (Wi-Fi only's unmetered type, which held it back behind a VPN;
        // the connected type, which waited for the internet) has another tag, so the next schedule replaces it.
        const val TAG_WIFI = "downloads:wifi"
        const val TAG_ANY = "downloads:any"
        const val RETRY_SECONDS = 30L
    }
}
