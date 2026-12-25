package com.edde746.plezy.downloads.android

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * One run of [downloads]' transfers, in the [DownloadJobService] or the [DownloadWorker]: the tasks waiting for their
 * server try again ([AndroidDownloads.retryUnreachable]), and the transfers run in here ([TransferHost.attach]) until no
 * task has been under way for a moment, [alongside] them what the caller needs while they do. True when tasks wait for
 * the network or for their server then, so the system is to run this again. The downloader is installed
 * ([AndroidDownloads.ensureInstalled]).
 */
internal suspend fun runDownloads(downloads: AndroidDownloads, alongside: suspend CoroutineScope.() -> Unit = {}): Boolean {
    withContext(Dispatchers.Main) { downloads.retryUnreachable() }
    // After a process start the downloader reads its tasks first (milliseconds): give it a moment to have work.
    if (withTimeoutOrNull(START_GRACE) { downloads.active.first { it } } != null) {
        withContext(Dispatchers.Main) { downloads.notifications.ensureChannel() }
        try {
            serve(downloads, alongside)
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                // Another run that took over shows the running task in the same notification.
                if (!downloads.host.attached) downloads.notifications.runEnded()
            }
        }
    }
    return withContext(Dispatchers.Main) { downloads.waitingForNetwork() }
}

@OptIn(ExperimentalCoroutinesApi::class)
private suspend fun serve(downloads: AndroidDownloads, alongside: suspend CoroutineScope.() -> Unit) = coroutineScope {
    val transfers = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext.job) + Dispatchers.IO)
    downloads.host.attach(transfers)
    val beside = launch { alongside() }
    try {
        downloads.active.transformLatest { active ->
            if (!active) {
                delay(END_GRACE)
                emit(Unit)
            }
        }.first()
    } finally {
        downloads.host.detach(transfers)
        transfers.cancel()
        beside.cancel()
    }
}

private val START_GRACE = 10.seconds
private val END_GRACE = 2.seconds
