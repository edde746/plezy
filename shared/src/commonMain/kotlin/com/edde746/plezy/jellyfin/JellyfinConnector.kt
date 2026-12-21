package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.BackendCache
import com.edde746.plezy.data.livetv.LiveTvFavoriteRepository
import com.edde746.plezy.model.SpecialsOrdering
import com.edde746.plezy.servers.MediaBrowserClientEvents
import com.edde746.plezy.servers.MediaBrowserConnection
import com.edde746.plezy.servers.MediaBrowserConnector
import io.ktor.client.HttpClient
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow

/**
 * Races the stored URLs of Jellyfin and Emby connections and builds their clients for the server manager. [persist]
 * stores a connection row in place of the one it expects there (token encryption is the store's). Each client runs its
 * calls on a context of its own ([requests] makes one; in place by default), maps rows on [mapping] and runs its
 * background work in [scope]. Races measure latency on [timeSource].
 */
class JellyfinConnector(
    private val http: HttpClient,
    private val identity: (JellyfinConnection) -> JellyfinDeviceIdentity,
    private val cache: BackendCache,
    private val scope: CoroutineScope,
    private val favorites: LiveTvFavoriteRepository,
    private val persist: suspend (connection: JellyfinConnection, expected: JellyfinConnection) -> Unit,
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
     * Races [connection]'s stored URLs ([JellyfinEndpointDiscovery.raceStoredEndpoints]): the connection at the first URL
     * that reports its server, then at the race's last pick.
     */
    override fun raceEndpoints(connection: MediaBrowserConnection): Flow<MediaBrowserConnection> {
        val stored = connection as JellyfinConnection
        return JellyfinEndpointDiscovery(http, stored.dialect, timeSource).raceStoredEndpoints(stored)
    }

    override suspend fun createClient(connection: MediaBrowserConnection, verified: Boolean, events: MediaBrowserClientEvents): JellyfinClient {
        val jellyfin = connection as JellyfinConnection
        return JellyfinClient(
            connection = jellyfin,
            http = http,
            identity = identity(jellyfin),
            cache = cache,
            scope = scope,
            favorites = favorites,
            codecs = codecs(),
            specialsOrdering = specialsOrdering,
            warmImage = warmImage,
            onConnectionUpdated = events::onConnectionUpdated,
            onAllEndpointsExhausted = events::onAllEndpointsExhausted,
            onRequestRefused = events::onRequestRefused,
            requests = requests(),
            mapping = mapping,
            verified = verified,
        )
    }

    override suspend fun persistConnection(connection: MediaBrowserConnection, expected: MediaBrowserConnection) =
        persist(connection as JellyfinConnection, expected as JellyfinConnection)
}
