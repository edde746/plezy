package com.edde746.plezy.trackers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.data.tracker.AppliedTrackerWrite
import com.edde746.plezy.data.tracker.QueuedTrackerWrite
import com.edde746.plezy.data.tracker.TrackerWriteQueue
import com.edde746.plezy.data.tracker.TrackerWriteRequest
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.model.collectEpisodes
import com.edde746.plezy.servers.TrackerWatchMarks
import com.edde746.plezy.servers.childScope
import dev.edde746.trackers.EpisodeHistory
import dev.edde746.trackers.HistoryItem
import dev.edde746.trackers.RealtimeScrobble
import dev.edde746.trackers.ScrobbleState
import dev.edde746.trackers.SendResult
import dev.edde746.trackers.SeriesProgress
import dev.edde746.trackers.ServiceChannel
import dev.edde746.trackers.Tracker
import dev.edde746.trackers.TrackerContext
import dev.edde746.trackers.TrackerException
import dev.edde746.trackers.TrackerMediaKind
import dev.edde746.trackers.TrackerService
import dev.edde746.trackers.isTransientTrackerFailure
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import dev.edde746.trackers.ExternalIds as TrackerIds

/**
 * The only place tracker writes leave the app, for one profile. Every connected tracker the device's switches let
 * through ([TrackerGates]: the service's toggle, Trakt's watched sync, the library filter) gets each write, in parallel
 * across services and in order within one ([ServiceChannel]).
 *
 * - **Playback** ([observer]): start, pause, resume, a seek (a position jump of more than 5 s) and stop reach the
 *   [RealtimeScrobble] trackers (Trakt, Simkl, MDBList) pinned when the playback started, as live reports with the
 *   measured progress, within each service's [ScrobblePolicy] and a 1 s debounce of duplicate states. A pause or stop
 *   with no start behind it isn't sent. Once the media server's own rule counts the position as watched
 *   ([MediaBackend.watchedRule]) the other trackers mark it watched, once per playback, or at stop if it got
 *   there between two positions.
 * - **One watch, one write per service:** a realtime tracker whose start went out owns the watch; its stop and
 *   [RealtimeScrobble.reconcileWatchedAfterStop] record it, and the threshold mark leaves it out. If its stop didn't
 *   land, the watch falls back to a history write. An account reconnected mid-playback gets none of it.
 * - **Manual marks** ([watchMarks]) go out one at a time, in the order they were made: a movie or episode to every
 *   tracker (an unwatched episode only to [EpisodeHistory] ones, since a series counter can't lose one episode); a
 *   season's or show's episodes to [EpisodeHistory] trackers as [EpisodeHistory.writeHistory] batches of
 *   [HISTORY_BATCH] episodes, and one write per series entry to [SeriesProgress] ones (an unwatched container takes the
 *   entry back to before its first episode). A container marked watched is only its episodes that weren't watched yet: a
 *   history service would record the others as watched once more.
 * - **Retries:** a failed watched/unwatched write goes to the persisted [TrackerWriteQueue], coalesced per remote row,
 *   and is replayed by [replayQueuedWrites], a history tracker's rows batched as a season mark's are. A replay failing
 *   transiently (rate limit, 5xx, network, the secret store) keeps its attempts and defers that service for the rest
 *   of the burst; any other failure counts one of its [TrackerWriteQueue.MAX_ATTEMPTS] attempts, and a write that used
 *   them all is dropped. Live reports are never queued, only logged.
 * - **Rate limits:** a rate-limited service gets no request until the wait it asked for ends
 *   ([TrackerException.RateLimited.retryAfterSeconds]), or for [RATE_LIMIT_HOLD] when it didn't say: its live
 *   reports are skipped, its watched writes queued and its replays wait.
 * - **Isolation:** the player only posts events here; tracker work runs in this coordinator's own scope and every
 *   failure is logged, so no tracker error reaches playback or a mark's caller.
 *
 * Main-thread confined, like the stores. Built by [TrackerHub.coordinator].
 */
class TrackerCoordinator internal constructor(
    val profileId: String,
    private val accounts: TrackerAccounts,
    private val gates: TrackerGates,
    private val resolvers: TrackerIdResolverFactory,
    private val queue: TrackerWriteQueue,
    private val clock: Clock,
    private val timeSource: TimeSource.WithComparableMarks,
    parentScope: CoroutineScope,
) {
    private val scope = parentScope.childScope()
    private val events = Channel<Event>(Channel.UNLIMITED)
    private val pendingMarks = Channel<WatchedMark>(Channel.UNLIMITED)
    private val loaded = CompletableDeferred<Unit>()
    private var bound: List<BoundTracker> = emptyList()
    private val channels = mutableMapOf<TrackerService, ServiceChannel>()
    private var playback: Playback? = null

    /** The observer whose playback started last ([observer]); every other observer's events are dropped. */
    private var source: TrackedPlayback? = null
    private var replay: Job? = null

    /** The services whose queued writes a replay is still to take. */
    private val toReplay = mutableSetOf<TrackerService>()

    /** The services a replay under way asks nothing more of: one just failed there. A rate limit's wait ending lifts it. */
    private val deferred = mutableSetOf<TrackerService>()
    private var imported = false

    /** Moves on with [cancelInFlight]: work begun before it (a container mark, a replay) stops. */
    private var generation = 0

    /** The resolver of the backend the last playback came from, and that backend ([resolverFor]). */
    private var resolver: TrackerIdResolver? = null
    private var resolverBackend: MediaBackend? = null

    /** Whether the playback being resolved wants anime ids: a tracker that needs them may write for its library. */
    private var playbackWantsAnimeIds = false

    /** Per service, the wait its last rate limit asked for, until it is over ([held]). */
    private val holds = mutableMapOf<TrackerService, Hold>()

    /**
     * Per service, the replay waiting for its [holds] to end; once it ran it stays, so a service that keeps limiting is
     * asked again only once on its own, until it answers or something else asks for a replay.
     */
    private val resumes = mutableMapOf<TrackerService, Job>()

    /** Per service, what its channel was given last. */
    private val lastSends = mutableMapOf<TrackerService, Deferred<Boolean>>()

    /** The watched and unwatched writes given to the channels that haven't gone out or been queued yet. */
    private val unsent = LinkedHashSet<UnsentWrite>()

    /** Failed writes the queue couldn't keep (a full disk), queued again at the next replay; [UNSAVED_LIMIT] at most. */
    private val unsaved = ArrayDeque<UnsavedWrite>()

    /**
     * A new observer for one producer of playbacks (the player, a player app's hand-off): the coordinator follows one
     * playback at a time, the one whose observer started last, and drops the events of every other observer. A start
     * closes the playback still open with a stop at its last position. Observers only post events, so they can't fail
     * or block playback.
     */
    fun observer(): TrackedPlayback = object : TrackedPlayback {
        override fun onVideoStarted(item: MediaItem, backend: MediaBackend, at: TrackedPosition, playing: Boolean, live: Boolean) {
            events.trySend(Event.Started(this, item, backend, at, playing, live))
        }

        override fun onPlayingChanged(playing: Boolean, at: TrackedPosition) {
            events.trySend(Event.PlayingChanged(this, playing, at))
        }

        override fun onPosition(at: TrackedPosition) {
            events.trySend(Event.Position(this, at))
        }

        override fun onVideoStopped(at: TrackedPosition) {
            events.trySend(Event.Stopped(this, at))
        }
    }

    /**
     * The user's manual marks (and offline replays, a player app's completion), after the media
     * server recorded them: a movie, an episode, a season or a show. Returns at once; never throws.
     */
    val watchMarks: TrackerWatchMarks = object : TrackerWatchMarks {
        override suspend fun mark(item: MediaItem, client: MediaBackend, watched: Boolean) {
            pendingMarks.trySend(WatchedMark(item, client, watched))
        }

        override suspend fun prepare(item: MediaItem, client: MediaBackend, watched: Boolean): suspend () -> Unit {
            val episodes = if (watched) unwatchedEpisodes(item, client) else null
            return { pendingMarks.trySend(WatchedMark(item, client, watched, episodes)) }
        }
    }

    /**
     * Changes made on another device, seen on the media server as downloads sync: as [watchMarks], but only to
     * [SeriesProgress] trackers. An [EpisodeHistory] one has the play from that device, dated then; another here would be
     * a second play, dated now, and an unmark would remove them all.
     */
    val serverChanges: TrackerWatchMarks = TrackerWatchMarks { item, backend, watched ->
        pendingMarks.trySend(WatchedMark(item, backend, watched, onServer = true))
    }

    init {
        scope.launch {
            var previous: List<BoundTracker>? = null
            accounts.bound(profileId).collect { list ->
                bound = list
                loaded.complete(Unit)
                // A sign-in new since the first look (a connection, a reconnect, a session readable again) replays its
                // service's queued writes; the first look's are replayed as the coordinator starts.
                val added = previous?.let { before -> list.filter { b -> before.none { it.tracker === b.tracker } }.map { it.service } }
                previous = list
                if (!added.isNullOrEmpty()) replayQueued(added)
            }
        }
        scope.launch {
            loaded.await()
            for (event in events) {
                try {
                    handle(event)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "playback event failed" }
                }
            }
        }
        scope.launch {
            loaded.await()
            // One at a time: a mark may wait for the mapping datasets before it reaches the services' channels, and a
            // later one (an undo) must not get there first.
            for (mark in pendingMarks) {
                try {
                    applyMark(mark)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.d(TAG, e) { "manual ${if (mark.watched) "watched" else "unwatched"} mark of ${mark.item.id} failed" }
                }
            }
        }
        // The profile is bound: replay what an earlier run (or release) left queued.
        replayQueuedWrites()
    }

    /**
     * Replays the profile's queued writes, as the coordinator does itself for one service once it answers again or its
     * rate limit's wait is over. Safe to call any time: a call while a replay runs makes it run once more; rows of a
     * service that isn't connected, or that its switches keep from writing, wait untouched. Never throws.
     */
    fun replayQueuedWrites() {
        resumes.values.removeAll { !it.isActive }
        replayQueued(TrackerService.entries)
    }

    private fun replayQueued(services: List<TrackerService>) {
        toReplay += services
        if (replay?.isActive == true) return
        replay = scope.launch {
            loaded.await()
            importEarlierRelease()
            // Spans the whole burst: a service that just asked for quiet isn't asked again by the re-run.
            deferred.clear()
            while (toReplay.isNotEmpty()) {
                val services = toReplay.toSet()
                toReplay.clear()
                try {
                    replayOnce(services)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "write queue replay failed" }
                }
            }
        }
    }

    /**
     * The profile is no longer the active one: drops the open playback (nothing more is reported for it) and the
     * reports still waiting, the resolver and its backend, and stops a container mark or replay under way. Writes
     * already on the wire finish.
     */
    fun cancelInFlight() {
        generation++
        events.trySend(Event.Cancel)
    }

    /**
     * Ends the open playback with its stop, and returns once every service's channel sent what it holds (the app is
     * shutting down, so without the wait after the last one).
     */
    internal suspend fun stopPlayback() {
        val done = CompletableDeferred<Unit>()
        events.trySend(Event.Settle(done))
        done.await()
    }

    /** Queues the watched and unwatched writes still on their way and still wanted, for the next launch. */
    internal suspend fun keepUnsent() {
        for (write in unsent.toList()) {
            if (write.recorded()) continue
            val items = write.items.filter { canWrite(write.b, it.libraryGlobalKey) }
            if (items.isNotEmpty()) retryLater(write.b.tracker, write.b, items, write.watched)
        }
    }

    internal fun close() = scope.cancel()

    // Playback

    private sealed interface Event {
        class Started(
            val source: TrackedPlayback,
            val item: MediaItem,
            val backend: MediaBackend,
            val at: TrackedPosition,
            val playing: Boolean,
            val live: Boolean,
        ) : Event
        class PlayingChanged(val source: TrackedPlayback, val playing: Boolean, val at: TrackedPosition) : Event
        class Position(val source: TrackedPlayback, val at: TrackedPosition) : Event
        class Stopped(val source: TrackedPlayback, val at: TrackedPosition) : Event
        object Cancel : Event
        class Settle(val done: CompletableDeferred<Unit>) : Event
    }

    private suspend fun handle(event: Event) {
        when (event) {
            is Event.Started -> {
                source = event.source
                playback?.let { close(it) }
                if (!event.live) start(event.item, event.backend, event.at, event.playing)
            }
            is Event.PlayingChanged -> current(event.source)?.let { p ->
                p.move(event.at)
                p.playing = event.playing
                report(p, if (event.playing) ScrobbleState.START else ScrobbleState.PAUSE)
            }
            is Event.Position -> current(event.source)?.let { p -> moved(p, event.at) }
            is Event.Stopped -> current(event.source)?.let { p ->
                p.move(event.at)
                close(p)
            }
            Event.Cancel -> {
                playback = null
                source = null
                channels.values.forEach { it.clear() }
                unsent.clear()
                resumes.values.forEach { it.cancel() }
                resumes.clear()
                resolver?.clearCache()
                resolver = null
                resolverBackend = null
            }
            is Event.Settle -> {
                playback?.let { close(it) }
                lastSends.values.toList().awaitAll()
                event.done.complete(Unit)
            }
        }
    }

    /** The open playback, when [from] is the observer that started it. */
    private fun current(from: TrackedPlayback): Playback? {
        if (from !== source) {
            Log.d(TAG) { "dropped an event of a playback a newer one replaced" }
            return null
        }
        return playback
    }

    /**
     * Opens the playback of [item] (a movie or episode; anything else isn't tracked) when some tracker may report it
     * or record its watch; its start is reported once it plays ([playing] now, else its first resume).
     */
    private suspend fun start(item: MediaItem, backend: MediaBackend, at: TrackedPosition, playing: Boolean) {
        val kind = kindOf(item) ?: return
        val library = item.libraryGlobalKey
        val trackers = bound
        // Trakt can take a watch without reports: its scrobble and watched-sync toggles are separate.
        if (trackers.none { canWrite(it, library) || canReport(it, library) }) return
        playbackWantsAnimeIds = trackers.any { it.tracker.needsAnimeIds && canWrite(it, library) }
        val own = if (kind == TrackerMediaKind.EPISODE) ownIds(item, resolverFor(backend)) else null
        val tracked = tracked(item, resolverFor(backend), kind, includeCurrentEpisode = true, own = own) ?: return
        // The playback belongs to the accounts connected when it began; a reconnect mid-playback doesn't inherit it.
        // An episode the service's reports can't name (no numbers, or only ids it doesn't take) isn't reported: its
        // watch goes out as a history write.
        val targets = trackers.mapNotNull { b ->
            val tracker = b.tracker as? RealtimeScrobble ?: return@mapNotNull null
            if (canReport(b, library) && tracked.context.reportable(b.service)) PlaybackTarget(b, tracker) else null
        }
        val further = if (kind == TrackerMediaKind.EPISODE) {
            episodesIn(item).drop(1).mapNotNull { tracked(it, resolverFor(backend), kind, includeCurrentEpisode = false, readProgress = false) }
        } else {
            emptyList()
        }
        val p = Playback(tracked, further, backend.watchedRule(item.id), targets)
        p.move(at)
        p.playing = playing
        playback = p
        if (playing) report(p, ScrobbleState.START)
    }

    private suspend fun moved(p: Playback, at: TrackedPosition) {
        val jumped = abs(at.positionMillis - p.positionMillis) > SEEK_JUMP_MILLIS
        p.move(at)
        // A seek is a checkpoint, not a transition; services without one opt out through their policy.
        if (jumped) report(p, ScrobbleState.SEEK)
        // A service that ignores the first percent ([ScrobblePolicy.startPercent]) hears the start once playback passes it.
        if (p.playing && p.targets.any { !it.sessionStarted }) report(p, ScrobbleState.START, unstartedOnly = true)
        if (!p.crossed && p.reachedThreshold) {
            p.crossed = true
            dispatchWatch(thresholdTrackers(p), p)
        }
    }

    /** Ends [p], the open playback, at its last position: its stop, and the watch it recorded. */
    private suspend fun close(p: Playback) {
        playback = null
        val watched = p.crossed || p.reachedThreshold
        // Decided once, so the two ways of recording a watch stay exclusive.
        val owners = p.targets.filter { it.sessionStarted }
        if (!p.crossed && p.reachedThreshold) dispatchWatch(thresholdTrackers(p), p)
        // Measured, never inflated: the progress is the service's resume point. A session that started is closed even
        // at 0 %, or the service shows it playing for its runtime.
        report(p, ScrobbleState.STOP)
        if (!watched) return
        val percent = p.percent
        for (owner in owners) {
            // Behind the stop in the service's channel, so it knows whether the stop landed.
            val b = current(owner.tracker) ?: continue
            val recordsFrom = stopRecordsFrom(owner.service, p.watchedPercent)
            submitWrite(b, listOf(p.item), watched = true, recorded = { owner.stopConfirmed && percent >= recordsFrom }) {
                val current = current(owner.tracker)
                if (current == null) {
                    Log.d(TAG) { "${owner.service.id}: watched reconciliation skipped, account rebound" }
                    return@submitWrite SendResult.NOT_SENT
                }
                if (!canWrite(current, p.item.libraryGlobalKey)) return@submitWrite SendResult.NOT_SENT
                if (owner.stopConfirmed) {
                    reconcile(current, owner.tracker, p.item, percent, p.watchedPercent)
                } else {
                    // The stop never landed, so the service's own completion rule never ran: a history write instead.
                    applyWrite(owner.tracker, listOf(p.item), watched = true)
                }
            }
            // A report names one episode: the file's others are only known from here.
            dispatchFurther(listOf(b), p)
        }
    }

    /** Queues the watch of everything [p]'s file holds on each of [trackers]. */
    private suspend fun dispatchWatch(trackers: List<BoundTracker>, p: Playback) {
        dispatch(trackers, p.item, watched = true)
        dispatchFurther(trackers, p)
    }

    /** Queues the watch of the episodes after the first of [p]'s file: history only, a series counter has the show's own count. */
    private suspend fun dispatchFurther(trackers: List<BoundTracker>, p: Playback) {
        for (episode in p.further) dispatch(trackers.filter { it.tracker is EpisodeHistory }, episode, watched = true)
    }

    /** Trackers that don't own the watch of [p]: everyone whose playback start didn't go out. */
    private fun thresholdTrackers(p: Playback): List<BoundTracker> =
        bound.filter { b -> p.targets.none { it.sessionStarted && it.tracker === b.tracker } }

    /** Queues [state] for the playback's targets that take it now; with [unstartedOnly], those whose start hasn't gone. */
    private suspend fun report(p: Playback, state: ScrobbleState, unstartedOnly: Boolean = false) {
        val now = timeSource.markNow()
        val percent = p.percent
        for (target in p.targets) {
            // Still the same sign-in: the user can sign out or reconnect mid-playback.
            val current = current(target.tracker)
            if (current == null) {
                Log.d(TAG) { "${target.service.id}: skipped scrobble ${state.name.lowercase()}, account rebound" }
                continue
            }
            // Still enabled for this library: the user can turn the tracker off mid-playback.
            if (!canReport(current, p.item.libraryGlobalKey)) continue
            if (unstartedOnly && target.sessionStarted) continue
            if (!target.accepts(state, now, percent)) continue
            target.record(state, now)
            submit(target.service, state, target.tracker.writeSpacing) {
                if (current(target.tracker) == null) {
                    Log.d(TAG) { "${target.service.id}: skipped scrobble ${state.name.lowercase()}, account rebound" }
                    return@submit SendResult.NOT_SENT
                }
                if (held(target.service)) return@submit SendResult.NOT_SENT
                try {
                    target.tracker.scrobble(p.item.context, state, percent, p.watchedPercent)
                    if (state == ScrobbleState.STOP) target.stopConfirmed = true
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // Live reports are never queued.
                    failed(target.service, "scrobble ${state.name.lowercase()}", e)
                }
                SendResult.SENT
            }
        }
    }

    /** What went out, as [ServiceChannel.submit] asks; a stop's watch the service didn't take is queued. */
    private suspend fun reconcile(b: BoundTracker, tracker: RealtimeScrobble, item: TrackedItem, percent: Double, watchedPercent: Int): SendResult {
        if (held(b.service)) {
            retryLater(tracker, b, listOf(item), watched = true)
            return SendResult.NOT_SENT
        }
        try {
            tracker.reconcileWatchedAfterStop(item.context, percent, watchedPercent)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(b.service, "watched after stop", e)
            retryLater(tracker, b, listOf(item), watched = true)
        }
        return SendResult.SENT
    }

    // Manual marks

    /**
     * The episodes of the season or show [item] not watched yet, one being watched again left out; `null` for anything
     * else, or when no tracker or answer is there.
     */
    private suspend fun unwatchedEpisodes(item: MediaItem, backend: MediaBackend): List<MediaItem>? {
        if (item.kind != MediaKind.SEASON && item.kind != MediaKind.SHOW) return null
        return try {
            loaded.await()
            if (bound.none { canWrite(it, item.libraryGlobalKey) }) null else episodes(item, backend).filterNot { it.isWatched }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "the unwatched episodes of ${item.id} didn't load, history services get none" }
            null
        }
    }

    private suspend fun episodes(item: MediaItem, backend: MediaBackend): List<MediaItem> =
        collectEpisodes(backend, item.id, unwatchedOnly = false, SpecialsOrdering.RESPECT_SERVER, fallback = item)

    private suspend fun applyMark(mark: WatchedMark) {
        val item = mark.item
        if (item.kind !in MARKABLE) return
        val library = item.libraryGlobalKey
        val trackers = if (mark.onServer) bound.filter { it.tracker is SeriesProgress } else bound
        if (trackers.none { canWrite(it, library) }) return
        val wantsAnimeIds = trackers.any { it.tracker.needsAnimeIds && canWrite(it, library) }
        // A resolver of its own: the server's watched counts just changed with this mark.
        val resolver = resolvers.create(mark.backend) { wantsAnimeIds }
        val started = generation
        when (item.kind) {
            MediaKind.MOVIE -> single(trackers, item, resolver, TrackerMediaKind.MOVIE, mark.watched)
            MediaKind.EPISODE -> {
                val (first, further) = episodesIn(item).let { it.first() to it.drop(1) }
                // A change seen on the server goes to series counters only: no history tracker needs the episode's own ids.
                single(trackers, first, resolver, TrackerMediaKind.EPISODE, mark.watched, own = if (mark.onServer) null else ownIds(first, resolver))
                val history = trackers.filter { it.tracker is EpisodeHistory }
                for (episode in further) {
                    val tracked = tracked(episode, resolver, TrackerMediaKind.EPISODE, includeCurrentEpisode = false, readProgress = false) ?: continue
                    dispatch(history, tracked, mark.watched)
                }
            }
            else -> {
                val episodes = mark.episodes ?: episodes(item, mark.backend)
                if (generation != started) return
                Log.d(TAG) { "manual ${item.kind.name.lowercase()} ${item.id} expanded to ${episodes.size} episodes" }
                container(mark, episodes, resolver, started)
            }
        }
    }

    private suspend fun single(
        trackers: List<BoundTracker>,
        item: MediaItem,
        resolver: TrackerIdResolver,
        kind: TrackerMediaKind,
        watched: Boolean,
        own: ExternalIds? = null,
    ) {
        // The server's rollup already counts this episode.
        val resolved = tracked(item, resolver, kind, includeCurrentEpisode = false, readProgress = watched, own = own) ?: return
        // A series counter can't lose one episode: only a season or show unmark takes it back.
        dispatch(if (watched || resolved.context.isMovie) trackers else trackers.filter { it.tracker is EpisodeHistory }, resolved, watched)
    }

    /**
     * The [episodes] of [mark]'s season or show: [HISTORY_BATCH] episodes a request for history trackers, unless it isn't
     * known which of them were watched before, then one write per series entry for progress ones (watched: the progress
     * the server's watched state gives the entry, else as far as these episodes go; unwatched: back to before the first
     * of them, which for a whole show is nothing; a season whose place on the entry can't be told leaves it alone).
     */
    private suspend fun container(mark: WatchedMark, files: List<MediaItem>, resolver: TrackerIdResolver, started: Int) {
        val watched = mark.watched
        val writesHistory = !(watched && mark.episodes == null)
        // A file's later episodes share its item, whose own ids are its first episode's.
        val own = if (writesHistory) resolver.episodeIds(files.filter { historyWriter(it.libraryGlobalKey) }) else emptyMap()
        if (generation != started) return
        val episodes = files.flatMap { file -> episodesIn(file).mapIndexed { index, episode -> episode to own[file.id].takeIf { index == 0 } } }
        val items = mutableListOf<TrackedItem>()
        val entries = LinkedHashMap<String, SeriesGroup>()
        for ((episode, ids) in episodes) {
            val tracked = tracked(episode, resolver, TrackerMediaKind.EPISODE, includeCurrentEpisode = false, readProgress = false, own = ids)
            if (generation != started) return
            if (tracked == null) continue
            items += tracked
            if (!tracked.context.numbered) continue
            val key = seriesGroupKey(tracked) ?: continue
            entries.getOrPut(key) { SeriesGroup(tracked) }.episodes += episode
        }
        Log.d(TAG) { "manual container resolved ${items.size}/${episodes.size} episodes, ${entries.size} series entries" }
        for (b in bound) {
            if (b.tracker !is EpisodeHistory || !writesHistory) continue
            val admitted = items.filter { canWrite(b, it.libraryGlobalKey) }
            for (batch in admitted.chunked(HISTORY_BATCH)) {
                submitWrite(b, batch, watched) {
                    if (generation != started) return@submitWrite SendResult.NOT_SENT
                    applyWrite(b.tracker, batch, watched)
                }
            }
        }
        val progress = bound.filter { it.tracker is SeriesProgress }
        for (group in entries.values) {
            val at = try {
                resolver.animeProgress(group.episodes, watched)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "anime progress of ${group.base.context.logName} not read" }
                null
            }
            if (generation != started) return
            val known = at ?: if (watched) group.end else if (mark.item.kind == MediaKind.SHOW) 1 else continue
            dispatch(progress, group.item(known, watched), watched)
        }
    }

    /** The series entries [item] would touch, as one key, so one entry gets one write; `null` when none maps. */
    private suspend fun seriesGroupKey(item: TrackedItem): String? {
        val parts = mutableListOf<String>()
        for (b in bound) {
            val tracker = b.tracker as? SeriesProgress ?: continue
            if (!canWrite(b, item.libraryGlobalKey)) continue
            tracker.seriesEntryId(item.context)?.let { parts += "${b.service.id}=$it" }
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString("|")
    }

    // Writes

    /** Queues a watched/unwatched write of [item] on each of [trackers] that may write it. */
    private suspend fun dispatch(trackers: List<BoundTracker>, item: TrackedItem, watched: Boolean) {
        for (b in trackers) {
            if (!canWrite(b, item.libraryGlobalKey)) continue
            // A series counter needs the episode's number on its entry.
            if (b.tracker is SeriesProgress && !item.context.numbered) continue
            submitWrite(b, listOf(item), watched) { applyWrite(b.tracker, listOf(item), watched) }
        }
    }

    /**
     * Gives [send], the [watched] write of [items] under the sign-in [b], to its service's channel ([unsent] until it
     * ran). [recorded]: whether the service has it by now without the write.
     */
    private fun submitWrite(b: BoundTracker, items: List<TrackedItem>, watched: Boolean, recorded: () -> Boolean = { false }, send: suspend () -> SendResult) {
        val write = UnsentWrite(b, items, watched, recorded)
        unsent += write
        submit(b.service, null, b.tracker.writeSpacing) { send().also { unsent -= write } }
    }

    /**
     * One watched/unwatched write of [items], run in its service's channel: several only for a history tracker,
     * as one request. A success drops queued writes it covers, except those of items the service answered it doesn't
     * know; a failure, or a service waiting out a rate limit, queues them for a retry, unless the account was signed
     * out or reconnected meanwhile.
     */
    private suspend fun applyWrite(tracker: Tracker, items: List<TrackedItem>, watched: Boolean): SendResult {
        val b = current(tracker) ?: return SendResult.NOT_SENT
        if (items.isEmpty()) return SendResult.NOT_SENT
        val what = if (watched) "mark watched" else "mark unwatched"
        if (held(b.service)) {
            Log.i(TAG) { "${b.service.id}: $what not sent, the service asked to wait" }
            retryLater(tracker, b, items, watched)
            return SendResult.NOT_SENT
        }
        val rejected = try {
            write(tracker, items.map { HistoryItem(it.context) }, watched).mapTo(HashSet()) { it.context }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failed(b.service, what, e)
            retryLater(tracker, b, items, watched)
            return SendResult.SENT
        }
        answered(b.service)
        val applied = items.map { it.context }.filter { it !in rejected }.mapNotNull { context ->
            coalesceKey(tracker, context)?.let {
                it to if (watched) AppliedTrackerWrite(progress = progressClaim(tracker, context)) else AppliedTrackerWrite(removedFrom = context.animeEpisode)
            }
        }.toMap()
        try {
            queue.invalidate(profileId, b.service, applied)
            // The service answers again: what an outage left queued goes out now. A row it refused has its attempts.
            if (queue.pending(profileId).any { it.service == b.service && it.attempts == 0 }) replayQueued(listOf(b.service))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The write landed; a failed cleanup must not look like a failed write.
            Log.w(TAG, e) { "${b.service.id}: write queue cleanup failed" }
        }
        return SendResult.SENT
    }

    /**
     * [items] to [tracker]: several only to a history tracker, which takes them in one request. Returns the items the
     * service answered it doesn't know. Unwatching takes a series counter back to before [TrackerContext.animeEpisode].
     * An item's [HistoryItem.watchedAt] is when the user made the mark, for a replayed unwatch too.
     */
    private suspend fun write(tracker: Tracker, items: List<HistoryItem>, watched: Boolean): List<HistoryItem> {
        if (tracker is EpisodeHistory) return tracker.writeHistory(items, watched)
        val item = items.single()
        if (watched) tracker.markWatched(item.context, item.watchedAt) else tracker.markUnwatched(item.context, item.watchedAt)
        return emptyList()
    }

    /**
     * Queues the writes of [items] that name a remote row for a retry under the sign-in [b], filed as watched now.
     * Dropped when that sign-in ended meanwhile: its queue went with it, and the rows would otherwise replay through the
     * account that replaced it. A queue that can't keep them (a full disk) leaves them for the next replay, in memory.
     */
    private suspend fun retryLater(tracker: Tracker, b: BoundTracker, items: List<TrackedItem>, watched: Boolean) {
        val writes = items.mapNotNull { item ->
            val key = coalesceKey(tracker, item.context) ?: return@mapNotNull null
            TrackerWriteRequest(key, item, watched, if (watched) progressClaim(tracker, item.context) else null)
        }
        if (writes.isEmpty()) {
            Log.d(TAG) { "${b.service.id}: failed write has no row to retry" }
            return
        }
        if (current(tracker) == null) {
            Log.d(TAG) { "${b.service.id}: failed write dropped, account rebound mid-write" }
            return
        }
        val write = UnsavedWrite(b.service, b.account.connectedAt, writes, clock.now().toEpochMilliseconds())
        val queued = try {
            enqueue(write)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "${b.service.id}: ${writes.size} failed write(s) not persisted, kept in memory" }
            unsaved.addLast(write)
            while (unsaved.sumOf { it.writes.size } > UNSAVED_LIMIT) {
                val dropped = unsaved.removeFirst()
                Log.w(TAG) { "${dropped.service.id}: unsaved write buffer full, ${dropped.writes.size} write(s) dropped" }
            }
            return
        }
        Log.d(TAG) { "${b.service.id}: queued $queued of ${writes.size} row(s) for retry" }
    }

    private suspend fun enqueue(write: UnsavedWrite): Int =
        queue.enqueue(profileId, write.service, write.connectedAt, write.writes, write.watchedAt)

    /** Queues again the writes an earlier failure couldn't persist; what still can't be kept waits for the next try. */
    private suspend fun restoreUnsaved() {
        while (unsaved.isNotEmpty()) {
            val write = unsaved.first()
            try {
                enqueue(write)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "unsaved writes still can't be persisted" }
                return
            }
            unsaved.removeFirst()
        }
    }

    private suspend fun importEarlierRelease() {
        if (imported) return
        try {
            queue.importEarlierRelease(profileId)
            imported = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "importing an earlier release's queued tracker writes failed, trying again at the next replay" }
        }
    }

    private suspend fun replayOnce(services: Set<TrackerService>) {
        restoreUnsaved()
        val started = generation
        val (exhausted, live) = queue.pending(profileId).filter { it.service in services }.partition { it.attempts >= TrackerWriteQueue.MAX_ATTEMPTS }
        for (row in exhausted) Log.w(TAG) { "${row.service.id}: queued write ${row.item.context.logName} dropped after ${row.attempts} attempts" }
        queue.complete(exhausted.map { it.id })
        val sends = mutableListOf<Deferred<Boolean>>()
        val trackers = bound
        for (unit in replayUnits(live) { service -> trackers.firstOrNull { it.service == service }?.tracker is EpisodeHistory }) {
            // A service with no connection keeps its rows for later.
            val b = trackers.firstOrNull { it.service == unit.first().service } ?: continue
            sends += submit(b.service, null, b.tracker.writeSpacing) { replayUnit(b.tracker, unit, started) }
        }
        sends.awaitAll()
    }

    /**
     * Replays [rows], one service's rows in one direction, as one write; whether a request went out. Rows are left as
     * they are when the profile is no longer active, the account went, the service is deferred or waits out a rate
     * limit, or its switch is off; a row the library filter leaves out is dropped as done. A transient failure keeps
     * their attempts and defers the service for the rest of the burst; any other counts an attempt each. A row whose
     * item the service answers it doesn't know is dropped as done: no retry can succeed.
     */
    private suspend fun replayUnit(tracker: Tracker, rows: List<QueuedTrackerWrite>, started: Int): SendResult {
        val service = tracker.service
        val b = current(tracker)
        if (generation != started || service in deferred || held(service) || b == null) return SendResult.NOT_SENT
        if (!gates.writesWatched(service)) return SendResult.NOT_SENT
        val watched = rows.first().watched
        check(rows.all { it.service == service && it.watched == watched }) { "a replay unit mixes services or directions" }
        val (allowed, filtered) = rows.partition { gates.allowsLibrary(service, it.item.libraryGlobalKey) }
        if (filtered.isNotEmpty()) {
            Log.d(TAG) { "${service.id}: ${filtered.size} queued write(s) dropped, library filtered out" }
            queue.complete(filtered.map { it.id })
        }
        // A newer write for a row replaced or covered it while this waited its turn.
        val replaying = allowed.filter { queue.isQueued(it.id) }
        if (replaying.isEmpty()) return SendResult.NOT_SENT
        val rejected = try {
            write(tracker, replaying.map { HistoryItem(it.item.context, Instant.fromEpochMilliseconds(it.watchedAt)) }, watched)
                .mapTo(HashSet()) { it.context }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!accounts.isCurrent(profileId, b.account)) {
                // The sign-in ended meanwhile (reconnected or signed out): the rows wait for the next one, or went with it.
                Log.d(TAG) { "${service.id}: queued write not sent, account rebound" }
                return SendResult.NOT_SENT
            }
            if (isTransientTrackerFailure(e)) {
                // Not an answer about the write: keep its attempts, and stop asking this service for this burst.
                deferred += service
                failed(service, "queued write deferred", e)
            } else {
                queue.recordFailure(replaying.map { it.id })
                failed(service, "queued write, will retry", e)
            }
            return SendResult.SENT
        }
        answered(service)
        queue.complete(replaying.map { it.id })
        val unknown = replaying.count { it.item.context in rejected }
        if (unknown > 0) Log.w(TAG) { "${service.id}: $unknown queued write(s) dropped, the service doesn't know the item" }
        Log.d(TAG) { "${service.id}: replayed ${replaying.size - unknown} queued write(s)" }
        return SendResult.SENT
    }

    // Ids

    /** A movie, or an episode; `null` for anything else. */
    private fun kindOf(item: MediaItem): TrackerMediaKind? = when (item.kind) {
        MediaKind.MOVIE -> TrackerMediaKind.MOVIE
        MediaKind.EPISODE -> TrackerMediaKind.EPISODE
        else -> null
    }

    /**
     * [backend]'s resolver for playback, kept across episodes: one per backend instance, so a reconnect's new client
     * (under the same server id) gets a new one.
     */
    private fun resolverFor(backend: MediaBackend): TrackerIdResolver {
        resolverBackend?.takeIf { it === backend }?.let { return resolver!! }
        resolver?.clearCache()
        // Anime ids may download the mapping datasets: only looked up when an anime tracker may write.
        return resolvers.create(backend) { playbackWantsAnimeIds }.also {
            resolverBackend = backend
            resolver = it
        }
    }

    /**
     * The own ids of [episode], the first of its file, when a history tracker may write it: the services name an episode
     * by them where their numbering of the show differs from the server's.
     */
    private suspend fun ownIds(episode: MediaItem, resolver: TrackerIdResolver): ExternalIds? =
        if (historyWriter(episode.libraryGlobalKey)) resolver.episodeIds(listOf(episode))[episode.id] else null

    /** Whether a history tracker takes watched writes about an item of [library] now. */
    private suspend fun historyWriter(library: String?): Boolean = bound.any { it.tracker is EpisodeHistory && canWrite(it, library) }

    /** [item], or each episode of a file that holds several ([MediaItem.indexEnd]). */
    private fun episodesIn(item: MediaItem): List<MediaItem> {
        val first = item.index ?: return listOf(item)
        val last = item.indexEnd ?: return listOf(item)
        return if (last <= first) listOf(item) else (first..last).map { item.copy(index = it, indexEnd = null) }
    }

    /**
     * [item] as the trackers get it, with an episode's [own] ids, or `null` when it has no ids a tracker takes or its
     * lookup failed without own ids (logged, never thrown): an episode without its numbers is skipped unless it has its
     * own ids.
     */
    private suspend fun tracked(
        item: MediaItem,
        resolver: TrackerIdResolver,
        kind: TrackerMediaKind,
        includeCurrentEpisode: Boolean,
        readProgress: Boolean = true,
        own: ExternalIds? = null,
    ): TrackedItem? {
        val resolved = try {
            if (kind == TrackerMediaKind.MOVIE) resolver.resolveForMovie(item) else resolver.resolveForEpisode(item, includeCurrentEpisode, readProgress)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (e is MediaServerHttpException && e.isCancellation) {
                Log.d(TAG) { "id resolution cancelled for ${item.id}" }
                return null
            }
            // An episode's own ids, looked up already, still name it.
            Log.w(TAG, e) { "id resolution failed for ${item.id}${if (own == null) ", not tracked" else ", tracked by its own ids"}" }
            if (own == null) return null
            null
        }
        val anime = resolved?.anime?.takeUnless { it.isEmpty }
        if ((resolved == null || resolved.ids.isEmpty && anime == null) && own == null) {
            Log.d(TAG) { "no tracker ids for ${item.id}" }
            return null
        }
        val episode = kind == TrackerMediaKind.EPISODE
        val season = if (episode) resolved?.season ?: item.parentIndex else null
        val number = if (episode) resolved?.episode ?: item.index else null
        if (episode && (season == null || number == null) && own == null) return null
        val context = trackerContext(
            ratingKey = item.id,
            kind = kind,
            ids = resolved?.ids?.toTrackerIds() ?: TrackerIds(),
            anime = anime,
            season = season,
            episode = number,
            animeProgress = resolved?.animeProgress,
            episodeIds = own?.toTrackerIds(),
        )
        return TrackedItem(context, item.libraryGlobalKey)
    }

    // Bookkeeping

    /** [tracker]'s connection as it is now, or `null` when its sign-in ended (signed out or reconnected). */
    private fun current(tracker: Tracker): BoundTracker? = bound.firstOrNull { it.tracker === tracker }

    /** Whether [b] takes watched writes about an item of [library] now. */
    private suspend fun canWrite(b: BoundTracker, library: String?): Boolean =
        gates.writesWatched(b.service) && gates.allowsLibrary(b.service, library)

    /** Whether [b] takes live reports about an item of [library] now. */
    private suspend fun canReport(b: BoundTracker, library: String?): Boolean =
        b.tracker is RealtimeScrobble && gates.reportsPlayback(b.service) && gates.allowsLibrary(b.service, library)

    /** Gives [send] to [service]'s channel ([ServiceChannel.submit]). */
    private fun submit(service: TrackerService, report: ScrobbleState?, spacing: Duration, send: suspend () -> SendResult): Deferred<Boolean> =
        channels.getOrPut(service) { ServiceChannel(scope, service, TrackerLog) }.submit(report, spacing, send).also { lastSends[service] = it }

    /** Logs a failed request; a rate limit holds [service]'s requests for the wait it asked for, else [RATE_LIMIT_HOLD]. */
    private fun failed(service: TrackerService, what: String, e: Exception) {
        if (e is TrackerException.RateLimited) {
            val hold = e.retryAfterSeconds?.seconds?.takeIf { it.isPositive() } ?: RATE_LIMIT_HOLD
            holds[service] = Hold(clock.now() + hold, timeSource.markNow() + hold)
            if (service !in resumes) resumes[service] = scope.launch {
                // Short naps: a wall clock moved forward (or a device asleep) ends the wait before the monotonic one.
                while (held(service)) delay(minOf(-holds.getValue(service).monotonic.elapsedNow(), HOLD_CHECK))
                deferred -= service
                replayQueued(listOf(service))
            }
        }
        if (e is TrackerException) Log.d(TAG) { "${service.id}: $what failed: ${e.message}" } else Log.d(TAG, e) { "${service.id}: $what failed" }
    }

    /** [service] took a write: its next rate limit is waited out again. */
    private fun answered(service: TrackerService) {
        if (resumes[service]?.isActive == false) resumes.remove(service)
    }

    /** Whether [service] is waiting out a rate limit. */
    private fun held(service: TrackerService): Boolean {
        val hold = holds[service] ?: return false
        if (clock.now() < hold.wall && !hold.monotonic.hasPassedNow()) return true
        // Over for good: a wall clock set back later neither revives nor extends it.
        holds.remove(service)
        return false
    }

    /** A rate limit's wait: over once either clock says so, the wall one keeping time while the device sleeps. */
    private class Hold(val wall: Instant, val monotonic: ComparableTimeMark)

    /** A write of [items] on its way to [b]'s service. */
    private class UnsentWrite(val b: BoundTracker, val items: List<TrackedItem>, val watched: Boolean, val recorded: () -> Boolean)

    /** Failed writes of one service the queue couldn't keep, with what [TrackerWriteQueue.enqueue] takes. */
    private class UnsavedWrite(val service: TrackerService, val connectedAt: Long, val writes: List<TrackerWriteRequest>, val watchedAt: Long)

    /**
     * The playback in progress, with the realtime trackers pinned when it began. [further]: the episodes its file holds
     * after [item].
     */
    private class Playback(val item: TrackedItem, val further: List<TrackedItem>, private val rule: WatchedRule, val targets: List<PlaybackTarget>) {
        var positionMillis = 0L
            private set
        private var durationMillis = 0L
        var crossed = false
        var playing = false

        fun move(at: TrackedPosition) {
            positionMillis = at.positionMillis
            if (at.durationMillis > 0) durationMillis = at.durationMillis
        }

        /** Where the rule counts a watch, as the services take it: one number for the playback's duration as known. */
        val watchedPercent: Int get() = rule.watchedPercent(durationMillis)

        /** The media server's own rule counts the position as watched. */
        val reachedThreshold: Boolean get() = rule.isWatched(positionMillis, durationMillis)

        /** The position as a percentage (0–100) of the duration, 0 while it is unknown. */
        val percent: Double get() = if (durationMillis <= 0) 0.0 else (positionMillis * 100.0 / durationMillis).coerceIn(0.0, 100.0)
    }

    /**
     * One realtime tracker pinned to the playback with the sign-in it had then, and that playback's report
     * bookkeeping: per playback and per tracker, since each service's throttle windows are its own.
     */
    private class PlaybackTarget(b: BoundTracker, val tracker: RealtimeScrobble) {
        val service: TrackerService = b.service
        private var lastState: ScrobbleState? = null
        private var lastSentAt: ComparableTimeMark? = null
        private var lastSeekAt: ComparableTimeMark? = null

        /** A start was accepted for this playback, so the target owns its watch (whether the start lands or not). */
        var sessionStarted = false
            private set

        /** The service accepted the playback's stop, and so applied its own completion rule. */
        var stopConfirmed = false

        /** Whether [state] goes out at [now], the playback at [percent]. */
        fun accepts(state: ScrobbleState, now: ComparableTimeMark, percent: Double): Boolean {
            val policy = tracker.scrobblePolicy
            if (state == ScrobbleState.SEEK) {
                // A checkpoint means something only while the service thinks playback runs, and only so often.
                val throttle = policy.seekThrottle ?: return false
                if (lastState != ScrobbleState.START) return false
                val last = lastSeekAt ?: return true
                return now - last >= throttle
            }
            // A pause or stop with no session behind it (a rolled-back start) would only invent one.
            if (state != ScrobbleState.START && !sessionStarted) return false
            // The service ignores a stop there, so a start would leave the title playing for its runtime.
            if (!sessionStarted && percent < policy.startPercent) return false
            if (lastState != state) return true
            val last = lastSentAt ?: return true
            val elapsed = now - last
            if (elapsed < DUPLICATE_STATE_DEBOUNCE) return false
            return state != ScrobbleState.START || elapsed >= policy.resendThrottle
        }

        fun record(state: ScrobbleState, now: ComparableTimeMark) {
            if (state == ScrobbleState.SEEK) {
                lastSeekAt = now
                // The session keeps playing, so this counts as the latest start.
                lastState = ScrobbleState.START
                lastSentAt = now
                return
            }
            lastState = state
            lastSentAt = now
            if (state == ScrobbleState.START) sessionStarted = true
        }
    }

    /** A container's episodes on one series entry, for the single write it gets. */
    private class SeriesGroup(val base: TrackedItem) {
        val episodes = mutableListOf<MediaItem>()

        /** The highest episode number, or the number of episodes when they run over several seasons. */
        val end: Int get() = maxOf(episodes.size, episodes.maxOf { it.index ?: 0 })

        /** The entry [watched] up to its episode [at], or unwatched from it on. */
        fun item(at: Int, watched: Boolean): TrackedItem =
            base.copy(context = base.context.copy(episode = at, animeEpisode = at, animeProgress = at.takeIf { watched }))
    }

    internal companion object {
        private const val TAG = "trackers"

        private val MARKABLE = setOf(MediaKind.MOVIE, MediaKind.EPISODE, MediaKind.SEASON, MediaKind.SHOW)

        const val SEEK_JUMP_MILLIS = 5_000L

        /** The player reports a state several times around one change. */
        val DUPLICATE_STATE_DEBOUNCE = 1.seconds

        /** Episodes a history request carries. */
        const val HISTORY_BATCH = 100

        /** Failed writes kept in memory while the queue can't persist them. */
        const val UNSAVED_LIMIT = 100

        /**
         * The percentage from which [service] records a watch from the stop alone, for a playback reported with
         * [watchedPercent] ([RealtimeScrobble.scrobble]): Trakt from 80, Simkl and MDBList from that percentage within
         * 50 to 100.
         */
        fun stopRecordsFrom(service: TrackerService, watchedPercent: Int): Int =
            if (service == TrackerService.TRAKT) 80 else watchedPercent.coerceIn(50, 100)

        /** How long a rate limit that doesn't say when to come back (no `Retry-After`) holds its service. */
        val RATE_LIMIT_HOLD = 10.seconds

        /** How often a rate limit's wait looks at the wall clock again. */
        val HOLD_CHECK = 30.seconds

        /**
         * The remote row a write changes on its service, which queued writes coalesce on: `<svc>|movie|<row>` or
         * `<svc>|s<S>e<E>|<row>` for a history tracker (its [EpisodeHistory.historyRowIdentity]), `<svc>|series|<entry>`
         * for a series tracker. Never the media server's id, which two servers share.
         */
        fun coalesceKey(tracker: Tracker, context: TrackerContext): String? = when (tracker) {
            is SeriesProgress -> tracker.seriesEntryId(context)?.let { "${tracker.service.id}|series|$it" }
            is EpisodeHistory -> tracker.historyRowIdentity(context)?.let { row ->
                val coordinate = when {
                    context.isMovie -> "movie"
                    context.numbered -> "s${context.season}e${context.episode}"
                    else -> "episode"
                }
                "${tracker.service.id}|$coordinate|$row"
            }
            else -> null
        }

        /** The absolute progress a watched write claims, for series-progress trackers; `null` for history writes. */
        fun progressClaim(tracker: Tracker, context: TrackerContext): Long? =
            (tracker as? SeriesProgress)?.seriesProgress(context)?.toLong()

        /**
         * A drain's units, in the order of their first row: rows of a service [batches] answers `true` for, grouped by
         * service and direction up to [HISTORY_BATCH] a unit; every other row alone.
         */
        fun replayUnits(rows: List<QueuedTrackerWrite>, batches: (TrackerService) -> Boolean): List<List<QueuedTrackerWrite>> {
            val units = mutableListOf<MutableList<QueuedTrackerWrite>>()
            val open = mutableMapOf<Pair<TrackerService, Boolean>, MutableList<QueuedTrackerWrite>>()
            for (row in rows) {
                if (!batches(row.service)) {
                    units += mutableListOf(row)
                    continue
                }
                val key = row.service to row.watched
                val unit = open[key]?.takeIf { it.size < HISTORY_BATCH } ?: mutableListOf<QueuedTrackerWrite>().also {
                    open[key] = it
                    units += it
                }
                unit += row
            }
            return units
        }
    }
}
