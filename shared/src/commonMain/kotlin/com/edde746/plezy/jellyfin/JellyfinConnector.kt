package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.BackendCache
import com.edde746.plezy.data.livetv.LiveTvFavoriteRepository
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.servers.MediaBrowserClientEvents
import com.edde746.plezy.servers.MediaBrowserConnection
import com.edde746.plezy.servers.MediaBrowserConnector
import io.ktor.client.HttpClient
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.launch

/**
 * Builds Jellyfin and Emby clients for the server manager. [persist] stores a connection row (token encryption is the
 * store's). Each client runs its calls on a context of its own ([requests] makes one; in place by default) and maps
 * rows on [mapping]. Endpoint races run in [scope] and measure latency on [timeSource].
 */
class JellyfinConnector(
    private val http: HttpClient,
    private val identity: (JellyfinConnection) -> JellyfinDeviceIdentity,
    private val cache: BackendCache,
    private val scope: CoroutineScope,
    private val favorites: LiveTvFavoriteRepository,
    private val persist: suspend (JellyfinConnection) -> Unit,
    private val codecs: () -> VideoCodecSupport = { VideoCodecSupport() },
    private val specialsOrdering: () -> SpecialsOrdering = { SpecialsOrdering.RESPECT_SERVER },
    private val warmImage: ((String) -> Unit)? = null,
    private val requests: () -> CoroutineContext = { EmptyCoroutineContext },
    private val mapping: CoroutineContext = EmptyCoroutineContext,
    private val timeSource: TimeSource = TimeSource.Monotonic,
) : MediaBrowserConnector {
    /**
     * A client is rebuilt only when something baked into it changed: the dialect (routes), the token or device id (auth
     * headers) or the URL set (failover candidates, compared as a set because promotions reorder it). The active URL,
     * admin flag and display fields drift on their own.
     */
    override fun canReuse(live: MediaBrowserConnection, incoming: MediaBrowserConnection): Boolean {
        val a = live as JellyfinConnection
        val b = incoming as JellyfinConnection
        return a.dialect == b.dialect && a.accessToken == b.accessToken && a.deviceId == b.deviceId && a.baseUrls.toSet() == b.baseUrls.toSet()
    }

    /**
     * With several stored URLs the client starts on the first one to report this server's machine id (the stored active
     * URL gets a head start) while the race goes on in [scope]: once every URL was measured the client moves to the
     * fastest. Stored URLs that didn't answer stay as fallbacks, ones reporting another server are dropped, and each
     * changed list is persisted. When no URL reports this server the stored active URL is used alone (its stored
     * alternates are kept for the next persist).
     */
    override suspend fun createClient(connection: MediaBrowserConnection, events: MediaBrowserClientEvents): JellyfinClient {
        val stored = connection as JellyfinConnection
        if (stored.baseUrls.size < 2) return newClient(stored, events)
        val picks = Channel<JellyfinEndpointRaceResult>(Channel.UNLIMITED)
        val race = scope.launch {
            try {
                JellyfinEndpointDiscovery(http, stored.dialect, timeSource)
                    .raceStoredEndpoints(stored.baseUrls, stored.baseUrl, stored.serverMachineId)
                    .collect { picks.send(it) }
                picks.close()
            } catch (e: CancellationException) {
                picks.close()
                throw e
            } catch (e: Exception) {
                picks.close(e)
            }
        }
        var handedOver = false
        try {
            val received = picks.receiveCatching()
            val first = received.getOrNull()
            if (first == null) {
                Log.w(TAG, received.exceptionOrNull()) { "${stored.dialect.productName} endpoint race failed; using only the stored active endpoint" }
                // The client runs on the active URL alone; the stored alternates must survive its updates.
                return newClient(stored.copy(baseUrls = listOf(stored.baseUrl)), events) { it.copy(baseUrls = stored.baseUrls) }
            }
            val resolved = stored.copy(baseUrl = first.activeBaseUrl, baseUrls = first.baseUrls, serverName = first.serverInfo.serverName)
            val client = newClient(resolved, events)
            if (resolved.baseUrl != stored.baseUrl || resolved.baseUrls != stored.baseUrls) {
                try {
                    events.onConnectionUpdated(resolved)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, e) { "Failed to persist reconciled ${stored.dialect.productName} endpoints" }
                }
            }
            handedOver = true
            scope.launch { adoptLaterPicks(picks, race, client) }
            return client
        } finally {
            if (!handedOver) race.cancel()
        }
    }

    /** Moves [client] to each later pick of [race] that differs from where it is (persisting it), until the race ends. */
    private suspend fun adoptLaterPicks(picks: ReceiveChannel<JellyfinEndpointRaceResult>, race: Job, client: JellyfinClient) {
        val product = client.connection.dialect.productName
        try {
            for (pick in picks) {
                val current = client.connection
                if (pick.activeBaseUrl == current.baseUrl && pick.baseUrls == current.baseUrls) continue
                Log.i(TAG) { "Background race found a faster $product endpoint" }
                client.core.useEndpoints(pick.activeBaseUrl, pick.baseUrls)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Background $product endpoint race failed" }
        } finally {
            race.cancel()
        }
    }

    /** A client on [connection] whose updates reach [events] as [toStore] makes them. */
    private fun newClient(
        connection: JellyfinConnection,
        events: MediaBrowserClientEvents,
        toStore: (JellyfinConnection) -> JellyfinConnection = { it },
    ) = JellyfinClient(
        connection = connection,
        http = http,
        identity = identity(connection),
        cache = cache,
        scope = scope,
        favorites = favorites,
        codecs = codecs(),
        specialsOrdering = specialsOrdering,
        warmImage = warmImage,
        onConnectionUpdated = { updated -> events.onConnectionUpdated(toStore(updated)) },
        onAllEndpointsExhausted = events::onAllEndpointsExhausted,
        onRequestRefused = events::onRequestRefused,
        requests = requests(),
        mapping = mapping,
    )

    override suspend fun persistConnection(connection: MediaBrowserConnection) = persist(connection as JellyfinConnection)

    private companion object {
        const val TAG = "JellyfinConnector"
    }
}
