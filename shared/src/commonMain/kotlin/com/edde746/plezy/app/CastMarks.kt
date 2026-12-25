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
 * watched since. Its marks reach the trackers of the profile that cast it, whichever is active by then. Main thread.
 */
internal class CastMarks(
    private val scope: CoroutineScope,
    private val client: (ServerId) -> MediaBackend?,
    private val profileMarks: () -> TrackerWatchMarks?,
) {
    /** The video playing on the receiver, by server and item, as last told; null once it is over. */
    private class Watch(val backend: MediaBackend, val itemId: String, val marks: TrackerWatchMarks, first: CastState) {
        val state = MutableStateFlow<CastState?>(first)
    }

    /** The cast server's client and the trackers of the profile that cast. */
    private var backend: MediaBackend? = null
    private var marks: TrackerWatchMarks? = null
    private var watch: Watch? = null

    /** A cast of [serverId] begins, by the profile active now. */
    fun castBegins(serverId: ServerId) {
        onCast(null)
        backend = client(serverId)
        marks = profileMarks()
    }

    /** What this device's cast plays on the receiver now; null when that isn't known any more. */
    fun onCast(state: CastState?) {
        val video = state?.takeIf { it.kind == CastMediaKind.VIDEO }
        val itemId = video?.itemId
        val current = watch
        if (current != null && current.itemId == itemId) {
            current.state.value = video
            return
        }
        current?.state?.value = null
        val backend = backend?.takeIf { it.serverId.value == video?.serverId }
        val marks = marks
        watch = if (backend == null || marks == null || itemId == null) null else Watch(backend, itemId, marks, video).also { scope.launch { follow(it) } }
    }

    private suspend fun follow(watch: Watch) {
        try {
            val backend = watch.backend
            val before = backend.fetchItem(watch.itemId) ?: return
            val rule = backend.watchedRule(watch.itemId)
            val watched = watch.state.first { it == null || rule.isWatched(it.positionMs, it.durationMs) }
            if (watched == null) {
                val after = backend.fetchItem(watch.itemId) ?: return
                if (!after.isWatched || before.isWatched && after.viewCount == before.viewCount) return
            }
            watch.marks.mark(before, backend, true)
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
