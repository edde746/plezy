package com.edde746.plezy.plex

import com.edde746.plezy.backend.BackendCache
import com.edde746.plezy.backend.DownloadArtworkSpec
import com.edde746.plezy.backend.DownloadResolution
import com.edde746.plezy.backend.DownloadScrubPreview
import com.edde746.plezy.backend.DownloadTranscoding
import com.edde746.plezy.backend.ExternalIdLookup
import com.edde746.plezy.backend.ExternalPlaybackTarget
import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.backend.HubFetchDiagnostics
import com.edde746.plezy.backend.ItemWithOnDeck
import com.edde746.plezy.backend.LibraryEventChannel
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaDeletionPermission
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.backend.PlaybackInitializationOptions
import com.edde746.plezy.backend.PlaybackInitializationResult
import com.edde746.plezy.backend.PlaybackReportMetadata
import com.edde746.plezy.backend.ScrubPreviewSource
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.backend.net.FailoverHttpClient
import com.edde746.plezy.backend.net.MediaServerHttpClient
import com.edde746.plezy.backend.net.MediaServerResponse
import com.edde746.plezy.backend.net.throwIfHttpError
import com.edde746.plezy.livetv.LiveTvSupport
import com.edde746.plezy.log.Log
import com.edde746.plezy.log.LogRedaction
import com.edde746.plezy.model.ArtistDiscographyGroup
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.CollectionMembership
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.ExternalSeasonRef
import com.edde746.plezy.model.LibraryFilterResult
import com.edde746.plezy.model.LibraryGenre
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.LibraryQuery
import com.edde746.plezy.model.Lyrics
import com.edde746.plezy.model.MediaFileInfo
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.model.MediaPerson
import com.edde746.plezy.model.MediaPersonDetails
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.model.MediaSourceInfo
import com.edde746.plezy.model.PlaybackExtras
import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.WatchedRule
import com.edde746.plezy.model.flexBoolOrNull
import com.edde746.plezy.servers.childScope
import com.edde746.plezy.servers.withContextReleasingUntaken
import io.ktor.client.HttpClient
import com.edde746.plezy.servers.PlexProfileScopeId
import com.edde746.plezy.backend.MediaServerUrlException
import com.edde746.plezy.servers.PlexClientEvents
import com.edde746.plezy.servers.PlexServerClient
import com.edde746.plezy.servers.PlexTvUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlin.concurrent.Volatile
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.TimeSource

/**
 * What a Plex client reads from the rest of the app: the device's decode capabilities and the playback settings. The
 * app graph wires it; tests pass plain values.
 */
data class PlexClientEnvironment(
    /** The device's transcode target codecs, ranked best first (`av1`, `hevc`, `h264`, …). */
    val transcodeVideoCodecIds: () -> List<String> = { listOf("h264") },
    /** Whether the user refused [codec] (a source codec id such as `hevc`) in the settings. */
    val isVideoCodecRefused: (codec: String?) -> Boolean = { false },
    /** Setting: a preset that already covers the source plays the file itself. */
    val directPlayCoveredQuality: () -> Boolean = { true },
    /** Mirrors the server's watched threshold (percent) into the per-server setting. */
    val onWatchedThresholdChanged: (serverId: ServerId, percent: Int) -> Unit = { _, _ -> },
    /** Setting: where Specials go in a client-built episode queue. */
    val specialsOrdering: () -> SpecialsOrdering = { SpecialsOrdering.RESPECT_SERVER },
)

/**
 * A connection probe's outcome; [transcoderVideo] is the root container's flag, null when unknown; [allowMediaDeletion]
 * its Allow media deletion switch (left out while off), null without a JSON root.
 */
data class ConnectionTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val error: String? = null,
    val transcoderVideo: Boolean? = null,
    val allowMediaDeletion: Boolean? = null,
)

/**
 * A failed connection probe's [ConnectionTestResult.error]: its kind, the class of the error underneath (the DNS, TLS
 * or socket failure) when there is one, its message and its HTTP status.
 */
internal fun MediaServerHttpException.connectionTestError(): String {
    val label = when (type) {
        MediaServerHttpErrorType.CONNECTION_TIMEOUT -> "Connection timeout"
        MediaServerHttpErrorType.RECEIVE_TIMEOUT -> "Receive timeout"
        MediaServerHttpErrorType.CONNECTION_ERROR -> "Connection error"
        else -> type.name.lowercase()
    }
    val parts = listOfNotNull(label, cause?.let { it::class.simpleName }, message?.trim()?.takeIf { it.isNotEmpty() })
    return parts.joinToString(": ") + (statusCode?.let { " (HTTP $it)" } ?: "")
}

/** A live-TV EPG provider `/media/providers` advertises. */
data class PlexEpgProvider(val identifier: String, val gridEndpoint: String, val id: String?)

internal data class PlexMediaProviders(
    val libraries: List<MediaLibrary> = emptyList(),
    val epg: List<PlexEpgProvider> = emptyList(),
    val homeHubKey: String? = null,
    val promotedHubKey: String? = null,
    val continueWatchingHubKey: String? = null,
)

/**
 * What a [PlexClient] acts as: its request configuration (endpoint, token and language, so its headers), the
 * providers read under that token and its authentication session.
 */
internal data class PlexClientState(
    val config: PlexConfig,
    val providers: PlexMediaProviders,
    val authSession: Any,
)

/**
 * One Plex Media Server for one Plezy profile, for as long as it is held ([forProfile] makes the next profile's).
 * Requests go through [http], a [FailoverHttpClient] over the server's prioritized endpoints: a failover candidate is
 * validated unauthenticated against `/identity` (its machine identifier must be [serverId]) before the token reaches
 * it. The [MediaBackend] members live in this package's `PlexClient*.kt` files, grouped by area.
 *
 * Every suspend member runs on [requests], which runs one of them at a time and takes up another while one waits for
 * its server: the client's requests and its own state stay off its caller's thread. The caller resumes with the
 * result, and before that for each callback the member takes. A member maps an answer's rows on [mapping], off
 * [requests], so one member's long answer doesn't keep the others waiting: a mapping reads nothing of the client that
 * changes. Both in place by default. What the client acts as is one [PlexClientState], replaced whole on [requests]: a
 * reader on any thread sees one of them, never parts of two. Background work (the library-event socket, the
 * preference read) runs in a child of [appScope], on its thread (the app's main thread); [close] ends it.
 */
class PlexClient internal constructor(
    config: PlexConfig,
    override val serverId: ServerId,
    val profileScopeId: PlexProfileScopeId,
    @Volatile override var serverName: String?,
    internal val httpClient: HttpClient,
    override val cache: PlexApiCache,
    internal val environment: PlexClientEnvironment = PlexClientEnvironment(),
    prioritizedEndpoints: List<String> = emptyList(),
    private val events: PlexClientEvents? = null,
    private val appScope: CoroutineScope,
    private val requests: CoroutineContext = EmptyCoroutineContext,
    private val mapping: CoroutineContext = EmptyCoroutineContext,
    providers: PlexMediaProviders = PlexMediaProviders(),
    private val networkClassOf: (url: String) -> PlexNetworkClass = { PlexNetworkClass.UNKNOWN },
) : PlexServerClient, MediaDeletionPermission, DownloadTranscoding {
    @Volatile
    private var state = PlexClientState(config, providers, Any())

    val config: PlexConfig get() = state.config

    internal val providers: PlexMediaProviders get() = state.providers

    override val token: String? get() = config.token

    /**
     * The plex.tv identity this client's cloud calls (Live TV favorites, Discover) run as: the active Home user's, whose
     * token is a plex.tv token as well as this server's. Null until bound.
     */
    @Volatile
    var plexTvUser: PlexTvUser? = null
        private set

    override fun bindPlexTvUser(user: PlexTvUser) {
        plexTvUser = user
    }

    override val baseUrl: String get() = http.baseUrl

    /** The transcoder's `location` for the endpoint in use: `wan` on a remote or relay endpoint, else `lan`. */
    internal val transcodeLocation: String
        get() = when (networkClassOf(baseUrl)) {
            PlexNetworkClass.REMOTE, PlexNetworkClass.RELAY -> "wan"
            PlexNetworkClass.LOCAL, PlexNetworkClass.UNKNOWN -> "lan"
        }

    override val backend: BackendKind get() = BackendKind.PLEX

    override val authenticationSessionId: Any get() = state.authSession

    override val cacheServerId: String get() = profileScopeId.value

    /** Runs a member on [requests]: its caller resumes with the result. */
    internal suspend fun <T> onRequests(block: suspend CoroutineScope.() -> T): T = withContext(requests, block)

    /** Maps an answer's rows on [mapping]: [block] reads nothing of the client that changes. */
    internal suspend fun <T> onMapping(block: suspend CoroutineScope.() -> T): T = withContext(mapping, block)

    /** [onRequests] for a result that owns something on the server: one its caller never takes goes to [release]. */
    internal suspend fun <T> onRequestsReleasingUntaken(release: suspend (T) -> Unit, block: suspend CoroutineScope.() -> T): T =
        withContextReleasingUntaken(requests, scope, release, block)

    internal val scope = appScope.childScope()

    /** The external-id lookup of the authentication session it serves; read and replaced on [requests]. */
    private var externalIds: Pair<Any, ExternalIdLookup>? = null

    /**
     * The external-id lookup of the authentication session the client acts in now, with that session's headers: a new
     * token starts a new one.
     */
    internal fun externalIdLookup(): ExternalIdLookup {
        val session = state.authSession
        externalIds?.takeIf { it.first === session }?.let { return it.second }
        val context = captureRequestContext()
        return ExternalIdLookup(scope, { cachedExternalIdsImpl(it, context) }) { itemIds ->
            onRequests { fetchExternalIdsImpl(itemIds, context) }
        }.also { externalIds = session to it }
    }

    init {
        // Before any request: the first probe's URL and token never reach a log line verbatim.
        LogRedaction.registerServer(config.baseUrl, config.token)
        registerServerHosts(prioritizedEndpoints)
    }

    internal val http: FailoverHttpClient = FailoverHttpClient(
        http = httpClient,
        baseUrl = config.baseUrl,
        defaultHeaders = config.headers,
        logLabel = "Plex",
        prioritizedEndpoints = prioritizedEndpoints,
        onEndpointSwitch = { url, persist -> handleEndpointSwitch(url, persist) },
        onAllEndpointsExhausted = events?.let { it::onAllEndpointsExhausted },
        onRequestRefused = events?.let { it::onRequestRefused },
        validateCandidate = { validateFailoverCandidate(it) },
    )

    /**
     * The subtitle last stored per part since the part's row was read from the server: the row's `selected` flags are
     * older. Read and written on [requests].
     */
    internal val storedSubtitlePicks = HashMap<Int, Int>()

    // Transcoder capability: null until probed. Concurrent callers share one probe.
    @Volatile
    private var transcoderVideo: Boolean? = null
    private var transcoderProbe: Deferred<Boolean>? = null

    /** Server preferences from `/:/prefs` (empty until fetched). */
    @Volatile
    var serverPrefs: Map<String, JsonElement> = emptyMap()
        internal set

    /** True once `/:/prefs` answered: [watchedRule] then reflects the server's settings. */
    val hasServerPrefs: Boolean get() = serverPrefs.isNotEmpty()

    /** The server's Allow media deletion switch as last read (the connection race, [fetchMediaDeletionAllowed]); null before an answer. */
    @Volatile
    internal var mediaDeletionAllowed: Boolean? = null

    /** `LibraryVideoPlayedThreshold` (number or numeric string), else 90. */
    val watchedThresholdPercent: Int get() = serverPrefs["LibraryVideoPlayedThreshold"].flexInt() ?: 90

    /** `LibraryVideoPlayedAtBehaviour`, else the server's default (the earlier of the threshold and the first credits). */
    val watchedPlayedAt: WatchedRule.Plex.PlayedAt get() = WatchedRule.Plex.PlayedAt.of(serverPrefs["LibraryVideoPlayedAtBehaviour"].flexInt())

    override suspend fun watchedRule(itemId: String): WatchedRule = onRequests { watchedRuleImpl(itemId) }

    /** The stop report never marks played on Plex: the caller scrobbles past the server's rule itself. */
    override val marksWatchedOnPlaybackStopped: Boolean get() = false

    /** Offline progress replays as a timeline report ([PlaybackReportMetadata.offlineReplay]). */
    override suspend fun writePlayState(item: MediaItem, position: Duration, played: Boolean, lastPlayedAt: Instant) =
        throw UnsupportedOperationException("Plex replays offline progress as a timeline report.")

    override val capabilities: ServerCapabilities
        get() {
            val canTranscode = transcoderVideo ?: true
            return ServerCapabilities.PLEX.copy(videoTranscoding = canTranscode, downloadTranscoding = canTranscode)
        }

    override val streamHeaders: Map<String, String> get() = config.headers

    override fun authorizeDownloadUrl(url: String): String = http.onCurrentEndpoint(url)?.let { withPlexToken(it, config.token) } ?: url

    override val liveTv: LiveTvSupport = PlexLiveTvSupport(this)

    override fun close() {
        scope.cancel()
        http.close()
    }

    // Requests.

    /** GET with endpoint failover; any status but a 2xx throws. */
    internal suspend fun getWithFailover(
        path: String,
        query: Map<String, Any?>? = null,
        headers: Map<String, String>? = null,
        timeout: Duration? = null,
        allowEndpointFailover: Boolean = true,
    ): MediaServerResponse {
        val response = http.get(path, query, headers, timeout, allowEndpointFailover = allowEndpointFailover)
        throwIfHttpError(response)
        return response
    }

    /** POST with endpoint failover, for the replay-safe mutations only (play queue creation). */
    internal suspend fun postWithFailover(path: String, query: Map<String, Any?>? = null): MediaServerResponse {
        val response = http.post(path, query, allowEndpointFailover = true)
        throwIfHttpError(response)
        return response
    }

    /**
     * The headers a call's requests go out under, the token the URLs it hands out carry and the cache scope its
     * answers are stored in, read from one [state].
     */
    internal data class RequestContext(val cacheServerId: String, val headers: Map<String, String>, val token: String?)

    internal fun captureRequestContext(): RequestContext = state.let { RequestContext(cacheServerId, it.config.headers, it.config.token) }

    /** The absolute URL of a server [path] on the current endpoint, token appended. */
    internal fun absoluteUrl(path: String): String = withPlexToken(http.baseUrl.trimEnd('/') + path, config.token)

    // Endpoints.

    /**
     * Requests fail over on any thread; the endpoint is committed on [requests], like every change of [state], and a
     * cancelled request commits it all the same: the one that puts a failed-over client back on its preferred endpoint.
     */
    private suspend fun handleEndpointSwitch(newBaseUrl: String, persist: Boolean) {
        withContext(requests + NonCancellable) {
            if (config.baseUrl != newBaseUrl) {
                state = state.copy(config = config.copy(baseUrl = newBaseUrl))
                http.baseUrl = newBaseUrl
            }
        }
        if (persist) events?.onEndpointChanged(newBaseUrl)
    }

    /**
     * A failover candidate is used only when an unauthenticated `GET {candidate}/identity` answers 200 with this
     * server's machine identifier: the token never goes to an endpoint that turned out to be another server.
     */
    private suspend fun validateFailoverCandidate(candidateBaseUrl: String): Boolean =
        probePlexIdentity(httpClient, candidateBaseUrl, serverId.value, MediaServerTimeouts.CONNECTION_RACE, MediaServerTimeouts.CONNECTION_RACE) is
            PlexIdentityProbe.Match

    /** Replaces the failover list; with [switchToFirst], moves (and persists) to its first endpoint. */
    override suspend fun updateEndpointPreferences(endpoints: List<String>, switchToFirst: Boolean) {
        registerServerHosts(endpoints)
        onRequests {
            if (http.endpoints.isEmpty() || endpoints.isEmpty()) return@onRequests
            val target = if (switchToFirst) endpoints.first() else config.baseUrl
            http.resetEndpoints(endpoints, currentBaseUrl = target)
            if (switchToFirst && target != config.baseUrl) handleEndpointSwitch(target, persist = true)
        }
    }

    /** The app language changed: hub titles and generic names come back localized. No-op when unchanged. */
    override suspend fun applyLanguage(languageCode: String) = onRequests {
        if (config.languageCode == languageCode) return@onRequests
        state = state.copy(config = config.copy(languageCode = languageCode))
        http.defaultHeaders = config.headers
    }

    private var tokenGeneration = 0

    /**
     * Moves the client to [token], with the providers read under it ([providersUnder]). A newer overlapping update
     * wins: an older one returns false without changing anything. Another token installs a new
     * [authenticationSessionId]; re-applying the current one keeps it.
     */
    override suspend fun applyToken(token: String): Boolean = onRequests {
        val generation = ++tokenGeneration
        val found = try {
            providersUnder(token)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation != tokenGeneration) return@onRequests false
            throw e
        }
        if (generation != tokenGeneration) return@onRequests false
        state = PlexClientState(config.copy(token = token), found, if (config.token != token) Any() else state.authSession)
        http.defaultHeaders = config.headers
        if (!hasServerPrefs) scope.launch { fetchServerPrefs() }
        true
    }

    override suspend fun forProfile(token: String, profileScopeId: PlexProfileScopeId, events: PlexClientEvents): PlexServerClient =
        onRequestsReleasingUntaken(PlexClient::close) {
            val found = providersUnder(token)
            val other = PlexClient(
                config.copy(token = token), serverId, profileScopeId, serverName, httpClient, cache, environment, http.endpoints, events, appScope,
                requests, mapping, found, networkClassOf,
            )
            other.transcoderVideo = transcoderVideo
            other.mediaDeletionAllowed = mediaDeletionAllowed
            other.serverPrefs = serverPrefs
            if (transcoderVideo == null) other.scope.launch { other.serverSupportsVideoTranscoding() }
            // The server can have kept its preferences from this client's user.
            if (!hasServerPrefs) other.scope.launch { other.fetchServerPrefs() }
            other
        }

    /**
     * The providers read under [token], none when that fails, once the root under it answered with this server's
     * machine identifier (else [MediaServerUrlException]).
     */
    private suspend fun providersUnder(token: String): PlexMediaProviders {
        val headers = config.copy(token = token).headers
        val response = getWithFailover("/", headers = headers, timeout = MediaServerTimeouts.PLEX_PROBE)
        if (response.data.mediaContainer()?.get("machineIdentifier").scalarString() != serverId.value) {
            throw MediaServerUrlException("Plex profile token resolved to an unexpected server identity")
        }
        return try {
            fetchMediaProviders(headers)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Provider discovery under a new token failed; going on without providers" }
            PlexMediaProviders()
        }
    }

    // Server state.

    /** Reads the providers again; an answer read under a token replaced meanwhile is dropped. */
    internal suspend fun refreshMediaProviders() {
        val session = state.authSession
        val found = fetchMediaProviders()
        if (state.authSession === session) state = state.copy(providers = found)
    }

    /** Discovers libraries, hub keys and EPG providers; a failure leaves the `/library/sections` fallback. */
    internal suspend fun initMediaProviders() = onRequests {
        val found = try {
            fetchMediaProviders()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Failed to fetch /media/providers, falling back to /library/sections" }
            PlexMediaProviders()
        }
        state = state.copy(providers = found)
    }

    override suspend fun checkHealth(): HealthStatus = try {
        onRequests {
            // A dead pooled socket after a device sleep times out silently: the in-place retry keeps a reachable server online.
            val response = http.get("/", timeout = MediaServerTimeouts.PLEX_PROBE, retryTimeoutInPlace = true)
            throwIfHttpError(response)
            // Anything else is not the server: a captive portal's or a proxy's page comes with a 200 too.
            if (response.data is JsonObject) HealthStatus.ONLINE else HealthStatus.OFFLINE
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: MediaServerHttpException) {
        when (e.statusCode) {
            401 -> HealthStatus.AUTH_ERROR
            403 -> HealthStatus.ACCESS_DENIED
            else -> HealthStatus.OFFLINE
        }
    } catch (e: Exception) {
        HealthStatus.OFFLINE
    }

    /**
     * Whether the server transcodes video: the root container's `transcoderVideo`, probed once (5 s) and cached for the
     * client's life. Unknown values and failures read as true (fail open).
     */
    suspend fun serverSupportsVideoTranscoding(): Boolean = transcoderVideo ?: onRequests { probeVideoTranscoding() }

    private suspend fun probeVideoTranscoding(): Boolean {
        transcoderVideo?.let { return it }
        val pending = transcoderProbe ?: CompletableDeferred<Boolean>().also { deferred ->
            transcoderProbe = deferred
            try {
                val response = http.get("/", timeout = 5.seconds)
                deferred.complete(parseTranscoderVideo(response.data.mediaContainer()?.get("transcoderVideo")) ?: true)
            } catch (e: CancellationException) {
                transcoderProbe = null
                deferred.cancel()
                throw e
            } catch (e: Exception) {
                deferred.complete(true)
            }
        }
        return pending.await().also { transcoderVideo = it }
    }

    internal fun seedTranscoderVideo(value: Boolean) {
        transcoderVideo = value
    }

    // MediaBackend members, implemented in the PlexClient*.kt files.

    override fun createLibraryEventChannel(): LibraryEventChannel? = createLibraryEventChannelImpl()

    override suspend fun fetchLibraries(refresh: Boolean): List<MediaLibrary> = onRequests { fetchLibrariesImpl(refresh) }

    override suspend fun fetchLibraryPagedContent(libraryId: String, query: LibraryQuery, libraryKind: MediaKind?): LibraryPage<MediaItem> =
        onRequests { fetchLibraryPagedContentImpl(libraryId, query, libraryKind) }

    override suspend fun fetchLibraryFiltersWithValues(libraryId: String, libraryKind: MediaKind?): LibraryFilterResult =
        onRequests { fetchLibraryFiltersWithValuesImpl(libraryId, libraryKind) }

    override suspend fun fetchSortOptions(libraryId: String, libraryType: String?): List<MediaSort> = onRequests { fetchSortOptionsImpl(libraryId, libraryType) }

    override suspend fun fetchLibraryGenres(libraryId: String, libraryKind: MediaKind): List<LibraryGenre> = onRequests { fetchLibraryGenresImpl(libraryId, libraryKind) }

    override suspend fun refreshLibraryMetadata(libraryId: String) = onRequests { refreshLibraryMetadataImpl(libraryId) }

    override suspend fun scanLibrary(libraryId: String) = onRequests { scanLibraryImpl(libraryId) }

    override suspend fun fetchLibraryFolders(libraryId: String, onPage: ((List<MediaItem>) -> Unit)?): List<MediaItem> =
        onRequests { fetchLibraryFoldersImpl(libraryId) }

    override suspend fun fetchFolderChildren(
        folder: MediaItem,
        libraryId: String?,
        libraryTitle: String?,
        onPage: ((List<MediaItem>) -> Unit)?,
    ): List<MediaItem> = onRequests { fetchFolderChildrenImpl(folder, libraryId, libraryTitle) }

    override suspend fun fetchItem(id: String, cached: Boolean): MediaItem? = onRequests { fetchItemImpl(id, cached) }

    override suspend fun fetchItems(ids: List<String>): List<MediaItem> = onRequests { fetchItemsImpl(ids) }

    override suspend fun fetchItemWithOnDeck(id: String, backgroundRefresh: Boolean, onItemReady: ((MediaItem) -> Unit)?): ItemWithOnDeck =
        onRequests { fetchItemWithOnDeckImpl(id, backgroundRefresh) }

    override suspend fun fetchExtras(id: String): List<MediaItem> = onRequests { fetchExtrasImpl(id) }

    override suspend fun fetchRelatedHubs(id: String, count: Int): List<MediaHub> = onRequests { fetchRelatedHubsImpl(id, count) }

    override suspend fun fetchPersonMediaPage(personId: String, start: Int?, size: Int?): LibraryPage<MediaItem> =
        onRequests { fetchPersonMediaPageImpl(personId, start, size) }

    override suspend fun fetchPersonDetails(personId: String): MediaPersonDetails = onRequests { fetchPersonDetailsImpl(personId) }

    override suspend fun fetchExternalIds(itemId: String): ExternalIds = onRequests { externalIdLookup().get(itemId) }

    override suspend fun fetchExternalIds(itemIds: Collection<String>): Map<String, ExternalIds> =
        onRequests { externalIdLookup().getAll(itemIds) }

    override suspend fun findByExternalIds(
        ids: ExternalIds,
        kind: MediaKind,
        titles: List<String>,
        year: Int?,
        plexGuid: String?,
        season: ExternalSeasonRef?,
    ): List<MediaItem>? = onRequests { findByExternalIdsImpl(ids, kind, titles, year, plexGuid, season) }

    override fun thumbnailUrl(path: String?, width: Int?, height: Int?, cover: Boolean): String = thumbnailUrlImpl(path, width, height, cover)

    override fun externalImageUrl(url: String, width: Int?, height: Int?, cover: Boolean): String = externalImageUrlImpl(url, width, height, cover)

    override suspend fun fetchChildren(parentId: String): List<MediaItem> = onRequests { fetchChildrenImpl(parentId) }

    override suspend fun fetchChildrenPage(parentId: String, start: Int?, size: Int?): LibraryPage<MediaItem> = onRequests { fetchChildrenPageImpl(parentId, start, size) }

    override suspend fun fetchPlayableDescendantsPage(parentId: String, start: Int?, size: Int?): LibraryPage<MediaItem> =
        onRequests { fetchPlayableDescendantsPageImpl(parentId, start, size) }

    override suspend fun fetchPlayableDescendants(parentId: String): List<MediaItem> = onRequests { fetchPlayableDescendantsImpl(parentId) }

    override suspend fun fetchClientSideEpisodeQueue(seriesId: String): List<MediaItem>? = onRequests { fetchClientSideEpisodeQueueImpl(seriesId) }

    override suspend fun fetchContinueWatching(count: Int?, excludedLibraryIds: Set<String>): List<MediaItem> = onRequests { fetchContinueWatchingImpl(count, excludedLibraryIds) }

    override suspend fun fetchGlobalHubs(limit: Int, includePlaybackHubs: Boolean, diagnostics: HubFetchDiagnostics?): List<MediaHub> =
        onRequests { fetchGlobalHubsImpl(limit, diagnostics) }

    override suspend fun fetchLibraryHubs(
        libraryId: String,
        libraryName: String,
        limit: Int,
        includePlaybackHubs: Boolean,
        libraryKind: MediaKind?,
        diagnostics: HubFetchDiagnostics?,
    ): List<MediaHub> = onRequests { fetchLibraryHubsImpl(libraryId, limit, diagnostics) }

    override suspend fun fetchMoreHubItemsPage(hubId: String, start: Int?, size: Int?): LibraryPage<MediaItem> =
        onRequests { fetchMoreHubItemsPageImpl(hubId, start, size) }

    override suspend fun searchItems(query: String, limit: Int, excludedLibraryIds: Set<String>): List<MediaItem> = onRequests { searchItemsImpl(query, limit) }

    override suspend fun searchPeople(query: String, limit: Int, excludedLibraryIds: Set<String>): List<MediaPerson> =
        onRequests { searchPeopleImpl(query, limit, excludedLibraryIds) }

    /** Each scrobble counts one play, stamped as it arrives: Plex takes no time for it. */
    override suspend fun markWatched(item: MediaItem, playedAt: Instant?) = onRequests { markWatchedImpl(item) }

    override suspend fun markUnwatched(item: MediaItem) = onRequests { markUnwatchedImpl(item) }

    override suspend fun removeFromContinueWatching(item: MediaItem) = onRequests { removeFromContinueWatchingImpl(item) }

    override suspend fun rate(item: MediaItem, rating: Double) = onRequests { rateImpl(item, rating) }

    override suspend fun setFavorite(item: MediaItem, isFavorite: Boolean): Unit =
        throw UnsupportedOperationException("Plex has no per-user favorites")

    override suspend fun getPlaybackInitialization(options: PlaybackInitializationOptions): PlaybackInitializationResult =
        onRequests { getPlaybackInitializationImpl(options) }

    override suspend fun reportPlaybackStarted(
        itemId: String,
        position: Duration,
        duration: Duration?,
        isPaused: Boolean,
        playSessionId: String?,
        playMethod: String?,
        liveStreamId: String?,
        mediaSourceId: String?,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ) = onRequests { updateProgress(itemId, position, if (isPaused) "paused" else "playing", duration, playSessionId) }

    override suspend fun reportPlaybackProgress(
        itemId: String,
        position: Duration,
        duration: Duration,
        isPaused: Boolean,
        playSessionId: String?,
        playMethod: String?,
        liveStreamId: String?,
        mediaSourceId: String?,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
    ) = onRequests { updateProgress(itemId, position, if (isPaused) "paused" else "playing", duration, playSessionId) }

    override suspend fun reportPlaybackStopped(
        itemId: String,
        position: Duration,
        duration: Duration?,
        playSessionId: String?,
        liveStreamId: String?,
        mediaSourceId: String?,
        audioStreamIndex: Int?,
        subtitleStreamIndex: Int?,
        report: PlaybackReportMetadata,
    ) = onRequests { updateProgress(itemId, position, "stopped", duration, playSessionId, report) }

    override suspend fun fetchPlaybackExtras(
        itemId: String,
        introPattern: String?,
        creditsPattern: String?,
        forceChapterFallback: Boolean,
        forceRefresh: Boolean,
    ): PlaybackExtras = onRequests { fetchPlaybackExtrasImpl(itemId, introPattern, creditsPattern, forceChapterFallback, forceRefresh) }

    override suspend fun fetchPlaybackExtrasFromCacheOnly(
        itemId: String,
        introPattern: String?,
        creditsPattern: String?,
        forceChapterFallback: Boolean,
    ): PlaybackExtras? = onRequests { fetchPlaybackExtrasFromCacheOnlyImpl(itemId, introPattern, creditsPattern, forceChapterFallback) }

    override suspend fun fetchCachedMediaSourceInfo(
        itemId: String,
        mediaIndex: Int,
        mediaSourceId: String?,
        preferredVersionSignature: String?,
    ): MediaSourceInfo? = onRequests { fetchCachedMediaSourceInfoImpl(itemId, mediaIndex, mediaSourceId, preferredVersionSignature) }

    override suspend fun createScrubPreviewSource(item: MediaItem, mediaSource: MediaSourceInfo): ScrubPreviewSource? =
        onRequests { createScrubPreviewSourceImpl(item, mediaSource) }

    override suspend fun resolveExternalPlayback(item: MediaItem, mediaIndex: Int, mediaSourceId: String?, position: Duration?): ExternalPlaybackTarget? =
        onRequests { resolveExternalPlaybackImpl(item, mediaIndex, mediaSourceId, position) }

    override suspend fun fetchArtistDiscography(artist: MediaItem): List<ArtistDiscographyGroup> = onRequests { fetchArtistDiscographyImpl(artist) }

    override suspend fun fetchAlbumTracks(albumId: String): List<MediaItem> = onRequests { fetchChildrenImpl(albumId) }

    override suspend fun fetchInstantMix(itemId: String, limit: Int): List<MediaItem> = onRequests { fetchInstantMixImpl(itemId, limit) }

    override suspend fun fetchLyrics(track: MediaItem): Lyrics? = onRequests { fetchLyricsImpl(track) }

    override suspend fun fetchPlaylistsPage(playlistType: String, smart: Boolean?, start: Int?, size: Int?): LibraryPage<MediaPlaylist> =
        onRequests { fetchPlaylistsPageImpl(playlistType, smart, start, size) }

    override suspend fun fetchPlaylistMetadata(id: String): MediaPlaylist? = onRequests { fetchPlaylistMetadataImpl(id) }

    override suspend fun fetchPlaylistPage(id: String, start: Int?, size: Int?): LibraryPage<MediaItem> = onRequests { fetchPlaylistPageImpl(id, start, size) }

    override suspend fun createPlaylist(title: String, items: List<MediaItem>): MediaPlaylist? = onRequests { createPlaylistImpl(title, items) }

    override suspend fun addToPlaylist(playlistId: String, items: List<MediaItem>): Boolean = onRequests { addToPlaylistImpl(playlistId, items) }

    override suspend fun deletePlaylist(playlist: MediaPlaylist): Boolean = onRequests { deletePlaylistImpl(playlist) }

    override suspend fun movePlaylistItem(playlistId: String, item: MediaItem, newIndex: Int, afterItem: MediaItem?): Boolean =
        onRequests { movePlaylistItemImpl(playlistId, item, newIndex, afterItem) }

    override suspend fun removeFromPlaylist(playlistId: String, item: MediaItem): Boolean = onRequests { removeFromPlaylistImpl(playlistId, item) }

    override suspend fun fetchCollectionsPage(libraryId: String, start: Int?, size: Int?): LibraryPage<MediaItem> =
        onRequests { fetchCollectionsPageImpl(libraryId, start, size) }

    override suspend fun fetchCollectionPage(
        collectionId: String,
        start: Int?,
        size: Int?,
        libraryId: String?,
        libraryTitle: String?,
    ): LibraryPage<MediaItem> = onRequests { fetchCollectionPageImpl(collectionId, start, size, libraryId, libraryTitle) }

    override suspend fun fetchCollectionMemberships(itemIds: Set<String>): List<CollectionMembership> = onRequests { fetchCollectionMembershipsImpl(itemIds) }

    override suspend fun createCollection(libraryId: String, title: String, items: List<MediaItem>, itemKind: MediaKind?): String? =
        onRequests { createCollectionImpl(libraryId, title, items, itemKind) }

    override suspend fun addToCollection(collectionId: String, items: List<MediaItem>): Boolean = onRequests { addToCollectionImpl(collectionId, items) }

    override suspend fun removeFromCollection(collectionId: String, item: MediaItem): Boolean = onRequests { removeFromCollectionImpl(collectionId, item) }

    override suspend fun deleteCollection(collection: MediaItem): Boolean = onRequests { deleteCollectionImpl(collection) }

    override suspend fun deleteMediaItem(item: MediaItem): Boolean = onRequests { deleteMediaItemImpl(item) }

    /** The server's Allow media deletion switch, read now ([fetchMediaDeletionAllowed]): Plex has no per-item answer. */
    override suspend fun fetchDeletePermission(item: MediaItem): Boolean? = onRequests { fetchMediaDeletionAllowed() }

    /** The switch as last read ([mediaDeletionAllowed]): a menu offers Delete on it at once, and the delete reads it again. */
    override fun carriedDeletePermission(item: MediaItem): Boolean? = mediaDeletionAllowed

    override suspend fun resolveDownload(item: MediaItem, mediaIndex: Int, mediaSourceId: String?): DownloadResolution =
        onRequests { resolveDownloadImpl(item, mediaIndex, mediaSourceId) }

    override suspend fun resolveTranscodedDownload(item: MediaItem, mediaIndex: Int, mediaSourceId: String?, quality: TranscodeQualityPreset): DownloadResolution =
        onRequests { resolveTranscodedDownloadImpl(item, mediaIndex, mediaSourceId, quality) }

    override suspend fun stopDownloadTranscode(downloadUrl: String) = onRequests { stopDownloadTranscodeImpl(downloadUrl) }

    /** Plex rows already carry their library. */
    override suspend fun stampLibrary(item: MediaItem): MediaItem = item

    override fun resolveDownloadArtwork(item: MediaItem): List<DownloadArtworkSpec> = resolveDownloadArtworkImpl(item)

    override suspend fun resolveDownloadScrubPreviews(item: MediaItem, mediaIndex: Int, mediaSourceId: String?): List<DownloadScrubPreview?> =
        onRequests { resolveDownloadScrubPreviewsImpl(item, mediaIndex, mediaSourceId) }

    override suspend fun getFileInfo(item: MediaItem): MediaFileInfo? = onRequests { getFileInfoImpl(item) }

    companion object {
        internal const val TAG = "PlexClient"

        /**
         * A client for [config] that has discovered its libraries (a `/media/providers` failure falls back to
         * `/library/sections`), running its calls on [requests], its row mappings on [mapping] and its background work
         * in [appScope]. [seedTranscoderVideo] and [seedAllowMediaDeletion], the connection race's reading, save the
         * capability probe and give menus that show at once the Allow media deletion switch; without the first the probe
         * warms in the background. The server's preferences (its watched threshold) load in the background too.
         * [networkClassOf] classifies the endpoint in use for the transcoder's `location`.
         */
        suspend fun create(
            config: PlexConfig,
            serverId: ServerId,
            profileScopeId: PlexProfileScopeId,
            serverName: String?,
            httpClient: HttpClient,
            cache: PlexApiCache,
            appScope: CoroutineScope,
            environment: PlexClientEnvironment = PlexClientEnvironment(),
            prioritizedEndpoints: List<String> = emptyList(),
            events: PlexClientEvents? = null,
            seedTranscoderVideo: Boolean? = null,
            seedAllowMediaDeletion: Boolean? = null,
            requests: CoroutineContext = EmptyCoroutineContext,
            mapping: CoroutineContext = EmptyCoroutineContext,
            networkClassOf: (url: String) -> PlexNetworkClass = { PlexNetworkClass.UNKNOWN },
        ): PlexClient {
            val client = PlexClient(
                config, serverId, profileScopeId, serverName, httpClient, cache, environment, prioritizedEndpoints, events, appScope, requests,
                mapping, networkClassOf = networkClassOf,
            )
            seedTranscoderVideo?.let(client::seedTranscoderVideo)
            client.mediaDeletionAllowed = seedAllowMediaDeletion
            client.initMediaProviders()
            if (seedTranscoderVideo == null) client.scope.launch { client.serverSupportsVideoTranscoding() }
            client.scope.launch { client.fetchServerPrefs() }
            return client
        }

        /**
         * `GET {baseUrl}/` with [token], timed, asking for JSON. With [clientIdentifier] the probe also names the product
         * and device, so Plex doesn't announce a "new device" for every probe. Success is HTTP 200; the root's
         * `transcoderVideo` (absent stays null) and `allowMediaDeletion` (absent is off) are captured. [connectTimeout]
         * bounds reaching the server; a server that was reached is waited for as any request is, however slow it answers.
         */
        suspend fun testConnectionWithLatency(
            httpClient: HttpClient,
            baseUrl: String,
            token: String,
            connectTimeout: Duration = 5.seconds,
            clientIdentifier: String? = null,
            deviceName: String? = null,
        ): ConnectionTestResult {
            val started = TimeSource.Monotonic.markNow()
            val client = MediaServerHttpClient(httpClient, baseUrl = baseUrl, connectTimeout = connectTimeout)
            return try {
                val headers = buildMap {
                    put("X-Plex-Token", token)
                    put("Accept", "application/json")
                    if (clientIdentifier != null) {
                        put("X-Plex-Client-Identifier", clientIdentifier)
                        put("X-Plex-Product", PLEX_PRODUCT)
                        put("X-Plex-Device-Name", sanitizeHeaderValue(deviceName) ?: PLEX_PRODUCT)
                    }
                }
                val response = client.get("/", headers = headers)
                val latency = started.elapsedNow().inWholeMilliseconds
                val success = response.statusCode == 200
                val root = if (success) response.data.mediaContainer() else null
                ConnectionTestResult(
                    success = success,
                    latencyMs = latency,
                    error = if (success) null else "HTTP ${response.statusCode}",
                    transcoderVideo = parseTranscoderVideo(root?.get("transcoderVideo")),
                    allowMediaDeletion = root?.let { it["allowMediaDeletion"].flexBoolOrNull() ?: false },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: MediaServerHttpException) {
                ConnectionTestResult(false, started.elapsedNow().inWholeMilliseconds, e.connectionTestError())
            } catch (e: Exception) {
                ConnectionTestResult(false, started.elapsedNow().inWholeMilliseconds, e.toString())
            } finally {
                client.close()
            }
        }

        /** `transcoderVideo` as a boolean, `1`/`0` or `"true"`/`"1"`/`"false"`/`"0"` (trimmed, any case); else null. */
        internal fun parseTranscoderVideo(value: JsonElement?): Boolean? {
            val p = value as? JsonPrimitive ?: return null
            if (!p.isString) {
                p.booleanOrNull?.let { return it }
                return when (p.content) {
                    "1" -> true
                    "0" -> false
                    else -> null
                }
            }
            return when (p.content.trim().lowercase()) {
                "true", "1" -> true
                "false", "0" -> false
                else -> null
            }
        }
    }
}

/** The first `Metadata` object of a response's container. */
internal fun MediaServerResponse.firstMetadata(): JsonObject? = (data as? JsonObject).firstMetadata()
