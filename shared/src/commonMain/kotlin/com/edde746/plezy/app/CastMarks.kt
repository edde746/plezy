package com.edde746.plezy.app

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.cast.CastState
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.cast.CastMediaKind
import com.edde746.plezy.servers.TrackerWatchMarks
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Marks the videos this device casts as watched on its trackers. The receiver reports a cast to its server alone: it has
 * no part in this device's tracker accounts. A video counts once the position the receiver tells passes what its server
 * calls watched; one that went out of sight before that (the phone slept through its end), when the server has it
 * watched since. Main thread.
 */
internal class CastMarks(
    private val scope: CoroutineScope,
    private val client: (ServerId) -> MediaBackend?,
    private val marks: TrackerWatchMarks,
) {
    /** The video playing on the receiver, by server and item, as last told; null once it is over. */
    private class Watch(val serverId: String, val itemId: String, first: CastState) {
        val state = MutableStateFlow<CastState?>(first)
    }

    private var watch: Watch? = null

    /** What this device's cast plays on the receiver now; null when that isn't known any more. */
    fun onCast(state: CastState?) {
        val video = state?.takeIf { it.kind == CastMediaKind.VIDEO }
        val serverId = video?.serverId
        val itemId = video?.itemId
        val current = watch
        if (current != null && current.serverId == serverId && current.itemId == itemId) {
            current.state.value = video
            return
        }
        current?.state?.value = null
        watch = if (serverId == null || itemId == null) null else Watch(serverId, itemId, video).also { scope.launch { follow(it) } }
    }

    private suspend fun follow(watch: Watch) {
        try {
            val backend = client(ServerId(watch.serverId)) ?: return
            val before = backend.fetchItem(watch.itemId) ?: return
            val rule = backend.watchedRule(watch.itemId)
            val watched = watch.state.first { it == null || rule.isWatched(it.positionMs, it.durationMs) }
            if (watched == null) {
                val after = backend.fetchItem(watch.itemId) ?: return
                if (!after.isWatched || before.isWatched && after.viewCount == before.viewCount) return
            }
            marks.mark(before, backend, true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Couldn't tell the trackers about a cast" }
        }
    }

    private companion object {
        const val TAG = "CastMarks"
    }
}
