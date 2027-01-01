package com.edde746.plezy.servers

import com.edde746.plezy.backend.ApiCacheStore
import com.edde746.plezy.backend.BackendCache
import com.edde746.plezy.backend.FakeMediaBackend
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.PlaybackReportMetadata
import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.db.Offline_watch_progress
import com.edde746.plezy.data.testData
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.model.WatchedRule
import kotlin.time.Duration
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.job
import kotlinx.coroutines.test.TestScope

/** The queue of offline watch actions, in an in-memory database whose work runs where it is called. */
internal fun offlineWatchData(): LocalData = testData(dispatcher = Dispatchers.Unconfined)

/** An [offlineWatchData] queue whose database closes as the test ends. */
private fun TestScope.offlineWatchQueue(): OfflineWatchQueue {
    val data = offlineWatchData()
    backgroundScope.coroutineContext.job.invokeOnCompletion { data.close() }
    return data.offlineWatch
}

/** Every queued action's row, in queue order. */
internal val LocalData.queuedWatchRows: List<Offline_watch_progress>
    get() = db.database.offlineWatchQueries.selectPending().executeAsList()

/** The newest queued action of [globalKey], any profile's. */
internal suspend fun OfflineWatchQueue.latest(globalKey: String): OfflineWatchAction? = actionsForKeys(setOf(globalKey), profileId = null)[globalKey]?.first()

/** The offline watch sync over fakes, on the test's scope and time, without a server's watched threshold. */
internal fun TestScope.offlineWatchSync(
    notifier: WatchStateNotifier,
    clients: WatchClients = FakeWatchClients(),
    offlineMode: OfflineModeSource = ToggleOfflineMode(),
    trackers: ProfileTrackerWatchMarks = RecordingTrackers(),
    queue: OfflineWatchQueue = offlineWatchQueue(),
    downloads: OfflineWatchDownloads = FakeOfflineWatchDownloads(),
    cachedThresholdPercent: () -> Int? = { null },
    minSyncInterval: Duration = Duration.ZERO,
    forceSyncOnResume: Boolean = false,
    ownServers: OwnServers = FakeOwnServers(),
    boundConnections: (suspend (String) -> Set<String>)? = null,
) = OfflineWatchSyncService(
    queue, downloads, clients, notifier, trackers,
    thresholds = object : WatchedThresholdSource {
        override fun reportsServerThreshold(client: MediaBackend): Boolean = false
        override fun cachedPercent(serverId: ServerId): Int? = cachedThresholdPercent()
    },
    offlineMode = offlineMode,
    ownServers = ownServers,
    scope = backgroundScope,
    minSyncInterval = minSyncInterval,
    forceSyncOnResume = forceSyncOnResume,
    // Unless given, every user a profile's rows name is a connection of its.
    boundConnections = boundConnections ?: { profileId -> queue.pendingActions(profileId).mapNotNullTo(mutableSetOf()) { it.clientScopeId } },
    timeSource = testScheduler.timeSource,
)

/** Watch marks of [profileId] through [clients], queued by [offlineWatchSync] while [offlineMode] is offline; [downloads] are the profile's. */
internal fun TestScope.watchActions(
    notifier: WatchStateNotifier,
    clients: WatchClients = FakeWatchClients(),
    offlineMode: OfflineModeSource = ToggleOfflineMode(),
    trackers: TrackerWatchMarks = RecordingTrackers(),
    queue: OfflineWatchQueue = offlineWatchQueue(),
    downloads: OfflineWatchDownloads = FakeOfflineWatchDownloads(),
    profileId: String? = null,
): WatchActions {
    val everyProfile = object : ProfileTrackerWatchMarks {
        override fun forProfile(profileId: String): TrackerWatchMarks = trackers

        override fun forServerChanges(profileId: String): TrackerWatchMarks = trackers
    }
    val sync = offlineWatchSync(notifier, clients, offlineMode, everyProfile, queue, downloads)
    sync.setActiveProfileId(profileId)
    val offlineWatch = OfflineWatchProvider(sync, downloads, notifier, backgroundScope, { SpecialsOrdering.SPECIALS_LAST }, { false })
    return WatchActions(clients, offlineMode, offlineWatch, notifier, trackers, backgroundScope)
}

internal class FakeOfflineWatchDownloads : OfflineWatchDownloads {
    val clientScopes = mutableMapOf<String, String>()
    val owned = mutableMapOf<String, MutableList<DownloadedWatchItem>>()
    val episodesByShow = mutableMapOf<String, List<MediaItem>>()
    val metadataByKey = mutableMapOf<String, MediaItem>()
    val removable = mutableSetOf<String>()
    val deleted = mutableListOf<String>()

    fun own(profileId: String, item: DownloadedWatchItem) {
        owned.getOrPut(profileId) { mutableListOf() } += item
    }

    /** The scope a profile owns a download as, where it isn't the download's own ([clientScopes]). */
    val ownerScopes = mutableMapOf<Pair<String?, String>, String>()

    /** Downloads a profile owns no copy of any more, though their record remains. */
    val notOwned = mutableSetOf<Pair<String?, String>>()

    override suspend fun downloadedClientScopeId(profileId: String?, globalKey: String): String? =
        if (profileId to globalKey in notOwned) null else ownerScopes[profileId to globalKey] ?: clientScopes[globalKey]
    override suspend fun ownedDownloads(profileId: String): List<DownloadedWatchItem> = owned[profileId].orEmpty()
    override suspend fun downloadedEpisodesForShow(showGlobalKey: String): List<MediaItem> = episodesByShow[showGlobalKey].orEmpty()
    override suspend fun isDownloaded(globalKey: String): Boolean = globalKey in metadataByKey
    override suspend fun downloadedEpisodes(profileId: String?, serverId: ServerId, containerId: String): List<String> =
        metadataByKey.values.filter { it.isEpisode && it.serverId == serverId.value && (it.grandparentId == containerId || it.parentId == containerId) }.map { it.id }
    override suspend fun metadata(globalKey: String): MediaItem? = metadataByKey[globalKey]
    override suspend fun deleteWatchedDownload(globalKey: String, profileId: String?) {
        if (removable.remove(globalKey)) deleted += globalKey
    }
}

/** Bound clients: the last one registered for a server is its active client; each client is online on its own. */
internal class FakeWatchClients : WatchClients {
    private val registered = mutableListOf<MediaBackend>()
    private val offlineScopes = mutableSetOf<String>()

    fun register(client: MediaBackend, online: Boolean = true) {
        registered.remove(client)
        registered += client
        if (online) offlineScopes.remove(client.cacheServerId) else offlineScopes += client.cacheServerId
    }

    fun unregister(client: MediaBackend) {
        registered.remove(client)
    }

    override fun client(serverId: ServerId): MediaBackend? = registered.lastOrNull { it.serverId == serverId }
    override fun clientByScope(clientScopeId: String): MediaBackend? = registered.lastOrNull { it.cacheServerId == clientScopeId }
    override val onlineClients: Map<ServerId, MediaBackend>
        get() = registered.filter { it.cacheServerId !in offlineScopes }.associateBy { it.serverId }

    override fun isClientOnline(serverId: ServerId, clientScopeId: String?): Boolean {
        val client = if (clientScopeId.isNullOrEmpty()) client(serverId) else clientByScope(clientScopeId)
        return client != null && client.cacheServerId !in offlineScopes
    }
}

/** Every profile's servers are its own, but while [binding] is held. */
internal class FakeOwnServers : OwnServers {
    var binding: CompletableDeferred<Unit>? = null

    override fun areOf(profileId: String): Boolean = binding?.isCompleted != false

    override suspend fun awaitOf(profileId: String): Boolean {
        binding?.await()
        return true
    }
}

internal class ToggleOfflineMode(offline: Boolean = false) : OfflineModeSource {
    override val isOffline = MutableStateFlow(offline)
}

/** Records every mark, the active profile's and each profile's ([forProfile]) alike. */
internal class RecordingTrackers : TrackerWatchMarks, ProfileTrackerWatchMarks {
    val marks = mutableListOf<Pair<String, Boolean>>()

    /** The marks made of changes seen on the server. */
    val serverChanges = mutableListOf<Pair<String, Boolean>>()

    override suspend fun mark(item: MediaItem, client: MediaBackend, watched: Boolean) {
        marks += item.id to watched
    }

    override fun forProfile(profileId: String): TrackerWatchMarks = this

    override fun forServerChanges(profileId: String) = TrackerWatchMarks { item, _, watched -> serverChanges += item.id to watched }
}

internal class FakeBackendCache : BackendCache {
    val metadata = mutableMapOf<String, MediaItem>()
    val applied = mutableListOf<String>()
    override val store: ApiCacheStore get() = throw AssertionError("FakeBackendCache.store")
    override suspend fun getMetadata(cacheServerId: String, itemId: String): MediaItem? = metadata["$cacheServerId|$itemId"]
    override suspend fun pinForOffline(cacheServerId: String, itemId: String) = throw AssertionError("pinForOffline")
    override suspend fun deleteForItem(cacheServerId: String, itemId: String) = throw AssertionError("deleteForItem")
    override suspend fun applyWatchState(cacheServerId: String, itemId: String, isWatched: Boolean, viewOffsetMs: Long?, lastViewedAt: Long?, viewedLeafCount: Int?) {
        applied += "$cacheServerId|$itemId|$isWatched"
    }
    override suspend fun getAllPinnedMetadata(cacheServerIds: Set<String>?): Map<String, MediaItem> = throw AssertionError("getAllPinnedMetadata")
}

/** A client that records what replays write: started and stopped reports, play states and marks. */
internal class RecordingBackend(serverId: String, backend: BackendKind, scopeId: String? = null) : FakeMediaBackend(serverId, backend, scopeId = scopeId) {
    data class Report(val itemId: String, val positionMs: Long, val durationMs: Long?, val report: PlaybackReportMetadata? = null)
    data class PlayState(val itemId: String, val positionMs: Long, val played: Boolean, val lastPlayedAt: Instant)

    val started = mutableListOf<Report>()
    val stopped = mutableListOf<Report>()
    val playStates = mutableListOf<PlayState>()
    val watched = mutableListOf<String>()
    val unwatched = mutableListOf<String>()

    init {
        marksWatchedOnPlaybackStopped = backend == BackendKind.JELLYFIN
        if (backend.usesMediaBrowserApi) rule = WatchedRule.MediaBrowser.JELLYFIN
        items = { id -> MediaItem(id = id, backend = backend, kind = MediaKind.MOVIE, serverId = serverId) }
        markWatchedHandler = { watched += it.id }
        markUnwatchedHandler = { unwatched += it.id }
        playbackStartedHandler = { id, position, duration -> started += Report(id, position.inWholeMilliseconds, duration?.inWholeMilliseconds) }
        playbackStoppedHandler = { id, position, duration: Duration?, report -> stopped += Report(id, position.inWholeMilliseconds, duration?.inWholeMilliseconds, report) }
        writePlayStateHandler = { item, position, played, at -> playStates += PlayState(item.id, position.inWholeMilliseconds, played, at) }
        cacheHandle = FakeBackendCache()
    }
}
