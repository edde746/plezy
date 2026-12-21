package com.edde746.plezy.backend

import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ExternalIds
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * One media server's external ids ([MediaBackend.fetchExternalIds]) for one signed-in user. An item's cached detail row
 * answers first ([cached], read anew at each ask and never kept here); while [offline] that is the only answer, the rest
 * have no ids and nothing is fetched or kept. Otherwise ids fetched in the last [PLAYBACK_METADATA_CACHE_FRESHNESS]
 * answer at once and an item already being fetched shares that fetch. Every other item goes out in one [fetch] in
 * [scope] with the rest asked by the time it starts, at most [BATCH_SIZE] items a fetch; items asked while it runs go
 * out together in the next one. A fetch that fails fails the items it carried and keeps nothing, so they are fetched
 * again when next asked. [forget] drops an item's answer, and that of a fetch of it still running. Once [scope] ends or
 * [close] (the client closed) every ask still waiting, and every later one, fails with a cancelled
 * [MediaServerHttpException], never cancelling its caller.
 *
 * [fetch] answers the items it is given; an item missing from its answer has no ids.
 */
internal class ExternalIdLookup(
    private val scope: CoroutineScope,
    private val cached: suspend (itemId: String) -> ExternalIds?,
    private val offline: () -> Boolean,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val fetch: suspend (itemIds: List<String>) -> Map<String, ExternalIds>,
) {
    private class Known(val ids: ExternalIds, val fetchedAt: ComparableTimeMark)

    private val lock = SynchronizedObject()
    private val known = HashMap<String, Known>()

    /** The fetch each item asked for waits on: queued, or in the running batch unless [forget] let it go. */
    private val waiting = HashMap<String, CompletableDeferred<ExternalIds>>()
    private val queued = LinkedHashSet<String>()
    private var running: List<Pair<String, CompletableDeferred<ExternalIds>>> = emptyList()
    private var fetching = false
    private var fetcher: Job? = null
    private var closed = false

    /** [itemId]'s ids; a failed read throws, and so does every ask of a closed client. */
    suspend fun get(itemId: String): ExternalIds {
        val hit = cached(itemId)
        if (isClosed()) throw closedFailure(CancellationException(CLOSED))
        if (hit != null) return hit
        if (offline()) return ExternalIds()
        return answers(listOf(itemId)).getValue(itemId).await()
    }

    /**
     * The ids of each of [itemIds] there is an answer for: an item whose cached row or fetch failed is left out, and a
     * closed client answers nothing.
     */
    suspend fun getAll(itemIds: Collection<String>): Map<String, ExternalIds> {
        val answers = HashMap<String, ExternalIds>(itemIds.size)
        val asked = ArrayList<String>()
        val offline = offline()
        var failures = 0
        var failure: Exception? = null
        for (id in itemIds) {
            if (id in answers) continue
            val hit = try {
                cached(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                failure = e
                continue
            }
            when {
                hit != null -> answers[id] = hit
                offline -> answers[id] = ExternalIds()
                else -> asked += id
            }
        }
        if (isClosed()) return emptyMap()
        for ((id, answer) in answers(asked)) {
            try {
                answers[id] = answer.await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failures++
                failure = e
            }
        }
        if (failure != null) Log.d(TAG, failure) { "No external ids for $failures of ${itemIds.size} items" }
        return answers
    }

    /** Drops [itemId]'s answer (it changed on the server): the next ask fetches it, even while a fetch of it runs. */
    fun forget(itemId: String) {
        synchronized(lock) {
            known.remove(itemId)
            if (itemId !in queued) waiting.remove(itemId)
        }
    }

    /** Ends the fetch running and every ask, now and later: the client closed. */
    fun close() {
        val job = synchronized(lock) {
            closed = true
            fetcher
        }
        job?.cancel()
        failWaiting(CancellationException(CLOSED))
    }

    /** Whether the client closed: [close], or the end of [scope]. */
    private fun isClosed(): Boolean = synchronized(lock) { closed } || !scope.isActive

    /** Each of [itemIds]' answer: known, or the fetch it waits on (queued now when none is). */
    private fun answers(itemIds: List<String>): Map<String, Deferred<ExternalIds>> {
        if (itemIds.isEmpty()) return emptyMap()
        val answers = HashMap<String, Deferred<ExternalIds>>(itemIds.size)
        val start = synchronized(lock) {
            if (closed || !scope.isActive) {
                val failure = closedFailure(CancellationException(CLOSED))
                return itemIds.associateWith { CompletableDeferred<ExternalIds>().apply { completeExceptionally(failure) } }
            }
            for (id in itemIds) {
                val hit = known[id]
                answers[id] = if (hit != null && hit.fetchedAt.elapsedNow() < PLAYBACK_METADATA_CACHE_FRESHNESS) {
                    CompletableDeferred(hit.ids)
                } else {
                    waiting.getOrPut(id) { CompletableDeferred<ExternalIds>().also { queued += id } }
                }
            }
            (!fetching && queued.isNotEmpty()).also { if (it) fetching = true }
        }
        if (start) {
            val job = scope.launch { fetchQueued() }
            job.invokeOnCompletion { cause -> if (cause != null) failWaiting(cause) }
            if (synchronized(lock) { fetcher = job; closed }) job.cancel()
        }
        return answers
    }

    private suspend fun fetchQueued() {
        while (true) {
            val batch = synchronized(lock) {
                val ids = queued.take(BATCH_SIZE)
                queued.removeAll(ids)
                if (ids.isEmpty()) fetching = false
                ids.map { it to waiting.getValue(it) }.also { running = it }
            }
            if (batch.isEmpty()) return
            val answer = try {
                fetch(batch.map { it.first })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(lock) {
                    for ((id, wait) in batch) if (waiting[id] === wait) waiting.remove(id)
                    running = emptyList()
                }
                for ((_, wait) in batch) wait.completeExceptionally(e)
                continue
            }
            val fetchedAt = timeSource.markNow()
            val settled = synchronized(lock) {
                known.values.removeAll { it.fetchedAt.elapsedNow() >= PLAYBACK_METADATA_CACHE_FRESHNESS }
                running = emptyList()
                batch.map { (id, wait) ->
                    val ids = answer[id] ?: ExternalIds()
                    // A [forget] while the fetch ran let this answer go: its askers get it, later asks fetch anew.
                    if (waiting[id] === wait) {
                        waiting.remove(id)
                        known[id] = Known(ids, fetchedAt)
                    }
                    wait to ids
                }
            }
            for ((wait, ids) in settled) wait.complete(ids)
        }
    }

    private fun failWaiting(cause: Throwable) {
        val failed = synchronized(lock) {
            (waiting.values + running.map { it.second }).also {
                waiting.clear()
                queued.clear()
                running = emptyList()
                fetching = false
            }
        }
        val failure = closedFailure(cause)
        for (wait in failed) wait.completeExceptionally(failure)
    }

    private fun closedFailure(cause: Throwable) = MediaServerHttpException(MediaServerHttpErrorType.CANCELLED, CLOSED, cause = cause)

    private companion object {
        const val TAG = "ExternalIdLookup"
        const val CLOSED = "The server's client closed"

        /** Keeps a fetch's URL short: a Plex rating key list or a Jellyfin id list of this many stays under 2 KB. */
        const val BATCH_SIZE = 50
    }
}
