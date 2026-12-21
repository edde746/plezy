package com.edde746.plezy.backend

import com.edde746.plezy.model.ExternalIds
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.ComparableTimeMark
import kotlin.time.TimeSource
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * One media server's external ids ([MediaBackend.fetchExternalIds]) for the session. Ids fetched in the last
 * [PLAYBACK_METADATA_CACHE_FRESHNESS] answer at once; an item already being fetched shares that fetch. Every other item
 * asked goes out in one [fetch] in [scope] with the rest asked by the time it starts, at most [BATCH_SIZE] items a fetch;
 * items asked while it runs go out together in the next one. A fetch that fails fails the asks it carried and keeps
 * nothing, so those items are fetched again when next asked. Once [scope] ends (the client closed) every ask still
 * waiting fails with its cause.
 *
 * [fetch] answers the items it is given; an item missing from its answer has no ids.
 */
internal class ExternalIdLookup(
    private val scope: CoroutineScope,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val fetch: suspend (itemIds: List<String>) -> Map<String, ExternalIds>,
) {
    private class Known(val ids: ExternalIds, val fetchedAt: ComparableTimeMark)

    private val lock = SynchronizedObject()
    private val known = HashMap<String, Known>()
    private val waiting = HashMap<String, CompletableDeferred<ExternalIds>>()
    private val queued = LinkedHashSet<String>()
    private var fetching = false

    suspend fun get(itemId: String): ExternalIds = getAll(listOf(itemId)).getValue(itemId)

    suspend fun getAll(itemIds: Collection<String>): Map<String, ExternalIds> {
        val answers = HashMap<String, ExternalIds>(itemIds.size)
        val waits = HashMap<String, CompletableDeferred<ExternalIds>>()
        val start = synchronized(lock) {
            for (id in itemIds) {
                val hit = known[id]
                if (hit != null && hit.fetchedAt.elapsedNow() < PLAYBACK_METADATA_CACHE_FRESHNESS) {
                    answers[id] = hit.ids
                } else {
                    waits[id] = waiting.getOrPut(id) { CompletableDeferred<ExternalIds>().also { queued += id } }
                }
            }
            (!fetching && queued.isNotEmpty()).also { if (it) fetching = true }
        }
        if (start) scope.launch { fetchQueued() }.invokeOnCompletion { cause -> if (cause != null) failWaiting(cause) }
        for ((id, wait) in waits) answers[id] = wait.await()
        return answers
    }

    private suspend fun fetchQueued() {
        while (true) {
            val batch = synchronized(lock) {
                queued.take(BATCH_SIZE).also {
                    queued.removeAll(it)
                    if (it.isEmpty()) fetching = false
                }
            }
            if (batch.isEmpty()) return
            val answer = try {
                fetch(batch)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val failed = synchronized(lock) { batch.mapNotNull { waiting.remove(it) } }
                for (wait in failed) wait.completeExceptionally(e)
                continue
            }
            val fetchedAt = timeSource.markNow()
            val settled = synchronized(lock) {
                batch.mapNotNull { id ->
                    val ids = answer[id] ?: ExternalIds()
                    known[id] = Known(ids, fetchedAt)
                    waiting.remove(id)?.let { it to ids }
                }
            }
            for ((wait, ids) in settled) wait.complete(ids)
        }
    }

    private fun failWaiting(cause: Throwable) {
        val failed = synchronized(lock) {
            waiting.values.toList().also {
                waiting.clear()
                queued.clear()
                fetching = false
            }
        }
        for (wait in failed) wait.completeExceptionally(cause)
    }

    private companion object {
        /** Keeps a fetch's URL short: a Plex rating key list or a Jellyfin id list of this many stays under 2 KB. */
        const val BATCH_SIZE = 50
    }
}
