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
    private class Watch(val cast: Cast, val itemId: String, first: CastState) {
        val state = MutableStateFlow<CastState?>(first)
    }

    /** A cast of this device: its server's client, the trackers of the profile that cast it and the videos marked. */
    private class Cast(val backend: MediaBackend, val marks: TrackerWatchMarks) {
        val marked = HashSet<String>()
    }

    /** This device's casts by their load: the one playing and any after it, which may never play. */
    private val casts = LinkedHashMap<String, Cast>()
    private var watch: Watch? = null

    /** A cast of [serverId] is on its way as [load], by the profile active now. */
    fun castBegins(serverId: ServerId, load: String) {
        casts[load] = Cast(client(serverId) ?: return, profileMarks() ?: return)
    }

    /** What the receiver plays now, this device's cast or another's; null when that isn't known any more. */
    fun onCast(state: CastState?) {
        val cast = state?.load?.let(casts::get)
        // A cast before this one plays no more.
        if (cast != null) while (casts.values.first() !== cast) casts.remove(casts.keys.first())
        val video = state?.takeIf { it.kind == CastMediaKind.VIDEO && it.serverId == cast?.backend?.serverId?.value }
        val itemId = video?.itemId
        val current = watch
        if (current != null && current.cast === cast && current.itemId == itemId) {
            current.state.value = video
            return
        }
        current?.state?.value = null
        watch = if (cast == null || video == null || itemId == null) null else Watch(cast, itemId, video).also { scope.launch { follow(it) } }
    }

    private suspend fun follow(watch: Watch) {
        try {
            val backend = watch.cast.backend
            val before = backend.fetchItem(watch.itemId) ?: return
            val rule = backend.watchedRule(watch.itemId)
            val watched = watch.state.first { it == null || rule.isWatched(it.positionMs, it.durationMs) }
            if (watched == null) {
                val after = backend.fetchItem(watch.itemId) ?: return
                if (!after.isWatched || before.isWatched && after.viewCount == before.viewCount) return
            }
            if (watch.cast.marked.add(watch.itemId)) watch.cast.marks.mark(before, backend, true)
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
