package com.edde746.plezy.servers

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.PlaybackReportMetadata
import com.edde746.plezy.backend.localizedErrorReason
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.model.buildGlobalKey
import com.edde746.plezy.model.parseGlobalKey
import com.edde746.plezy.strings.T
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Where the offline sync reads a server's watched threshold when its client can't answer it. */
interface WatchedThresholdSource {
    /** Whether [client]'s [MediaBackend.watchedRule] reads the server's own settings (Plex: once `/:/prefs` loaded). */
    fun reportsServerThreshold(client: MediaBackend): Boolean

    /** The percent the last successful Plex prefs fetch stored for [serverId] (`watched_threshold_<serverId>`); null when never. */
    fun cachedPercent(serverId: ServerId): Int?
}

/**
 * Whether the connected servers are a profile's own. A shared server answers as the profile before until the active
 * one's bind has settled: what runs by itself waits for that.
 */
interface OwnServers {
    /** [profileId] is active and its bind has settled. */
    fun areOf(profileId: String): Boolean

    /** [areOf] once it holds; false once another profile is active. */
    suspend fun awaitOf(profileId: String): Boolean
}

/**
 * Queues watch progress and marks made offline and replays them to their servers once online; also pulls the
 * server's watch state of the active profile's downloads (watched on another device). Backend-neutral over
 * [MediaBackend]: Plex scrobble and timeline, MediaBrowser played items and playback sessions, through one queue.
 *
 * Queued actions belong to the active profile and replay through the exact client scope they were queued under; the
 * trackers they reach are that profile's ([ProfileTrackerWatchMarks]), and a profile change mid-action stops it before
 * its first write, leaving it queued. Syncs run on the offline→online edge of [offlineMode], whenever a server joins the
 * online servers ([onServersConnected]: the first ones, one connecting after them, one back after dropping out), and on
 * resume ([onAppResumed]); never before servers connect. Call from [scope]'s dispatcher; [scope] owns the service's
 * lifetime.
 */
class OfflineWatchSyncService(
    private val queue: OfflineWatchQueue,
    private val downloads: OfflineWatchDownloads,
    private val clients: WatchClients,
    private val notifier: WatchStateNotifier,
    private val trackers: ProfileTrackerWatchMarks,
    private val thresholds: WatchedThresholdSource,
    private val offlineMode: OfflineModeSource,
    private val ownServers: OwnServers,
    private val scope: CoroutineScope,
    /** The least time between two server pulls unless forced: zero on phones and tablets, [DESKTOP_MIN_SYNC_INTERVAL] elsewhere. */
    private val minSyncInterval: Duration,
    /** Resume forces a full pass: phones and tablets, where the user switches devices. */
    private val forceSyncOnResume: Boolean,
    /** The connections bound to a profile now (a Jellyfin or Emby connection's id is its user scope). */
    private val boundConnections: suspend (profileId: String) -> Set<String>,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) {
    /** Held while a push of queued actions runs. */
    private val syncing = Mutex()

    private val _watchStatesRefreshed = eventFlow<Unit>()

    /** A pull updated cached watch state; the downloads re-read their metadata. */
    val watchStatesRefreshed: SharedFlow<Unit> = _watchStatesRefreshed.asSharedFlow()

    private val _replayed = eventFlow<Unit>()

    /** A push of queued actions ended, and the servers took some of them. */
    val replayed: SharedFlow<Unit> = _replayed.asSharedFlow()

    private val _unsyncedCount = MutableStateFlow(0)

    /**
     * How many of the active profile's queued actions used up their [MAX_SYNC_ATTEMPTS]: the server kept refusing them,
     * so no pass replays them until [retryUnsynced] or [discardUnsynced]. Read again after every push and profile change.
     */
    val unsyncedCount: StateFlow<Int> = _unsyncedCount.asStateFlow()

    internal var activeProfileId: String? = null
        private set
    private var availableProfileCount: Int? = null

    /** Bumped on every profile change, so in-flight work notices its profile is gone even after A → B → A. */
    private var profileGeneration = 0
    private val legacyAdoptedProfiles = mutableSetOf<String>()

    /** The online servers [onServersConnected] last saw, for the current profile. */
    private var connectedServers: Set<ServerId> = emptySet()
    private var lastPull: TimeMark? = null

    /** The online servers when the last pull started: one that came online since is pulled despite the throttle. */
    private var lastPullServers: Set<ServerId> = emptySet()

    /** While a pull runs: the items (and seasons and shows) whose watch state changed here since it started. */
    private var changedDuringPull: MutableSet<String>? = null

    /** The profile generation the running pass started in; null while none runs. */
    private var bidirectionalPassGeneration: Int? = null
    private var bidirectionalPassServers: Set<ServerId> = emptySet()
    private var rerunRequested = false

    init {
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            notifier.events.collect { event ->
                if (event.pulled) return@collect
                changedDuringPull?.add(event.globalKey)
                if (event.changeType == WatchStateChangeType.WATCHED || event.changeType == WatchStateChangeType.UNWATCHED) {
                    discardSuperseded(event)
                }
            }
        }
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            var wasOffline = offlineMode.isOffline.value
            offlineMode.isOffline.collect { offline ->
                val cameOnline = wasOffline && !offline
                wasOffline = offline
                if (cameOnline) {
                    Log.i(TAG) { "connectivity restored, starting bidirectional watch sync" }
                    launchBidirectionalSync(force = false)
                }
            }
        }
    }

    /**
     * The watched rule of [itemId] on [serverId]: its client's when that reads the server's own (a MediaBrowser client,
     * a Plex client whose prefs loaded), else Plex's threshold as last stored for the server, else 90 %.
     */
    suspend fun watchedRule(serverId: ServerId, itemId: String): WatchedRule {
        val client = clients.client(serverId)
        if (client != null && (client.backend.usesMediaBrowserApi || thresholds.reportsServerThreshold(client))) return client.watchedRule(itemId)
        return WatchedRule.Plex(thresholdPercent = thresholds.cachedPercent(serverId) ?: DEFAULT_WATCHED_THRESHOLD_PERCENT)
    }

    /**
     * A new profile resets the joined servers and the pull throttle, so the servers-connected signal after the switch
     * syncs this profile. Actions queued before profiles existed are adopted only when exactly one profile exists
     * ([availableProfileCount] null: not known yet).
     */
    fun setActiveProfileId(profileId: String?, availableProfileCount: Int? = null) {
        if (profileId != activeProfileId) {
            profileGeneration++
            connectedServers = emptySet()
            lastPull = null
            _unsyncedCount.value = 0
        }
        activeProfileId = profileId
        this.availableProfileCount = availableProfileCount
        if (!profileId.isNullOrEmpty()) {
            val generation = profileGeneration
            scope.launch {
                adoptLegacyActions(profileId, availableProfileCount)
                refreshUnsynced(profileId, generation)
            }
        }
    }

    /**
     * Whose progress on [serverId] is queued now: the active profile's, through its client there (none while its
     * servers still bind: the client can be the last profile's).
     */
    fun owner(serverId: ServerId): ProgressOwner {
        val profileId = activeProfileId
        val clientScopeId = if (profileId == null || ownServers.areOf(profileId)) activeScopeForServer(serverId) else null
        return ProgressOwner(profileId, clientScopeId, profileGeneration)
    }

    /**
     * Whose progress [profileId]'s playback on [serverId] through [client] is queued as: that profile's, as [client]'s
     * user, whoever is active and whichever client the server has by now.
     */
    fun owner(serverId: ServerId, profileId: String, client: MediaBackend?): ProgressOwner = ProgressOwner(
        profileId,
        client?.let { resolveActiveClientScopeId(serverId, it.cacheServerId) },
        if (profileId == activeProfileId) profileGeneration else OTHER_PROFILE,
    )

    /** Whether [owner]'s profile is still the active one, as it was then. */
    fun isActive(owner: ProgressOwner): Boolean = owner.generation == profileGeneration

    /** One playback: its profile, its client scope as it began (null without a client) and its [profileGeneration]. */
    class ProgressOwner internal constructor(internal val profileId: String?, internal val clientScopeId: String?, internal val generation: Int) {
        /** The playback's number in the queue ([OfflineWatchAction.playback]). */
        internal val playback = Random.nextLong()
    }

    /** The playbacks a replay counted: one may go on still, or have more in the running pass. */
    private val countedPlaybacks = mutableSetOf<Long>()

    /**
     * Queues where a playback is; whether its item counts as watched there. [watchRecorded]: this playback's watch is
     * queued already, or its server has it, so reaching the end again only drops the position since. [trackersTold]: the
     * trackers follow the playback themselves. [owner]: whose it is, as it began.
     */
    suspend fun queueProgressUpdate(
        serverId: ServerId,
        itemId: String,
        viewOffsetMs: Long,
        durationMs: Long?,
        watchRecorded: Boolean = false,
        trackersTold: Boolean = false,
        owner: ProgressOwner = owner(serverId),
    ): Boolean {
        // Its server may have connected since the playback began.
        val current = if (owner.clientScopeId == null && owner.generation == profileGeneration) owner(serverId) else owner
        val profileId = current.profileId
        val watched = durationMs != null && watchedRule(serverId, itemId).isWatched(viewOffsetMs, durationMs)
        val clientScopeId = clientScopeIdForItem(serverId, itemId, current)
        val counted = watchRecorded || owner.playback in countedPlaybacks
        if (watched && counted) {
            queue.deleteSuperseded(profileId, serverId, clientScopeId, itemId)
        } else {
            queue.upsertProgress(profileId, serverId, clientScopeId, itemId, viewOffsetMs, durationMs, watched, trackersTold, counted, owner.playback)
        }
        Log.d(TAG) { "queued offline progress $serverId:$itemId at ${viewOffsetMs / 1000}s / ${durationMs?.let { "${it / 1000}s" } ?: "unknown"}" }
        // A merge resets the row's attempts.
        if (_unsyncedCount.value > 0 && !profileId.isNullOrEmpty()) refreshUnsynced(profileId, current.generation)
        return watched
    }

    suspend fun queueMarkWatched(serverId: ServerId, itemId: String, owner: ProgressOwner = owner(serverId)): QueuedOfflineWatchAction =
        queueMark(serverId, itemId, OfflineWatchActionType.WATCHED, owner)

    suspend fun queueMarkUnwatched(serverId: ServerId, itemId: String, owner: ProgressOwner = owner(serverId)): QueuedOfflineWatchAction =
        queueMark(serverId, itemId, OfflineWatchActionType.UNWATCHED, owner)

    private suspend fun queueMark(serverId: ServerId, itemId: String, type: OfflineWatchActionType, owner: ProgressOwner): QueuedOfflineWatchAction {
        val profileId = owner.profileId
        val clientScopeId = clientScopeIdForItem(serverId, itemId, owner)
        val queued = queue.insertMark(profileId, serverId, clientScopeId, itemId, type)
        Log.d(TAG) { "queued offline mark ${type.id}: $serverId:$itemId" }
        // A mark replaces the item's earlier actions, unsynced ones included.
        if (_unsyncedCount.value > 0 && !profileId.isNullOrEmpty()) refreshUnsynced(profileId, owner.generation)
        return QueuedOfflineWatchAction(clientScopeId, profileId, queued.rowId, queued.revision)
    }

    /**
     * The local watch status of [globalKeys] from queued actions in one read: true for a watched mark or
     * threshold-crossing progress, false for an unwatched mark, null otherwise (use the server's). Every requested
     * key is in the result; [clientScopeIdsByGlobalKey] defaults to the active client's scope.
     */
    suspend fun getLocalWatchStatusesBatched(
        globalKeys: Set<String>,
        clientScopeIdsByGlobalKey: Map<String, String?>? = null,
    ): Map<String, Boolean?> {
        if (globalKeys.isEmpty()) return emptyMap()
        adoptLegacyActionsForActiveProfile()
        val scopes = clientScopeIdsByGlobalKey ?: buildMap {
            for (key in globalKeys) activeScopeForGlobalKey(key)?.let { put(key, it) }
        }
        val actions = queue.actionsForKeys(globalKeys, activeProfileId, scopes)
        return globalKeys.associateWith { WatchStateSnapshot.fromActions(actions[it].orEmpty()).isWatched }
    }

    /**
     * Replays the active profile's queued actions, after any push in flight unless another profile took over by then.
     * Without an active profile nothing replays: the bound clients could be another user's. A profile change mid-pass leaves the rest queued; a profile change
     * mid-action stops it before its write, leaving it queued without spending an attempt, while one the server took
     * already is settled all the same, that profile's trackers told: again, it would count twice.
     * An action whose server is unbound, offline, or timed out or dropped the connection in this pass waits
     * without spending an attempt. One past [MAX_SYNC_ATTEMPTS] stays queued and counts in [unsyncedCount]. An item's
     * actions reach its server in order: one that stays queued holds back the item's later ones. A replayed row is
     * deleted only if unchanged meanwhile, then its patch promoted; a refused or unpersisted write counts an attempt.
     */
    suspend fun syncPendingItems() {
        val generation = profileGeneration
        syncing.withLock { if (generation == profileGeneration) push(unsynced = false) }
    }

    /**
     * Replays the queue as [syncPendingItems] for [marks], just queued, and announces each of them its server took: their
     * events went out before the server had them. Whether none of [marks] is left waiting; they wait while their
     * profile's servers still bind.
     */
    suspend fun send(marks: List<QueuedOfflineWatchAction>): Boolean {
        if (marks.isEmpty()) return true
        val profileId = marks.first().profileId ?: return false
        // Asked once the push in flight is over: another profile may have taken over meanwhile.
        syncing.withLock { if (profileId == activeProfileId && ownServers.areOf(profileId)) push(unsynced = false, announce = marks.mapTo(mutableSetOf()) { it.rowId }) }
        val waiting = queue.pendingActions(profileId).mapTo(mutableSetOf()) { it.rowId }
        return marks.none { it.rowId in waiting }
    }

    /**
     * Replays the active profile's [unsyncedCount] actions once more, after any push in flight. Null when none is left;
     * else why one still didn't sync, in the user's terms.
     */
    suspend fun retryUnsynced(): String? {
        val generation = profileGeneration
        if (activeProfileId?.let { ownServers.awaitOf(it) } != true) return null
        return syncing.withLock {
            if (generation != profileGeneration) return@withLock null
            val failure = push(unsynced = true)
            if (_unsyncedCount.value == 0) null else failure ?: T.errors.reasonUnreachable
        }
    }

    /**
     * Drops [profileId]'s [unsyncedCount] actions, none once another profile is active. Their patches are promoted as if
     * settled, so the server's watch state shows again from its next read.
     */
    suspend fun discardUnsynced(profileId: String) = syncing.withLock {
        if (profileId != activeProfileId) return@withLock
        val generation = profileGeneration
        for (action in queue.pendingActions(profileId)) {
            if (action.syncAttempts < MAX_SYNC_ATTEMPTS || !queue.deleteIfUnchanged(action.rowId, action.updatedAt)) continue
            Log.i(TAG) { "discarded unsynced action ${action.rowId}, last error ${action.lastError}" }
            notifier.promote(WatchPatchId.offlineAction(action.profileId, action.rowId, action.updatedAt))
        }
        refreshUnsynced(profileId, generation)
    }

    /**
     * One push of the active profile's queue, under [syncing]: the actions under [MAX_SYNC_ATTEMPTS], or with [unsynced]
     * only those past it; [announce]: the rows [send] announces. Returns why the last action that didn't sync
     * failed, in the user's terms; null when none did.
     */
    private suspend fun push(unsynced: Boolean, announce: Set<Long> = emptySet()): String? {
        val profileId = activeProfileId
        if (profileId.isNullOrEmpty()) {
            Log.d(TAG) { "no active profile, deferring pending watch sync" }
            return null
        }
        val generation = profileGeneration
        adoptLegacyActions(profileId, availableProfileCount)
        val pass = Replay(trackers.forProfile(profileId), announce) { generation == profileGeneration }
        val (exhausted, live) = queue.pendingActions(profileId).partition { it.syncAttempts >= MAX_SYNC_ATTEMPTS }
        val bound = boundConnections(profileId)
        val pending = if (unsynced) exhausted else live
        if (pending.isNotEmpty()) Log.i(TAG) { "syncing ${pending.size} ${if (unsynced) "unsynced" else "pending"} watch actions" }
        // The items with an action that stays queued: their later ones wait for it.
        val held = if (unsynced) mutableSetOf() else exhausted.mapTo(mutableSetOf()) { itemKey(it, replayTarget(it)) }
        val unreachable = mutableSetOf<ServerId>()
        var failure: String? = null
        for (action in pending) {
            if (!pass.isCurrent()) {
                Log.i(TAG) { "active profile changed mid-sync, requeueing remaining watch actions" }
                break
            }
            val target = replayTarget(action)
            val item = itemKey(action, target)
            if (item in held) {
                Log.d(TAG) { "keeping action ${action.rowId} queued behind an earlier one of its item" }
                continue
            }
            if (action.clientScopeId.let { it != null && isJellyfinUserScopeId(action.serverId, it) && it !in bound }) {
                Log.w(TAG) { "keeping action ${action.rowId} queued: its user is no connection of its profile's" }
                continue
            }
            if (action.serverId in unreachable || target == null || !clients.isClientOnline(action.serverId, target.clientScopeId)) {
                Log.d(TAG) { "keeping action ${action.rowId} queued until ${action.serverId} is available" }
                failure = T.errors.reasonUnreachable
                continue
            }
            replay(target.client, action, item, pass, unreachable)?.let {
                failure = it
                held += item
            }
        }
        if (pass.replayed.isNotEmpty() && pass.isCurrent()) _replayed.tryEmit(Unit)
        refreshUnsynced(profileId, generation)
        return failure
    }

    /** Reads [unsyncedCount] again for [profileId], unless the profile changed since [generation]. */
    private suspend fun refreshUnsynced(profileId: String, generation: Int) {
        val count = queue.pendingActions(profileId).count { it.syncAttempts >= MAX_SYNC_ATTEMPTS }
        if (generation == profileGeneration) _unsyncedCount.value = count
    }

    /**
     * One push's profile: its trackers ([marks]), and whether it is still the active one ([isCurrent]); which marks it
     * announces once written ([announce], by row); and the items it wrote ([replayed]).
     */
    private class Replay(val marks: TrackerWatchMarks, val announce: Set<Long>, val isCurrent: () -> Boolean) {
        val replayed = mutableSetOf<Pair<String, String?>>()
    }

    /** The action's item as the user it replays for has it: a Plex action from before scopes has its client's. */
    private fun itemKey(action: OfflineWatchAction, target: ReplayTarget?): Pair<String, String?> =
        action.globalKey to (target?.client?.cacheServerId ?: action.clientScopeId)

    /** What became of an action: [COUNTED] is a position its server counted as a play. */
    private enum class Outcome { WRITTEN, COUNTED, NOT_SAVED, PROFILE_CHANGED }

    /**
     * Replays [action] of [item] once; why it didn't sync in the user's terms, null when it did or was left queued
     * unchanged. A timeout or a lost connection is no answer about the write: it spends no attempt and adds the server to
     * [unreachable], so its other actions wait for the next pass.
     */
    private suspend fun replay(
        client: MediaBackend,
        action: OfflineWatchAction,
        item: Pair<String, String?>,
        pass: Replay,
        unreachable: MutableSet<ServerId>,
    ): String? {
        try {
            val outcome = syncAction(client, action, pass, justReplayed = item in pass.replayed)
            if (outcome == Outcome.PROFILE_CHANGED) {
                Log.i(TAG) { "active profile changed during action ${action.rowId}; keeping it queued" }
                return null
            }
            if (outcome == Outcome.NOT_SAVED) {
                Log.d(TAG) { "action ${action.rowId} did not persist; keeping it queued" }
                queue.recordFailedAttemptIfUnchanged(action.rowId, action.updatedAt, "write did not persist")
                return T.errors.reasonNotSaved
            }
            pass.replayed += item
            if (!queue.acknowledge(action.rowId, action.updatedAt, action.playback.takeIf { outcome == Outcome.COUNTED })) {
                Log.d(TAG) { "synced action ${action.rowId} revision ${action.updatedAt}; a newer revision remains queued" }
                return null
            }
            val patchId = WatchPatchId.offlineAction(action.profileId, action.rowId, action.updatedAt)
            // What the item was given since is newer than the mark: an event now would cover it.
            val announced = action.rowId in pass.announce && action.type != OfflineWatchActionType.PROGRESS &&
                !queue.hasActions(action.profileId, action.serverId, action.clientScopeId, action.itemId)
            val marked = if (announced) downloads.metadata(action.globalKey) else null
            if (marked != null && pass.isCurrent()) {
                val watched = action.type == OfflineWatchActionType.WATCHED
                notifier.notifyWatched(marked, watched, client.cacheServerId, serverAcknowledged = true, patchId = patchId)
            } else {
                notifier.promote(patchId)
            }
            return null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (MediaServerHttpException.from(e).isTransient) {
                Log.i(TAG, e) { "action ${action.rowId}: ${action.serverId} unreachable, keeping its actions queued" }
                unreachable += action.serverId
            } else {
                Log.w(TAG, e) { "failed to sync action ${action.rowId}" }
                queue.recordFailedAttemptIfUnchanged(action.rowId, action.updatedAt, e.toString())
            }
            return localizedErrorReason(e)
        }
    }

    /**
     * Writes one action through [client], unless [pass]'s profile is no longer active before the write. The item is
     * fetched first, for a mark or a finished playback as best it can (so trackers get ids, parents and library), for a
     * position from the server or not at all: one older than the item's last play elsewhere isn't written
     * ([playedSince]), unless this pass replayed an earlier action of the item ([justReplayed]).
     *
     * A finished playback is one write that counts one play ([replayFinished]). A position its server counts as watched is
     * one too, unless its playback was counted already ([OfflineWatchAction.watchCounted]): then there is nothing to write.
     */
    private suspend fun syncAction(client: MediaBackend, action: OfflineWatchAction, pass: Replay, justReplayed: Boolean): Outcome {
        val finished = action.type == OfflineWatchActionType.PROGRESS && (action.shouldMarkWatched || countsAsWatched(client, action))
        if (finished && (action.watchCounted || action.playback in countedPlaybacks)) return Outcome.WRITTEN
        val positionOnly = action.type == OfflineWatchActionType.PROGRESS && !finished
        val fetched = try {
            client.fetchItem(action.itemId, cached = !positionOnly)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (positionOnly) throw e
            Log.d(TAG, e) { "metadata fetch for ${action.itemId} failed; replaying with a minimal item" }
            null
        }
        check(fetched != null || !positionOnly) { "${action.itemId} is gone from its server" }
        val item = fetched ?: MediaItem(id = action.itemId, backend = client.backend, kind = MediaKind.UNKNOWN, serverId = action.serverId.value)
        if (!pass.isCurrent()) return Outcome.PROFILE_CHANGED
        if (positionOnly && !justReplayed && playedSince(item, action)) return Outcome.WRITTEN
        when (action.type) {
            OfflineWatchActionType.WATCHED -> {
                val tellTrackers = pass.marks.prepare(item, client, watched = true)
                if (!pass.isCurrent()) return Outcome.PROFILE_CHANGED
                client.markWatched(item)
                tellTrackers()
            }
            OfflineWatchActionType.UNWATCHED -> {
                client.markUnwatched(item)
                pass.marks.mark(item, client, watched = false)
            }
            OfflineWatchActionType.PROGRESS -> {
                if (!finished) return replayPosition(client, item, action, pass)
                replayFinished(client, item, action, pass.marks)
                return if (action.shouldMarkWatched) Outcome.WRITTEN else Outcome.COUNTED
            }
        }
        return Outcome.WRITTEN
    }

    private suspend fun countsAsWatched(client: MediaBackend, action: OfflineWatchAction): Boolean {
        val offset = action.viewOffsetMs ?: return false
        val duration = action.durationMs ?: return false
        return client.watchedRule(action.itemId).isWatched(offset, duration)
    }

    /**
     * Writes a playback that finished: the server's watched mark alone, one play on each backend. A stopped report at
     * the end beside it counts a second one on Plex when the item had a resume point. Then the trackers, unless they
     * followed the playback ([OfflineWatchAction.trackersTold]).
     */
    private suspend fun replayFinished(client: MediaBackend, item: MediaItem, action: OfflineWatchAction, marks: TrackerWatchMarks) {
        client.markWatched(item, playedAt = Instant.fromEpochMilliseconds(action.updatedAt))
        action.playback?.let { countedPlaybacks += it }
        if (!action.trackersTold) marks.mark(item, client, watched = true)
    }

    /**
     * Whether [item] was played after [action] was recorded (on another device): its position is newer than the queued
     * one. No server compares the two times itself; Plex takes an offline report's older position as well. A play up to
     * [OfflineWatchAction.replayedAt] is taken for that replay's, which Plex stamps as played then.
     */
    private fun playedSince(item: MediaItem, action: OfflineWatchAction): Boolean {
        val playedAt = item.lastViewedAt ?: return false
        val known = maxOf(action.updatedAt, action.replayedAt?.plus(REPLAY_CLOCK_TOLERANCE.inWholeMilliseconds) ?: 0L)
        if (playedAt * 1000 <= known) return false
        Log.i(TAG) { "action ${action.rowId}: ${action.itemId} was played elsewhere since, dropping the older position" }
        return true
    }

    /**
     * Writes where a playback was left; answers as [syncAction]. On Plex a stopped report stamped as an offline replay. On
     * MediaBrowser the user data a playback left there gets under the server's resume rules ([WatchedRule.MediaBrowser]),
     * last played when it was recorded: a playback session would count a play, stamp it now and announce it as started.
     * The item keeps the played flag it has (Emby resets a flag left out).
     */
    private suspend fun replayPosition(client: MediaBackend, item: MediaItem, action: OfflineWatchAction, pass: Replay): Outcome {
        val offset = action.viewOffsetMs ?: return Outcome.NOT_SAVED
        val recordedAt = Instant.fromEpochMilliseconds(action.updatedAt)
        if (client.backend.usesMediaBrowserApi) {
            val rule = client.watchedRule(action.itemId) as WatchedRule.MediaBrowser
            if (!pass.isCurrent()) return Outcome.PROFILE_CHANGED
            val position = if (action.durationMs != null) rule.resumePositionMs(offset, action.durationMs) else offset
            client.writePlayState(item, position.milliseconds, played = item.isWatched, lastPlayedAt = recordedAt)
            return Outcome.WRITTEN
        }
        val position = offset.milliseconds
        val duration = action.durationMs?.milliseconds
        try {
            client.reportPlaybackStarted(itemId = action.itemId, position = position, duration = duration)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // A timeout says nothing about the write: the whole action waits for the server.
            if (MediaServerHttpException.from(e).isTransient) throw e
            // Plex may 5xx a start nothing follows; its stop still persists the position.
            Log.d(TAG, e) { "offline progress: started report failed, continuing" }
        }
        if (!pass.isCurrent()) return Outcome.PROFILE_CHANGED
        client.reportPlaybackStopped(
            itemId = action.itemId,
            position = position,
            duration = duration,
            report = PlaybackReportMetadata.offlineReplay(recordedAt = recordedAt),
        )
        return Outcome.WRITTEN
    }

    /**
     * Pulls the server's watch state of the active profile's downloads through the active scoped clients: episodes one
     * request per season, everything else together. Patches the cached watch fields; a change against the cached
     * prior emits an acknowledged event and goes to the trackers, while an item without a cached row is only cached. An
     * item whose action still waits in the queue, or whose state changed here since the pull started, is left alone: the
     * server's answer can be older. Stops once the profile changes.
     */
    suspend fun syncWatchStatesFromServer() {
        try {
            val profileId = activeProfileId
            if (profileId.isNullOrEmpty()) {
                Log.d(TAG) { "skipping watch-state pull: no active profile" }
                return
            }
            val generation = profileGeneration
            changedDuringPull = mutableSetOf()
            val marks = trackers.forServerChanges(profileId)
            var stopped = false
            fun isStale(): Boolean {
                if (!stopped && generation != profileGeneration) {
                    stopped = true
                    Log.i(TAG) { "active profile changed mid-pull, stopping" }
                }
                return stopped
            }

            val owned = downloads.ownedDownloads(profileId)
            if (owned.isEmpty()) return
            Log.i(TAG) { "syncing watch states from server for ${owned.size} items" }

            val episodesBySeason = LinkedHashMap<PullScope, LinkedHashMap<String, MutableSet<String>>>()
            val others = LinkedHashMap<PullScope, MutableList<String>>()
            for (item in owned) {
                val pullScope = PullScope(item.serverId, activeScopeForServer(item.serverId))
                val seasonId = item.parentId
                if (item.kind == MediaKind.EPISODE && seasonId != null) {
                    episodesBySeason.getOrPut(pullScope) { LinkedHashMap() }.getOrPut(seasonId) { mutableSetOf() }.add(item.itemId)
                } else {
                    others.getOrPut(pullScope) { mutableListOf() }.add(item.itemId)
                }
            }

            var synced = 0
            for ((pullScope, seasons) in episodesBySeason) {
                if (isStale()) return
                val client = onlineClientFor(pullScope) ?: continue
                for ((seasonId, episodeIds) in seasons) {
                    if (isStale()) return
                    val count = syncItems(client, profileId, episodeIds, marks, { isStale() }) { client.fetchChildren(seasonId) }
                    if (count >= 0) synced += count
                }
            }
            for ((pullScope, itemIds) in others) {
                if (isStale()) return
                val client = onlineClientFor(pullScope) ?: continue
                for (chunk in itemIds.chunked(PULL_CHUNK_SIZE)) {
                    if (isStale()) return
                    val count = syncItems(client, profileId, chunk.toSet(), marks, { isStale() }) { client.fetchItems(chunk) }
                    if (count >= 0) synced += count
                }
            }
            if (isStale()) return
            Log.i(TAG) { "synced $synced watch states" }
            if (synced > 0) _watchStatesRefreshed.tryEmit(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "error syncing watch states from server" }
        } finally {
            changedDuringPull = null
        }
    }

    /** Syncs the downloads [itemIds] with their state in [fetch]'s answer; how many, or -1 when the fetch failed. */
    private suspend fun syncItems(
        client: MediaBackend,
        profileId: String,
        itemIds: Set<String>,
        marks: TrackerWatchMarks,
        isStale: () -> Boolean,
        fetch: suspend () -> List<MediaItem>,
    ): Int {
        try {
            var synced = 0
            for (item in fetch()) {
                if (item.id !in itemIds) continue
                val cacheServerId = client.cacheServerId
                val prior = client.cache.getMetadata(cacheServerId, item.id)
                if (changedHere(profileId, client.serverId, item.id, item.parentId, item.grandparentId)) continue
                if (isStale()) return synced
                val isWatched = (item.viewCount ?: 0) > 0
                if (prior != null) {
                    client.cache.applyWatchState(cacheServerId, item.id, isWatched, item.viewOffsetMs, item.lastViewedAt, item.viewedLeafCount)
                    if (changedHere(profileId, client.serverId, item.id, item.parentId, item.grandparentId)) continue
                    if (isStale()) return synced
                    if ((prior.viewCount ?: 0) > 0 != isWatched) announceServerChange(item, client, isWatched, marks)
                } else {
                    // No cached row: fetchItem writes it, then the watch fields land on it. No prior state, no event.
                    try {
                        client.fetchItem(item.id)
                        client.cache.applyWatchState(cacheServerId, item.id, isWatched, item.viewOffsetMs, item.lastViewedAt, item.viewedLeafCount)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.d(TAG, e) { "cache populate failed for ${item.id}" }
                    }
                }
                synced++
            }
            return synced
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "failed to sync watch states of ${itemIds.size} items" }
            return -1
        }
    }

    /**
     * Whether [itemId] has an action queued for the server, or it (or one of [parentIds], marked whole) changed here
     * since the pull started.
     */
    private suspend fun changedHere(profileId: String, serverId: ServerId, itemId: String, vararg parentIds: String?): Boolean {
        val queued = queue.hasActions(profileId, serverId, clientScopeIdForItem(serverId, itemId, owner(serverId)), itemId)
        val changed = changedDuringPull.orEmpty()
        return queued || buildGlobalKey(serverId, itemId) in changed || parentIds.any { it != null && buildGlobalKey(serverId, it) in changed }
    }

    /**
     * A change made on another device: no playback or mark here told anyone, so announce it and tell the pulling
     * profile's trackers ([marks], its [ProfileTrackerWatchMarks.forServerChanges]).
     */
    private suspend fun announceServerChange(item: MediaItem, client: MediaBackend, isWatched: Boolean, marks: TrackerWatchMarks) {
        notifier.notifyPulled(item, isWatched, client.cacheServerId)
        marks.mark(item, client, isWatched)
    }

    /** Deletes every queued action (sign-out). */
    suspend fun clearAll() {
        queue.clearAll()
    }

    /** The app became active: sync for changes made on other devices; forced per [forceSyncOnResume]. */
    fun onAppResumed() {
        if (offlineMode.isOffline.value) return
        Log.d(TAG) { "app resumed, ${if (forceSyncOnResume) "forcing" else "checking"} sync" }
        launchBidirectionalSync(force = forceSyncOnResume)
    }

    /**
     * The online servers changed; call after every change. Each server that joined them since the last call (for this
     * profile) starts a pass, so its queued actions replay and its downloads' state is pulled whichever order the servers
     * connect in.
     */
    fun onServersConnected() {
        val online = clients.onlineClients.keys.toSet()
        val joined = online - connectedServers
        connectedServers = online
        if (joined.isEmpty() || offlineMode.isOffline.value) return
        Log.i(TAG) { "${joined.joinToString { it.value }} connected, syncing watch state" }
        launchBidirectionalSync(force = false)
    }

    private fun launchBidirectionalSync(force: Boolean) {
        scope.launch { performBidirectionalSync(force) }
    }

    /**
     * Once the servers are the active profile's own, pushes the queue, then pulls the server's state unless one ran
     * within [minSyncInterval] over the same online servers ([force] skips the throttle). One pass at a time, of one
     * profile; a request during a pass reruns it, forced, once it settles when the pass is a previous profile's or a
     * server came online after it started (its actions were skipped).
     */
    private suspend fun performBidirectionalSync(force: Boolean) {
        if (activeProfileId?.let { ownServers.awaitOf(it) } != true) {
            Log.d(TAG) { "skipping watch sync: no active profile, or another one by now" }
            return
        }
        if (bidirectionalPassGeneration != null) {
            if (bidirectionalPassGeneration != profileGeneration || !bidirectionalPassServers.containsAll(clients.onlineClients.keys)) {
                rerunRequested = true
            }
            Log.d(TAG) { "bidirectional sync already in progress, skipping" }
            return
        }
        val online = clients.onlineClients.keys.toSet()
        if (online.isEmpty()) {
            Log.d(TAG) { "skipping watch sync: no connected servers yet" }
            return
        }
        val generation = profileGeneration
        bidirectionalPassGeneration = generation
        bidirectionalPassServers = online
        try {
            syncPendingItems()
            if (generation != profileGeneration) return
            val last = lastPull
            if (!force && last != null && last.elapsedNow() < minSyncInterval && lastPullServers.containsAll(online)) {
                Log.d(TAG) { "skipping server pull: last one ${last.elapsedNow()} ago" }
                return
            }
            syncWatchStatesFromServer()
            if (generation == profileGeneration) {
                lastPull = timeSource.markNow()
                lastPullServers = online
            }
        } finally {
            bidirectionalPassGeneration = null
            bidirectionalPassServers = emptySet()
            if (rerunRequested) {
                rerunRequested = false
                launchBidirectionalSync(force = true)
            }
        }
    }

    /**
     * A terminal mark landed, so a position still queued for the item would rewrite the resume position the mark
     * cleared (on MediaBrowser pinning it to Continue Watching). One the server acknowledged also supersedes the item's
     * queued marks, and an unwatched one its finished playbacks: replaying one would undo it. A watched one leaves those,
     * each a play of its own. The actions are those of the user the event came from. A queued mark replaced the item's
     * earlier actions as it was queued: what is there now is newer.
     */
    private suspend fun discardSuperseded(event: WatchStateEvent) {
        if (event.patchId?.offlineRevision != null) return
        val serverId = event.serverId
        val itemId = event.itemId
        val profileId = activeProfileId
        val generation = profileGeneration
        try {
            val eventScopeId = resolveActiveClientScopeId(serverId, event.cacheServerId)
            val clientScopeId = eventScopeId ?: clientScopeIdForItem(serverId, itemId, owner(serverId))
            if (eventScopeId == null && generation != profileGeneration) return
            val removed = queue.deleteSuperseded(
                profileId, serverId, clientScopeId, itemId,
                marks = event.serverAcknowledged,
                finished = event.serverAcknowledged && event.changeType == WatchStateChangeType.UNWATCHED,
            )
            if (removed > 0) Log.d(TAG) { "dropped $removed superseded queued action(s) for $serverId:$itemId" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "failed to drop superseded queued actions for $serverId:$itemId" }
        }
    }

    /**
     * The scope a new action of [owner]'s for the item is queued under: its scoped client's, else the download's (a Plex
     * profile scope rewritten to the owner's, since actions are user-owned).
     */
    private suspend fun clientScopeIdForItem(serverId: ServerId, itemId: String, owner: ProgressOwner): String? {
        owner.clientScopeId?.let { return it }
        val profileId = owner.profileId
        val downloaded = resolveActiveClientScopeId(serverId, downloads.downloadedClientScopeId(profileId, buildGlobalKey(serverId, itemId)))
        if (downloaded != null && isPlexProfileScopeId(downloaded) && !profileId.isNullOrEmpty()) return PlexProfileScopeId.of(serverId, profileId).value
        return downloaded
    }

    /**
     * The client an action replays through: exactly its queued scope's (none bound: wait). An unscoped action never
     * replays through a user-scoped MediaBrowser client, which could be another user's.
     */
    private fun replayTarget(action: OfflineWatchAction): ReplayTarget? {
        val scopeId = resolveActiveClientScopeId(action.serverId, action.clientScopeId)
        if (scopeId != null) return clients.clientByScope(scopeId)?.let { ReplayTarget(it, scopeId) }
        val client = clients.client(action.serverId) ?: return null
        if (client.backend.usesMediaBrowserApi && client.cacheServerId != action.serverId.value) {
            Log.w(TAG) { "refusing to sync unscoped MediaBrowser action ${action.rowId} for ${action.globalKey}: no queued client scope" }
            return null
        }
        return ReplayTarget(client, action.clientScopeId)
    }

    private fun onlineClientFor(pullScope: PullScope): MediaBackend? {
        val scopeId = pullScope.clientScopeId
        val client = if (!scopeId.isNullOrEmpty()) clients.clientByScope(scopeId) else clients.client(pullScope.serverId)
        if (client == null || !clients.isClientOnline(pullScope.serverId, scopeId)) {
            Log.d(TAG) { "no online client for ${pullScope.serverId} scope $scopeId, skipping" }
            return null
        }
        return client
    }

    private fun activeScopeForServer(serverId: ServerId): String? = resolveActiveClientScopeId(serverId, clients.client(serverId)?.cacheServerId)

    private fun activeScopeForGlobalKey(globalKey: String): String? = parseGlobalKey(globalKey)?.let { activeScopeForServer(it.first) }

    private suspend fun adoptLegacyActionsForActiveProfile() {
        val profileId = activeProfileId
        if (!profileId.isNullOrEmpty()) adoptLegacyActions(profileId, availableProfileCount)
    }

    private suspend fun adoptLegacyActions(profileId: String, availableProfileCount: Int?) {
        if (!legacyAdoptedProfiles.add(profileId)) return
        if (availableProfileCount != 1) {
            legacyAdoptedProfiles.remove(profileId)
            return
        }
        try {
            queue.adoptLegacyActions(profileId)
        } catch (e: CancellationException) {
            legacyAdoptedProfiles.remove(profileId)
            throw e
        } catch (e: Exception) {
            legacyAdoptedProfiles.remove(profileId)
            Log.w(TAG, e) { "failed to adopt legacy offline watch actions for $profileId" }
        }
    }

    private class ReplayTarget(val client: MediaBackend, val clientScopeId: String?)

    private data class PullScope(val serverId: ServerId, val clientScopeId: String?)

    companion object {
        /**
         * Refused attempts after which an action stops replaying on its own; it stays queued, counted in
         * [unsyncedCount], until the user retries or discards it.
         */
        const val MAX_SYNC_ATTEMPTS = 5

        val DESKTOP_MIN_SYNC_INTERVAL: Duration = 2.minutes

        /** How far a server's clock may be ahead of this device's for a play stamped by a replay to be known as it. */
        private val REPLAY_CLOCK_TOLERANCE = 1.minutes

        /** The downloads a pull asks a server for at once. */
        private const val PULL_CHUNK_SIZE = 50
        private const val DEFAULT_WATCHED_THRESHOLD_PERCENT = 90

        /** The generation of a [ProgressOwner] of a profile not active: never the current one. */
        private const val OTHER_PROFILE = -1
        private const val TAG = "OfflineWatchSync"
    }
}
