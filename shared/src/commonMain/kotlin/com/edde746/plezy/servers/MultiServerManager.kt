package com.edde746.plezy.servers

import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerAuthException
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.crash.Breadcrumb
import com.edde746.plezy.crash.CrashCapture
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.net.Backoff
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/**
 * Every media server the app is connected to, Plex and MediaBrowser (Jellyfin, Emby) alike: one client per server id,
 * each server's online status and refusal (401 [HealthStatus.AUTH_ERROR], 403 [HealthStatus.ACCESS_DENIED]), the
 * active profile's visibility filter, and the work that keeps them current: health probes, reconnects, endpoint
 * re-races on network changes, relay escape, endpoint-exhaustion confirmation.
 *
 * A MediaBrowser machine can carry several users: each user's client is kept by its connection id
 * (`"{machineId}/{userId}"`), one of them is the machine's active client.
 *
 * Confined to [scope]'s thread (the app's main thread): call it there. Client events arrive on the thread of the
 * request that raised them and move to it. Client closes run in [scope]; the manager's own timers and tasks stop with
 * [dispose] or [shutdown].
 *
 * @param connectivityChanges the platform's connectivity reports ([ConnectivityProbe.changes]); collected from the first
 *   profile bind, or once a server is online.
 * @param resumeProbeCooldown how long [probeAfterResume] stays quiet after a probe: [RESUME_PROBE_COOLDOWN_MOBILE] on
 *   phones and TVs, [RESUME_PROBE_COOLDOWN_DESKTOP] on desktop, where every window focus is a resume.
 */
class MultiServerManager(
    private val plexConnector: PlexConnector,
    private val mediaBrowserConnector: MediaBrowserConnector,
    private val preferredEndpoints: PreferredEndpointStore,
    private val connectivityChanges: Flow<Connectivity>,
    private val scope: CoroutineScope,
    private val resumeProbeCooldown: Duration,
    private val timeSource: TimeSource.WithComparableMarks = TimeSource.Monotonic,
    private val connectivityDebounce: Duration = 2.seconds,
) : OnlineServers, WatchClients {
    private val work = scope.childScope()

    /** [scope]'s thread, for client events that arrive from a request on another one. */
    private val managerThread = scope.coroutineContext.minusKey(Job)

    private val clients = LinkedHashMap<ServerId, MediaBackend>()
    private val serverStatus = LinkedHashMap<ServerId, Boolean>()

    // Servers whose last probe was refused, and how; their status is offline too.
    private val refused = HashMap<ServerId, HealthStatus>()

    // Plex registrations: the server entry, this device's id on the account, the account, the profile scope.
    private val plexServers = LinkedHashMap<ServerId, PlexServerEntry>()
    private val clientIdByServer = HashMap<ServerId, String>()
    private val plexAccountByServer = HashMap<ServerId, PlexAccountRef>()
    private val plexScopeByServer = HashMap<ServerId, PlexProfileScopeId>()

    // MediaBrowser clients by connection id, the active connection per machine, and each connection's last health.
    private val mediaBrowserByScope = LinkedHashMap<String, MediaBrowserServerClient>()
    private val activeMediaBrowser = HashMap<ServerId, String>()
    private val mediaBrowserHealth = HashMap<String, HealthStatus>()

    private val exhaustionDebounce = HashMap<ServerId, Job>()

    // Re-checks in a row that found an offline server still down, since the user or the network last asked for it.
    private val failedReChecks = HashMap<ServerId, Int>()

    // Authentication sessions whose exhaustion is being confirmed: exhaustion the probe itself raises is ignored.
    private val endpointHealthChecks = HashSet<Any>()

    // The servers re-checked while they are offline; null: every one.
    private var reCheckedServers: Set<ServerId>? = null

    private var activeHealthCheck: Deferred<Unit>? = null
    private var activeReconnect: Deferred<Unit>? = null

    // The one optimize or reconnect task running per server.
    private val activeTasks = HashMap<ServerId, Job>()

    /**
     * Each server's last bind attempt, running or ended, until a newer one replaces it or the server goes. One dropped
     * here (its server removed, its account refused, another attempt) brings no server online.
     */
    private val connects = HashMap<ServerId, BindConnect>()

    /** Counts the binds ([beginBind]): an attempt counts for the bind that made or reused it. */
    private var bindSerial = 0

    // Per server, the turn of the last health probe started ([startProbe]) and of the last one whose answer was applied
    // ([answerCounts]): a bind's, a sweep's, a reconnect's or a refusal's check.
    private val probeTurns = HashMap<ServerId, Int>()
    private val appliedTurns = HashMap<ServerId, Int>()

    private var profileRefreshEpoch = 0
    private val profileRefreshGenerations = HashMap<String, Int>()

    private val plexServerListRefreshes = HashMap<String, Deferred<Unit>>()
    private val plexServerListRefreshStartedAt = HashMap<String, ComparableTimeMark>()

    private var connectivityJob: Job? = null
    private var connectivityDebounceJob: Job? = null

    private val relayEscapeTimers = HashMap<ServerId, Job>()
    private val relayEscapeAttempts = HashMap<ServerId, Int>()

    private var lastResumeProbe: ComparableTimeMark? = null

    private var offlineRetries: Job? = null

    private val statusEvents = ClosableEvents<Map<ServerId, Boolean>>()
    private val visibilityEvents = ClosableEvents<Unit>()

    /**
     * A copy of the online map each time a server's online state or refusal changes, after each profile bind, after a
     * removal, and an empty map on disconnect. Completes on [dispose] and [shutdown].
     */
    val statusUpdates: Flow<Map<ServerId, Boolean>> = statusEvents.flow

    /** Emits when [visibleServerIds] changes. */
    val visibilityChanges: Flow<Unit> = visibilityEvents.flow

    override val changes: Flow<Unit> = merge(statusUpdates.map { }, visibilityChanges)

    /** Servers with a client. */
    val serverIds: List<ServerId> get() = clients.keys.toList()

    /**
     * Every server the manager holds state for: clients plus registrations without one (a Plex server whose connect
     * failed, or one marked refused before a client existed). A reconnect can bring any of them back.
     */
    val registeredServerIds: List<ServerId> get() = LinkedHashSet<ServerId>().apply {
        addAll(clients.keys)
        addAll(plexServers.keys)
        addAll(serverStatus.keys)
    }.toList()

    /**
     * The active profile's servers in its order ([setServerOrder]): [onlineServerIds], and the fan-outs over
     * [onlineClients], list servers in it first and in this order, whatever order they came online in.
     */
    var serverOrder: List<ServerId> = emptyList()
        private set

    /** Lists the servers in [order] (the profile's, its default connection's first) before the others. */
    fun setServerOrder(order: List<ServerId>) {
        serverOrder = order.distinct()
    }

    /** Servers that answered their last probe: those in [serverOrder] in its order, then the rest as they came online. */
    val onlineServerIds: List<ServerId> get() = serverStatus.filterValues { it }.keys.sortedByServerOrder(serverOrder) { it.value }

    val offlineServerIds: List<ServerId> get() = serverStatus.filterValues { !it }.keys.toList()

    /** Servers whose token was rejected (401): a new sign-in fixes them. */
    val authErrorServerIds: Set<ServerId> get() = refusedOf(HealthStatus.AUTH_ERROR)

    /** Servers that know the account and refuse it (403): a new sign-in does not help. */
    val accessDeniedServerIds: Set<ServerId> get() = refusedOf(HealthStatus.ACCESS_DENIED)

    /** Servers that answered and refuse the account, for either reason. */
    val refusedServerIds: Set<ServerId> get() = refused.keys.toSet()

    private fun refusedOf(kind: HealthStatus): Set<ServerId> = refused.filterValues { it == kind }.keys.toSet()

    override fun client(serverId: ServerId): MediaBackend? = clients[serverId]

    /** The MediaBrowser client of connection [connectionId] (`"{machineId}/{userId}"`), active or not. */
    fun mediaBrowserClient(connectionId: String): MediaBrowserServerClient? = mediaBrowserByScope[connectionId]

    /** The client whose private namespace is exactly [clientScopeId], never another user's on the same server. */
    override fun clientByScope(clientScopeId: String): MediaBackend? {
        mediaBrowserByScope[clientScopeId]?.let { return it }
        val plexScope = PlexProfileScopeId.tryParse(clientScopeId) ?: return null
        if (plexScopeByServer[plexScope.publicServerId] != plexScope) return null
        val client = clients[plexScope.publicServerId]
        return if (client is PlexServerClient && client.cacheServerId == plexScope.value) client else null
    }

    /** Server ids the active profile sees; null: no restriction. */
    var visibleServerIds: Set<ServerId>? = null
        private set

    fun setVisibleServerIds(ids: Set<ServerId>?) {
        if (visibleServerIds == ids) return
        visibleServerIds = ids?.toSet()
        visibilityEvents.emit(Unit)
    }

    fun isServerVisible(serverId: ServerId): Boolean = visibleServerIds?.contains(serverId) ?: true

    /**
     * The client a queued download runs under: null for a hidden server. A given [clientScopeId] must resolve exactly
     * and belong to [serverId]; another user's client would run the work under the wrong identity.
     */
    fun resolveDownloadClient(serverId: ServerId, clientScopeId: String? = null): MediaBackend? {
        if (!isServerVisible(serverId)) return null
        if (!clientScopeId.isNullOrEmpty()) {
            val scoped = clientByScope(clientScopeId)
            return if (scoped?.serverId == serverId) scoped else null
        }
        return client(serverId)
    }

    override val onlineClients: Map<ServerId, MediaBackend>
        get() = LinkedHashMap<ServerId, MediaBackend>().apply {
            for (serverId in onlineServerIds) clients[serverId]?.let { put(serverId, it) }
        }

    /** [onlineClients] the active profile sees: what cross-server readers fan out to. */
    override val visibleOnlineClients: Map<ServerId, MediaBackend>
        get() = onlineClients.filterKeys { isServerVisible(it) }

    fun isServerOnline(serverId: ServerId): Boolean = serverStatus[serverId] ?: false

    /**
     * Whether [serverId] is reachable. With a MediaBrowser [clientScopeId], that user's own last health, not the
     * machine's; a scope of another server is never online.
     */
    override fun isClientOnline(serverId: ServerId, clientScopeId: String?): Boolean {
        if (!clientScopeId.isNullOrEmpty()) {
            val client = clientByScope(clientScopeId)
            if (client == null || client.serverId != serverId) return false
            if (client is MediaBrowserServerClient) return mediaBrowserHealth[clientScopeId] == HealthStatus.ONLINE
        }
        return isServerOnline(serverId)
    }

    /**
     * Whether something registered under [serverId] belongs to a profile other than [profileId]: a Plex client or Plex
     * registration scoped to another profile, or a MediaBrowser client whose connection is not one of
     * [mediaBrowserConnectionIds]. A registration without identity belongs to no profile.
     */
    fun isRegisteredForOtherProfile(
        serverId: ServerId,
        profileId: String,
        mediaBrowserConnectionIds: Set<String> = emptySet(),
    ): Boolean {
        val client = clients[serverId]
        if (client is MediaBrowserServerClient && client.connection.id !in mediaBrowserConnectionIds) return true
        if (client is PlexServerClient && PlexProfileScopeId.tryParse(client.cacheServerId)?.profileId != profileId) return true
        val scope = plexScopeByServer[serverId]
        return scope != null && scope.profileId != profileId
    }

    /** Whether [server] is registered just so for [profileId], under [accountId] as [user]: connected, or being retried. */
    fun isRegistered(server: PlexServerEntry, accountId: String, user: PlexTvUser, profileId: String): Boolean {
        val serverId = server.serverId
        return plexServers[serverId] == server &&
            plexAccountByServer[serverId] == PlexAccountRef(accountId, user) &&
            plexScopeByServer[serverId] == PlexProfileScopeId.of(serverId, profileId)
    }

    fun serverDisplayName(serverId: ServerId): String =
        clients[serverId]?.serverName ?: plexServers[serverId]?.name ?: serverId.value

    /** Plex: the account owns the server. Jellyfin and Emby: the user is an administrator. Otherwise false. */
    fun isOwnerOrAdmin(serverId: ServerId): Boolean = when (val client = clients[serverId]) {
        is PlexServerClient -> plexServers[serverId]?.owned == true
        is MediaBrowserServerClient -> client.connection.isAdministrator
        else -> false
    }

    /** Requests metadata in [languageCode] on every Plex client. */
    suspend fun updatePlexLanguage(languageCode: String) {
        for (client in clients.values.toList()) if (client is PlexServerClient) client.applyLanguage(languageCode)
    }

    /** Publishes [serverId] online or offline, clearing its refusal. */
    fun updateServerStatus(serverId: ServerId, online: Boolean) {
        applyHealth(serverId, if (online) HealthStatus.ONLINE else HealthStatus.OFFLINE)
    }

    /**
     * Marks every server of [account] offline and refused for its token, without a client: a sign-in that failed at
     * startup still needs a server name for the "Sign in again" banner. A registration another profile left on one of
     * these servers is dropped first; [profileId]'s own stays as it is, with the user it was bound as. A server without
     * one is only named: nothing connects it, or acts as the account's owner on it, until a new sign-in binds the
     * profile again. One snapshot.
     */
    fun markPlexConnectionAuthError(account: PlexAccountServers, profileId: String) {
        for (server in account.servers) {
            val id = server.serverId
            if (isRegisteredForOtherProfile(id, profileId)) forgetServer(id)
            connects.remove(id)
            if (id !in plexServers) plexServers[id] = server
            serverStatus[id] = false
            refused[id] = HealthStatus.AUTH_ERROR
        }
        emitStatus()
    }

    // Profile binds.

    /**
     * Binds [account]'s servers to [profileId], every server in parallel, their plex.tv calls running as [user] (the
     * profile's Home user, or the account itself). A Plex client that is online or refused moves to its user's new
     * token in place; another profile's or user's makes way for one of [user]'s own on the same endpoint. Any other server
     * is connected on the first of its endpoints to answer. A connect still running after [PER_SERVER_CONNECT] no
     * longer holds the bind up: its server counts as offline and comes online by itself once it answers. One status
     * snapshot follows the bind, another each such connect. A bind superseded by a newer one for the same account, or
     * by a disconnect, commits nothing and returns empty.
     *
     * @return the servers bound by then.
     */
    suspend fun refreshTokensForProfile(
        account: PlexAccountServers,
        profileId: String,
        user: PlexTvUser,
    ): Set<ServerId> {
        val accountId = account.accountId
        val epoch = profileRefreshEpoch
        val generation = (profileRefreshGenerations[accountId] ?: 0) + 1
        profileRefreshGenerations[accountId] = generation
        val isStale = { epoch != profileRefreshEpoch || profileRefreshGenerations[accountId] != generation }
        if (account.servers.isEmpty()) {
            if (!isStale()) profileRefreshGenerations.remove(accountId)
            return emptySet()
        }
        val bound = LinkedHashSet<ServerId>()
        try {
            coroutineScope {
                for (server in account.servers) launch { bindPlexServer(server, account, user, profileId, isStale, bound) }
            }
        } catch (e: CancellationException) {
            // Left behind, it would hold the retries of every offline server off.
            if (!isStale()) profileRefreshGenerations.remove(accountId)
            throw e
        }
        if (isStale()) return emptySet()
        emitStatus()
        // Even with nothing bound: a server whose connect failed stays registered, and a network that comes up later
        // must re-probe it.
        startNetworkMonitoring()
        profileRefreshGenerations.remove(accountId)
        return bound
    }

    private suspend fun bindPlexServer(
        server: PlexServerEntry,
        account: PlexAccountServers,
        user: PlexTvUser,
        profileId: String,
        isStale: () -> Boolean,
        bound: MutableSet<ServerId>,
    ) {
        val serverId = server.serverId
        val profileScope = PlexProfileScopeId.of(serverId, profileId)
        val existing = clients[serverId]
        if (existing is PlexServerClient && (serverStatus[serverId] == true || serverId in refused)) {
            try {
                val client = if (isOf(existing, serverId, account, user, profileScope)) {
                    if (existing.applyToken(server.accessToken)) existing else return
                } else {
                    var created: PlexServerClient? = null
                    existing.forProfile(server.accessToken, profileScope, eventsOf(server) { created }).also { created = it }
                }
                if (isStale() || clients[serverId] !== existing) {
                    if (client !== existing) closeLater(client)
                    return
                }
                val relisted = plexServers[serverId] != server
                setClient(serverId, client)
                val entry = registerPlexServer(serverId, server, account, user, profileScope)
                refused.remove(serverId)
                stopReChecks(serverId)
                serverStatus[serverId] = true
                bound += serverId
                if (relisted || client !== existing) followNewEntry(entry, client)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (isStale() || clients[serverId] !== existing) return
                Log.e(TAG, e) { "Failed to refresh ${server.name} for the profile" }
                registerForProfile(serverId, server, account, user, profileScope)
                serverStatus[serverId] = false
                markRefusal(serverId, e)
            }
            return
        }

        val entry = registerForProfile(serverId, server, account, user, profileScope)
        // The same server asked for again (plex.tv's list came with nothing new) waits for the connect that runs.
        val running = (connects[serverId] as? PlexConnect)?.takeIf {
            it.job.isActive && it.entry === entry && isRegisteredAs(entry, it.clientIdentifier, it.profileScope)
        }
        running?.bind = bindSerial
        val connect = running ?: startConnect(entry, account.clientIdentifier, profileScope)
        val finished = try {
            withTimeoutOrNull(PER_SERVER_CONNECT - connect.since.elapsedNow()) { connect.job.join() } != null
        } catch (e: CancellationException) {
            if (running == null) connect.job.cancel()
            throw e
        }
        if (finished) {
            if (isServerOnline(serverId)) bound += serverId
        } else if (running == null) {
            connectLate(connect)
        }
    }

    /**
     * Puts [server], registered under [clientIdentifier] and [profileScope], on the first of its endpoints that answers.
     * A registered client whose token and profile scope still apply is kept and pointed there: playback reports, scrobbles
     * and downloads hold that instance, and closing it would fail their later requests. Any other client is replaced by a
     * new one. False, with nothing changed, once [stands] no longer holds: by default, that the server is registered so.
     */
    private suspend fun connectClient(
        server: PlexServerEntry,
        clientIdentifier: String,
        profileScope: PlexProfileScopeId,
        stands: () -> Boolean = { isRegisteredAs(server, clientIdentifier, profileScope) },
    ): Boolean {
        val serverId = server.serverId
        val existing = clients[serverId] as? PlexServerClient
        if (existing != null && existing.cacheServerId == profileScope.value && existing.token == server.accessToken) {
            return reconnectClient(server, existing, clientIdentifier, stands)
        }
        val client = createClientForServer(server, clientIdentifier, profileScope)
        if (!stands()) {
            closeLater(client)
            return false
        }
        clients[serverId]?.let { closeLater(it) }
        setClient(serverId, client)
        syncRelayEscape(serverId)
        return true
    }

    /**
     * A bind's attempt at a server, made or reused by bind [bind]: its [answer] is set only while it is the server's
     * attempt in [connects].
     */
    private sealed class BindConnect(var bind: Int) {
        lateinit var job: Job
        var answer: HealthStatus? = null
    }

    /** A connect of Plex server [entry], registered under [clientIdentifier] and [profileScope]. */
    private class PlexConnect(
        val entry: PlexServerEntry,
        val clientIdentifier: String,
        val profileScope: PlexProfileScopeId,
        val since: TimeMark,
        bind: Int,
    ) : BindConnect(bind)

    /** The health probe of a Jellyfin or Emby user's client. */
    private class MediaBrowserProbe(bind: Int) : BindConnect(bind)

    private fun startConnect(entry: PlexServerEntry, clientIdentifier: String, profileScope: PlexProfileScopeId): PlexConnect {
        val connect = PlexConnect(entry, clientIdentifier, profileScope, timeSource.markNow(), bindSerial)
        connect.job = work.launch(start = CoroutineStart.LAZY) { connectPlexServer(entry, clientIdentifier, profileScope) }
        connects[entry.serverId] = connect
        connect.job.start()
        return connect
    }

    /** A bind starts: the attempts it makes or reuses from now on are its own ([awaitFirstConnect], [answeredServerIds]). */
    fun beginBind(): Int = ++bindSerial

    /**
     * Waits until bind [bind]'s attempt at one of [serverIds] has an answer that counts ([answeredServerIds]), or none of
     * them runs any more: a profile with no server yet has nothing to go on with.
     */
    suspend fun awaitFirstConnect(serverIds: Set<ServerId>, bind: Int) {
        while (answeredServerIds(serverIds, bind).isEmpty()) {
            val running = serverIds.mapNotNull { id -> connects[id]?.takeIf { it.bind == bind && it.job.isActive } }
            if (running.isEmpty()) return
            select { for (attempt in running) attempt.job.onJoin {} }
        }
    }

    /**
     * Those of [serverIds] whose attempt by bind [bind] answered and still stands: online, or a Jellyfin or Emby user
     * refused, which stays visible for its banner.
     */
    fun answeredServerIds(serverIds: Set<ServerId>, bind: Int): Set<ServerId> = serverIds.filterTo(HashSet()) { id ->
        val attempt = connects[id]?.takeIf { it.bind == bind }
        when (val answer = attempt?.answer) {
            null -> false
            HealthStatus.ONLINE -> isServerOnline(id)
            else -> attempt is MediaBrowserProbe && refused[id] == answer
        }
    }

    /** Gives [server], registered under [clientIdentifier] and [profileScope], a client ([connectClient]) and brings it online, if it answers. */
    private suspend fun connectPlexServer(server: PlexServerEntry, clientIdentifier: String, profileScope: PlexProfileScopeId) {
        val serverId = server.serverId
        val existing = clients[serverId]
        val job = currentCoroutineContext().job
        fun stands() = connects[serverId]?.job === job && isRegisteredAs(server, clientIdentifier, profileScope)
        try {
            val connected = withTimeoutOrNull(RECONNECT_TIMEOUT) { connectClient(server, clientIdentifier, profileScope, ::stands) }
                ?: throw IllegalStateException("${server.name} didn't answer within $RECONNECT_TIMEOUT")
            if (!connected) return
            stopReChecks(serverId)
            serverStatus[serverId] = true
            refused.remove(serverId)
            connects[serverId]?.takeIf { it.job === job }?.answer = HealthStatus.ONLINE
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!stands() || clients[serverId] !== existing) return
            Log.e(TAG, e) { "Failed to connect ${server.name}" }
            serverStatus[serverId] = false
            markRefusal(serverId, e)
        }
    }

    /**
     * Lets [connect], which outlasted its bind, go on as its server's one task: retries leave the server to it. Its end
     * is published.
     */
    private fun connectLate(connect: PlexConnect) {
        val serverId = connect.entry.serverId
        if (!isRegisteredAs(connect.entry, connect.clientIdentifier, connect.profileScope)) return
        Log.i(TAG) { "${connect.entry.name} is still connecting: going on without it" }
        serverStatus[serverId] = false
        runServerTask(serverId) { connect.job.join() }
        work.launch {
            connect.job.join()
            if (isRegisteredAs(connect.entry, connect.clientIdentifier, connect.profileScope)) emitStatus()
        }
    }

    /** Whether [server] is still registered under the device id and the profile scope a connect of it was started with. */
    private fun isRegisteredAs(server: PlexServerEntry, clientIdentifier: String, profileScope: PlexProfileScopeId): Boolean {
        val serverId = server.serverId
        return plexServers[serverId] === server &&
            clientIdByServer[serverId] == clientIdentifier &&
            plexScopeByServer[serverId] == profileScope
    }

    /**
     * Registers [server] for the profile of [scope] before a client of its own answers. A client another profile or user
     * left here still carries that one's token: it is dropped rather than kept as the fallback while this one connects,
     * or a health probe could publish it as this one's. It isn't closed: the last playback reports of its own go out
     * through it.
     */
    private fun registerForProfile(serverId: ServerId, server: PlexServerEntry, account: PlexAccountServers, user: PlexTvUser, scope: PlexProfileScopeId): PlexServerEntry {
        val existing = clients[serverId]
        if (existing is PlexServerClient && !isOf(existing, serverId, account, user, scope)) forgetServer(serverId)
        return registerPlexServer(serverId, server, account, user, scope)
    }

    /** Whether [client], [serverId]'s, acts for [scope]'s profile as [user] of [account]: a profile can use a server through two accounts. */
    private fun isOf(client: PlexServerClient, serverId: ServerId, account: PlexAccountServers, user: PlexTvUser, scope: PlexProfileScopeId): Boolean {
        val bound = plexAccountByServer[serverId]
        return client.cacheServerId == scope.value && bound?.id == account.accountId && bound.user.id == user.id
    }

    /**
     * [server]'s new entry took the place of the one [client] connected with, whose endpoint races end as they notice:
     * the client fails over along the new entry's endpoints, and they are raced once the server's running task is over.
     */
    private fun followNewEntry(server: PlexServerEntry, client: PlexServerClient) {
        val serverId = server.serverId
        work.launch {
            client.updateEndpointPreferences(server.prioritizedEndpointUrls(client.baseUrl), switchToFirst = false)
            activeTasks[serverId]?.join()
            if (isCurrentPlex(server, client)) runServerTask(serverId) { reoptimizeServer(serverId, server, "server list") }
        }
    }

    // The re-checks are the client's: a new one starts its own.
    private fun setClient(serverId: ServerId, client: MediaBackend) {
        if (clients[serverId] !== client) stopReChecks(serverId)
        clients[serverId] = client
    }

    // The single writer of a Plex server's registrations.
    /**
     * Returns the entry [serverId] is registered with: [server], or the one it has when they are equal, which the races
     * and connects under way were started with and go on by.
     */
    private fun registerPlexServer(serverId: ServerId, server: PlexServerEntry, account: PlexAccountServers, user: PlexTvUser, scope: PlexProfileScopeId): PlexServerEntry {
        clientIdByServer[serverId] = account.clientIdentifier
        plexAccountByServer[serverId] = PlexAccountRef(account.accountId, user)
        val entry = plexServers[serverId]?.takeIf { it == server } ?: server
        plexServers[serverId] = entry
        plexScopeByServer[serverId] = scope
        (clients[serverId] as? PlexServerClient)?.let {
            it.bindPlexTvUser(user)
            it.serverName = entry.name
        }
        return entry
    }

    /** What the client of [server] reports counts while it is the registered one. */
    private fun eventsOf(server: PlexServerEntry, client: () -> PlexServerClient?): PlexClientEvents = object : PlexClientEvents {
        private val serverId = server.serverId

        private fun isRegistered() = client().let { it != null && clients[serverId] === it }

        override fun onAllEndpointsExhausted() {
            work.launch { if (isRegistered()) onServerEndpointsExhausted(serverId) }
        }

        override fun onRequestRefused() {
            work.launch { if (isRegistered()) onServerRequestRefused(serverId) }
        }

        override suspend fun onEndpointChanged(newUrl: String) = withContext(managerThread) {
            if (!isRegistered()) return@withContext
            Log.i(TAG) { "Endpoint changed for ${server.name} after failover: $newUrl" }
            savePreferredEndpoint(serverId, newUrl, server)
            syncRelayEscape(serverId)
        }
    }

    /**
     * Races [server]'s endpoints from the stored preferred one, builds the client on the first that answers, and keeps
     * draining the race in the background, promoting each better endpoint while the client is still the registered one.
     */
    private suspend fun createClientForServer(
        server: PlexServerEntry,
        clientIdentifier: String,
        profileScope: PlexProfileScopeId,
    ): PlexServerClient {
        val serverId = server.serverId
        val started = timeSource.markNow()
        val race = startEndpointRace(server, clientIdentifier)
        var handedOver = false
        try {
            val first = race.first(server)
            var created: PlexServerClient? = null
            val client = plexConnector.createClient(
                server = server,
                endpoint = first,
                failoverEndpoints = server.prioritizedEndpointUrls(first.url),
                clientIdentifier = clientIdentifier,
                profileScopeId = profileScope,
                events = eventsOf(server) { created },
            )
            created = client
            try {
                plexAccountByServer[serverId]?.let { client.bindPlexTvUser(it.user) }
                savePreferredEndpoint(serverId, first.url, server)
            } catch (e: Throwable) {
                closeLater(client)
                throw e
            }
            Log.i(TAG) {
                "Connected ${server.name} via ${first.url} (cached endpoint: ${race.cachedEndpoint != null}, ${started.elapsedNow().inWholeMilliseconds} ms)"
            }
            handedOver = true
            work.launch { drainOptimizations(race, client, server) }
            return client
        } finally {
            if (!handedOver) race.job.cancel()
        }
    }

    /**
     * Points [client], the registered client of [server], at the first of [server]'s endpoints that answers and keeps
     * draining the race in the background like [createClientForServer]. False, with nothing changed, when [client]
     * was replaced meanwhile or its registration no longer [stands].
     */
    private suspend fun reconnectClient(
        server: PlexServerEntry,
        client: PlexServerClient,
        clientIdentifier: String,
        stands: () -> Boolean,
    ): Boolean {
        val serverId = server.serverId
        val race = startEndpointRace(server, clientIdentifier)
        var handedOver = false
        try {
            val first = race.first(server)
            if (clients[serverId] !== client || !stands() || !promoteEndpoint(client, server, first.url)) return false
            handedOver = true
            work.launch { drainOptimizations(race, client, server) }
            return true
        } finally {
            if (!handedOver) race.job.cancel()
        }
    }

    /** A race of a server's endpoints: [endpoints] carries the first that answers, then each better one. */
    private class EndpointRace(val endpoints: Channel<RacedEndpoint>, val job: Job, val cachedEndpoint: String?) {
        suspend fun first(server: PlexServerEntry): RacedEndpoint {
            val result = endpoints.receiveCatching()
            return result.getOrNull() ?: throw result.exceptionOrNull() ?: IllegalStateException("No working connection found for ${server.name}")
        }
    }

    private suspend fun startEndpointRace(server: PlexServerEntry, clientIdentifier: String): EndpointRace {
        val cachedEndpoint = preferredEndpoints.read(server.serverId)
        val endpoints = Channel<RacedEndpoint>(Channel.UNLIMITED)
        val job = work.launch {
            try {
                plexConnector.raceEndpoints(server, cachedEndpoint, clientIdentifier).collect { endpoints.send(it) }
                endpoints.close()
            } catch (e: CancellationException) {
                endpoints.close()
                throw e
            } catch (e: Exception) {
                endpoints.close(e)
            }
        }
        return EndpointRace(endpoints, job, cachedEndpoint)
    }

    private suspend fun drainOptimizations(race: EndpointRace, client: PlexServerClient, server: PlexServerEntry) {
        try {
            for (endpoint in race.endpoints) {
                if (!isCurrentPlex(server, client)) {
                    Log.d(TAG) { "Stopping stale endpoint optimization for ${server.name}" }
                    break
                }
                if (endpoint.url == client.baseUrl) continue
                Log.i(TAG) { "Background optimization found a better endpoint for ${server.name}: ${client.baseUrl} -> ${endpoint.url}" }
                promoteEndpoint(client, server, endpoint.url)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Background connection optimization failed for ${server.name}" }
        } finally {
            race.job.cancel()
        }
    }

    // Whether [server] and [client] are still what is registered (no client registered counts as current).
    private fun isCurrentPlex(server: PlexServerEntry, client: PlexServerClient): Boolean {
        val registered = clients[server.serverId]
        return plexServers[server.serverId] === server && (registered == null || registered === client)
    }

    /** Persists [newUrl], rebuilds the failover order and switches [client], only while both are still registered. */
    private suspend fun promoteEndpoint(client: PlexServerClient, server: PlexServerEntry, newUrl: String): Boolean {
        if (!isCurrentPlex(server, client)) return false
        savePreferredEndpoint(server.serverId, newUrl, server)
        if (!isCurrentPlex(server, client)) return false
        client.updateEndpointPreferences(server.prioritizedEndpointUrls(newUrl), switchToFirst = true)
        val current = isCurrentPlex(server, client)
        if (current) syncRelayEscape(server.serverId)
        return current
    }

    /**
     * Stores [url] as [serverId]'s preferred endpoint unless it is a relay: the preferred endpoint gets the next bind's
     * head start, and a stored relay would pin later sessions to plex.tv's bandwidth-capped relay. Classified against
     * the registered server and the connect-time [captured] one, since a refresh may rotate relay URLs out of either.
     */
    private suspend fun savePreferredEndpoint(serverId: ServerId, url: String, captured: PlexServerEntry?) {
        fun isRelay(server: PlexServerEntry?) = server?.networkClassForUrl(url) == EndpointNetworkClass.RELAY
        if (isRelay(plexServers[serverId]) || isRelay(captured)) {
            Log.d(TAG) { "Refusing to persist a relay endpoint as preferred for $serverId" }
            return
        }
        preferredEndpoints.save(serverId, url)
    }

    // MediaBrowser connections.

    /**
     * Adds one Jellyfin or Emby user. A live client for the same connection that [MediaBrowserConnector.canReuse] is
     * kept and re-probed; otherwise a new client replaces it. The client becomes its machine's active one; another
     * user's client on the machine stays for a later switch back. Its health probe is the machine's bind attempt
     * ([probeMediaBrowser]). Returns the probe's answer, or null when it took longer than [PER_SERVER_CONNECT] (it goes
     * on) or anything failed.
     */
    suspend fun addMediaBrowserConnection(connection: MediaBrowserConnection): HealthStatus? {
        try {
            val existing = mediaBrowserByScope[connection.id]
            if (existing != null && mediaBrowserConnector.canReuse(existing.connection, connection)) {
                return reuseMediaBrowserClient(existing)
            }
            val machineId = connection.serverId
            val connectionId = connection.id
            var created: MediaBrowserServerClient? = null
            val events = object : MediaBrowserClientEvents {
                // Only the machine's active user speaks for it, through the client it has now.
                private fun fromActiveUser(report: String, handle: suspend (ServerId) -> Unit) {
                    work.launch {
                        if (!isActiveMediaBrowser(machineId, connectionId) || mediaBrowserByScope[connectionId] !== created) {
                            Log.d(TAG) { "Ignoring $report from an inactive or replaced MediaBrowser client $connectionId" }
                            return@launch
                        }
                        handle(machineId)
                    }
                }

                override fun onAllEndpointsExhausted() = fromActiveUser("endpoint exhaustion") { onServerEndpointsExhausted(it) }

                override fun onRequestRefused() = fromActiveUser("a refused request") { onServerRequestRefused(it) }

                override suspend fun onConnectionUpdated(updated: MediaBrowserConnection) {
                    withContext(managerThread) { created?.let { applyConnectionUpdate(it, updated) } }
                }
            }
            val client = mediaBrowserConnector.createClient(connection, events)
            val current = try {
                mediaBrowserConnector.persistConnection(client.connection, expected = connection)
            } catch (e: CancellationException) {
                closeLater(client)
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Failed to persist the connection of ${connection.serverName}" }
                true
            }
            if (!current) {
                Log.i(TAG) { "${connection.serverName} was removed or changed while it connected" }
                closeLater(client)
                return null
            }
            created = client
            mediaBrowserByScope[connectionId]?.let { closeLater(it) }
            mediaBrowserByScope[connectionId] = client
            startNetworkMonitoring()
            return probeMediaBrowser(client)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, e) { "Failed to add ${connection.serverName}" }
            return null
        }
    }

    // An unchanged re-add: keep the live client, bind it as the machine's active user, probe it again.
    private suspend fun reuseMediaBrowserClient(client: MediaBrowserServerClient): HealthStatus? = probeMediaBrowser(client)

    /**
     * Makes [client] its machine's active one and probes it, as the machine's bind attempt: the attempt before it, any
     * user's, is cancelled and no longer counts. Another user's online state or refusal is the machine's no longer:
     * until the probe answers it is offline. The answer is applied only while the probe is still the machine's attempt,
     * and published when the active user changed or the caller stopped waiting, so the server shows once it answers.
     * Returns the answer, or null after [PER_SERVER_CONNECT] (a server that takes the connection and never answers):
     * the probe goes on without the caller.
     */
    private suspend fun probeMediaBrowser(client: MediaBrowserServerClient): HealthStatus? {
        val connectionId = client.connection.id
        val machineId = client.connection.serverId
        // Another user, or a fresh client of this one (a new token or address): nothing of the last one's state holds.
        val rebound = !isActiveMediaBrowser(machineId, connectionId) || clients[machineId] !== client
        setClient(machineId, client)
        activeMediaBrowser[machineId] = connectionId
        if (rebound) {
            serverStatus[machineId] = false
            refused.remove(machineId)
            // No probe started before is this client's.
            appliedTurns[machineId] = startProbe(machineId)
        }
        connects[machineId]?.job?.cancel()
        val probe = MediaBrowserProbe(bindSerial)
        var waiting = true
        probe.job = work.launch(start = CoroutineStart.LAZY) {
            val turn = startProbe(machineId)
            val health = client.checkHealth()
            if (connects[machineId] !== probe) {
                Log.d(TAG) { "Ignoring the health of a superseded probe of ${client.connection.serverName}" }
                return@launch
            }
            if (!answerCounts(machineId, turn)) {
                // A probe of this same user started later has answered first: its answer is this attempt's.
                probe.answer = mediaBrowserHealth[connectionId]
                return@launch
            }
            probe.answer = health
            mediaBrowserHealth[connectionId] = health
            // The machine's active user changed even when its status did not: client-map readers must see the swap.
            if (!applyHealth(machineId, health) && (rebound || !waiting)) emitStatus()
            Log.i(TAG) { "Probed ${client.connection.serverName}: $health" }
        }
        connects[machineId] = probe
        probe.job.start()
        try {
            withTimeoutOrNull(PER_SERVER_CONNECT) { probe.job.join() }
        } catch (e: CancellationException) {
            probe.job.cancel()
            throw e
        } finally {
            waiting = false
        }
        if (probe.job.isActive) Log.i(TAG) { "${client.connection.serverName} is still answering its probe: going on without it" }
        return probe.answer
    }

    private suspend fun applyConnectionUpdate(client: MediaBrowserServerClient, updated: MediaBrowserConnection) {
        if (mediaBrowserByScope[updated.id] !== client) {
            Log.d(TAG) { "Ignoring a stale connection update for ${updated.serverName}" }
            return
        }
        try {
            if (!mediaBrowserConnector.persistConnection(updated, expected = updated)) {
                Log.d(TAG) { "${updated.serverName} was removed or changed: its connection update isn't stored" }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Failed to persist a connection update for ${updated.serverName}" }
        }
        emitStatus()
    }

    /** Closes [connection]'s client; when it was its machine's active one, the machine is forgotten too. */
    fun removeMediaBrowserConnection(connection: MediaBrowserConnection) {
        val connectionId = connection.id
        val machineId = connection.serverId
        mediaBrowserByScope.remove(connectionId)?.let { closeLater(it) }
        mediaBrowserHealth.remove(connectionId)
        if (isActiveMediaBrowser(machineId, connectionId)) {
            forgetServer(machineId)
            emitStatus()
        }
    }

    private fun isActiveMediaBrowser(machineId: ServerId, connectionId: String): Boolean = activeMediaBrowser[machineId] == connectionId

    /** A health probe of [serverId] starts: its turn, for [answerCounts]. */
    private fun startProbe(serverId: ServerId): Int = ((probeTurns[serverId] ?: 0) + 1).also { probeTurns[serverId] = it }

    /**
     * Whether the answer of [serverId]'s probe of [turn] may be applied: no probe started after it has answered first.
     * True records it as the last applied.
     */
    private fun answerCounts(serverId: ServerId, turn: Int): Boolean {
        if ((appliedTurns[serverId] ?: 0) > turn) return false
        appliedTurns[serverId] = turn
        return true
    }

    // Health.

    /** Applies [status] to [serverId]; true when that changed it and was published. */
    private fun applyHealth(serverId: ServerId, status: HealthStatus): Boolean {
        val online = status == HealthStatus.ONLINE
        val refusal = if (status == HealthStatus.AUTH_ERROR || status == HealthStatus.ACCESS_DENIED) status else null
        val previousOnline = serverStatus[serverId]
        val previousRefusal = refused[serverId]
        serverStatus[serverId] = online
        if (refusal != null) refused[serverId] = refusal else refused.remove(serverId)
        val changed = previousOnline != online || previousRefusal != refusal

        if (changed) {
            emitStatus()
            when (refusal) {
                HealthStatus.AUTH_ERROR -> Log.w(TAG) { "Server $serverId rejected the token" }
                HealthStatus.ACCESS_DENIED -> Log.w(TAG) { "Server $serverId refused this account (HTTP 403)" }
                else -> Log.d(TAG) { "Server $serverId online: $online" }
            }
        }
        // A server that answers its probe with an error is offline without having exhausted an endpoint.
        if (status == HealthStatus.OFFLINE) onServerEndpointsExhausted(serverId) else stopReChecks(serverId)
        return changed
    }

    /** A connect failed with [error]: its refusal, or none, replaces the last one's, which may be another profile's. */
    private fun markRefusal(serverId: ServerId, error: Throwable) {
        val refusal = refusalFor(error)
        if (refusal != null) refused[serverId] = refusal else refused.remove(serverId)
    }

    /** Whether [client] is still [serverId]'s, signed in as when [session] was read: a Plex client changes profile in place. */
    private fun isCurrentSession(serverId: ServerId, client: MediaBackend, session: Any): Boolean =
        clients[serverId] === client && client.authenticationSessionId === session

    /**
     * Probes every client in parallel (auth-required, so a revoked token reads as a refusal). Concurrent calls share
     * one pass. A result for a client replaced or signed in as another profile meanwhile, or a MediaBrowser user no
     * longer active, is not applied.
     */
    suspend fun checkServerHealth() {
        val active = activeHealthCheck ?: work.async { doCheckServerHealth() }.also { started ->
            activeHealthCheck = started
            started.invokeOnCompletion { if (activeHealthCheck === started) activeHealthCheck = null }
        }
        active.await()
    }

    private suspend fun doCheckServerHealth() = coroutineScope {
        Log.d(TAG) { "Checking health for ${clients.size} servers" }
        for ((serverId, client) in clients.toList()) {
            launch {
                val connectionId = (client as? MediaBrowserServerClient)?.connection?.id
                val session = client.authenticationSessionId
                val turn = startProbe(serverId)
                val status = client.checkHealth()
                if (connectionId != null) {
                    // The active user's answer only while no probe started after it has answered.
                    val superseded = isActiveMediaBrowser(serverId, connectionId) && (appliedTurns[serverId] ?: 0) > turn
                    if (mediaBrowserByScope[connectionId] === client && !superseded) mediaBrowserHealth[connectionId] = status
                    if (!isActiveMediaBrowser(serverId, connectionId)) {
                        Log.d(TAG) { "Ignoring a stale health result for $connectionId" }
                        return@launch
                    }
                }
                if (!isCurrentSession(serverId, client, session) || !answerCounts(serverId, turn)) {
                    Log.d(TAG) { "Ignoring a stale health result for $serverId" }
                    return@launch
                }
                applyHealth(serverId, status)
                if (status != HealthStatus.ONLINE) Log.w(TAG) { "Server $serverId health check failed: $status" }
            }
        }
    }

    // Network changes.

    private fun startNetworkMonitoring() {
        if (connectivityJob != null) return
        Log.i(TAG) { "Starting network monitoring" }
        connectivityJob = work.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                connectivityChanges.collect { connectivity ->
                    // "No network" re-probes like any other change: it means no internet-capable adapter, not no
                    // route to the server. Probes drop the servers that became unreachable and keep loopback or
                    // LAN-without-WAN ones online.
                    connectivityDebounceJob?.cancel()
                    connectivityDebounceJob = work.launch {
                        delay(connectivityDebounce)
                        connectivityDebounceJob = null
                        val first = connectivity.links.firstOrNull() ?: ConnectivityLink.NONE
                        Log.d(TAG) { "Connectivity changed (${connectivity.links}), re-optimizing all servers" }
                        failedReChecks.clear()
                        reoptimizeAllServers("connectivity:${first.name.lowercase()}")
                        checkServerHealth()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Connectivity listener failed" }
            }
        }
    }

    private fun stopNetworkMonitoring() {
        connectivityJob?.cancel()
        connectivityJob = null
        connectivityDebounceJob?.cancel()
        connectivityDebounceJob = null
    }

    /**
     * Runs [task] as [serverId]'s single optimize or reconnect task, cut at [timeout] when given. Null, without running
     * it, while another task for the server runs.
     */
    private fun runServerTask(serverId: ServerId, timeout: Duration? = null, label: String = "Task", task: suspend () -> Unit): Job? {
        if (serverId in activeTasks) return null
        val job = work.launch(start = CoroutineStart.LAZY) {
            if (timeout == null) {
                task()
            } else if (withTimeoutOrNull(timeout) { task() } == null) {
                Log.d(TAG) { "$label timed out for $serverId" }
            }
        }
        activeTasks[serverId] = job
        job.invokeOnCompletion { if (activeTasks[serverId] === job) activeTasks.remove(serverId) }
        job.start()
        return job
    }

    // Online Plex servers get their endpoints re-raced, offline ones a reconnect; offline MediaBrowser ones a probe.
    private fun reoptimizeAllServers(reason: String) {
        for ((serverId, server) in plexServers.toList()) {
            if (serverId in activeTasks) {
                Log.d(TAG) { "Optimization already running for ${server.name}, skipping ($reason)" }
                continue
            }
            runServerTask(serverId) {
                if (isServerOnline(serverId)) reoptimizeServer(serverId, server, reason) else reconnectServer(serverId, server)
            }
        }
        // Online MediaBrowser clients keep their endpoint and fail over per request.
        for ((serverId, connectionId) in activeMediaBrowser.toList()) {
            if (isServerOnline(serverId)) continue
            val client = mediaBrowserByScope[connectionId] ?: continue
            runServerTask(serverId) { reconnectMediaBrowserServer(serverId, client) }
        }
    }

    // Races [server]'s endpoints again and promotes the better ones; without a client, only stores the preferred one.
    private suspend fun reoptimizeServer(serverId: ServerId, server: PlexServerEntry, reason: String) {
        val registered = clients[serverId]
        val client = registered as? PlexServerClient
        if (registered != null && client == null) return
        try {
            Log.d(TAG) { "Starting connection optimization for ${server.name} ($reason)" }
            val cachedEndpoint = preferredEndpoints.read(serverId)
            plexConnector.raceEndpoints(server, cachedEndpoint, clientIdByServer[serverId]).takeWhile { endpoint ->
                when {
                    client != null && client.baseUrl == endpoint.url -> true
                    client != null -> promoteEndpoint(client, server, endpoint.url).also { promoted ->
                        if (promoted) Log.i(TAG) { "Switched ${server.name} to ${endpoint.url}" }
                    }
                    plexServers[serverId] !== server -> false
                    else -> {
                        savePreferredEndpoint(serverId, endpoint.url, server)
                        plexServers[serverId] === server
                    }
                }
            }.collect()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Connection optimization failed for ${server.name}" }
        }
    }

    private fun isOnRelay(serverId: ServerId): Boolean {
        val client = clients[serverId] as? PlexServerClient ?: return false
        return plexServers[serverId]?.networkClassForUrl(client.baseUrl) == EndpointNetworkClass.RELAY
    }

    /**
     * Re-races every online Plex server that sits on a remote or relay endpoint while it publishes a local direct one:
     * failover can walk a LAN session onto the remote endpoint (a dead pooled socket after sleep looks like a dead
     * endpoint) and a same-network wake brings no connectivity change to undo it.
     */
    suspend fun reoptimizeDemotedServers(reason: String) {
        val jobs = mutableListOf<Job>()
        for ((serverId, server) in plexServers.toList()) {
            val client = clients[serverId] as? PlexServerClient ?: continue
            if (!isServerOnline(serverId) || serverId in activeTasks) continue
            val activeClass = server.networkClassForUrl(client.baseUrl)
            if (activeClass == EndpointNetworkClass.LOCAL || !server.publishesLocalDirectConnection) continue
            Log.i(TAG) { "Re-optimizing ${server.name}: on a ${activeClass.name.lowercase()} endpoint while a local one is published ($reason)" }
            runServerTask(serverId) { reoptimizeServer(serverId, server, reason) }?.let(jobs::add)
        }
        jobs.joinAll()
    }

    /**
     * While [serverId]'s client sits on a relay, re-race its endpoints after about 30 s, 60 s, then every 120 s (equal
     * jitter): plex.tv caps relay bandwidth, and on a stable network nothing else would move the session off it.
     */
    private fun syncRelayEscape(serverId: ServerId) {
        if (!isOnRelay(serverId)) {
            stopRelayEscape(serverId)
            return
        }
        if (serverId in relayEscapeTimers) return
        val attempt = relayEscapeAttempts[serverId] ?: 0
        val wait = Backoff.equalJitter(attempt + 1, RELAY_ESCAPE_BASE_DELAY.inWholeMilliseconds, RELAY_ESCAPE_MAX_DELAY.inWholeMilliseconds).milliseconds
        Log.i(TAG) { "$serverId is on a relay, re-probing direct endpoints in $wait (attempt $attempt)" }
        relayEscapeTimers[serverId] = work.launch {
            delay(wait)
            relayEscapeTimers.remove(serverId)
            runRelayEscape(serverId)
        }
    }

    private fun stopRelayEscape(serverId: ServerId) {
        relayEscapeTimers.remove(serverId)?.cancel()
        relayEscapeAttempts.remove(serverId)
    }

    private suspend fun runRelayEscape(serverId: ServerId) {
        val server = plexServers[serverId]
        // Gone, off the relay, or offline (the reconnect path owns offline servers).
        if (server == null || !isOnRelay(serverId) || !isServerOnline(serverId)) {
            stopRelayEscape(serverId)
            return
        }
        relayEscapeAttempts[serverId] = (relayEscapeAttempts[serverId] ?: 0) + 1
        runServerTask(serverId) { reoptimizeServer(serverId, server, "relay-escape") }?.join()
        syncRelayEscape(serverId)
    }

    // Reconnects.

    /** Brings offline [server] back ([connectClient]). */
    private suspend fun reconnectServer(serverId: ServerId, server: PlexServerEntry) {
        val clientIdentifier = clientIdByServer[serverId] ?: run {
            Log.w(TAG) { "Cannot reconnect ${server.name}: no client identifier" }
            return
        }
        val profileScope = plexScopeByServer[serverId] ?: run {
            Log.w(TAG) { "Cannot reconnect ${server.name}: no profile scope" }
            return
        }
        try {
            Log.d(TAG) { "Reconnecting ${server.name}" }
            if (!connectClient(server, clientIdentifier, profileScope)) {
                Log.d(TAG) { "Ignoring a stale reconnection of ${server.name}" }
                return
            }
            updateServerStatus(serverId, online = true)
            Log.i(TAG) { "Reconnected ${server.name}" }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "Reconnecting ${server.name} failed" }
            // The endpoints tried come from the last bind; a restarted server may be on a new address or port.
            if (plexServers[serverId] === server) refreshPlexServerList(serverId)
            // Checked again after the debounce, as a MediaBrowser server's failed reconnect probe is (its endpoints'
            // exhaustion): an offline server with a client is re-checked until it answers.
            onServerEndpointsExhausted(serverId)
        }
    }

    // plex.tv's server list for [serverId]'s account again: one call in flight per account, at most one per 30 s.
    private suspend fun refreshPlexServerList(serverId: ServerId) {
        val accountId = plexAccountByServer[serverId]?.id ?: return
        plexServerListRefreshes[accountId]?.let {
            it.await()
            return
        }
        val now = timeSource.markNow()
        val startedAt = plexServerListRefreshStartedAt[accountId]
        if (startedAt != null && now - startedAt < PLEX_SERVER_LIST_REFRESH_INTERVAL) return
        plexServerListRefreshStartedAt[accountId] = now
        val refresh = work.async {
            try {
                plexConnector.refreshServerList(accountId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "Plex server list refresh failed for $serverId" }
            }
        }
        plexServerListRefreshes[accountId] = refresh
        refresh.invokeOnCompletion { if (plexServerListRefreshes[accountId] === refresh) plexServerListRefreshes.remove(accountId) }
        refresh.await()
    }

    // A MediaBrowser client keeps its own failover; a reconnect is an authenticated probe.
    private suspend fun reconnectMediaBrowserServer(machineId: ServerId, client: MediaBrowserServerClient) {
        val connectionId = client.connection.id
        try {
            val turn = startProbe(machineId)
            val status = client.checkHealth()
            if (clients[machineId] !== client || !answerCounts(machineId, turn)) {
                Log.d(TAG) { "Ignoring a stale reconnection result for $connectionId" }
                return
            }
            mediaBrowserHealth[connectionId] = status
            applyHealth(machineId, status)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, e) { "Reconnecting ${client.connection.serverName} failed" }
        }
    }

    /**
     * Reconnects every offline server, each within 15 s. Concurrent calls share one pass. [forceRediscovery] (the
     * manual retry) first forgets each offline server's preferred endpoint, so a full race runs, and lifts the plex.tv
     * refresh throttle.
     */
    suspend fun reconnectOfflineServers(forceRediscovery: Boolean = false) {
        val active = activeReconnect ?: work.async { doReconnectOfflineServers(forceRediscovery) }.also { started ->
            activeReconnect = started
            started.invokeOnCompletion { if (activeReconnect === started) activeReconnect = null }
        }
        active.await()
    }

    private suspend fun doReconnectOfflineServers(forceRediscovery: Boolean) {
        val offline = offlineServerIds
        if (offline.isEmpty()) return
        Log.d(TAG) { "Reconnecting ${offline.size} offline servers" }
        CrashCapture.breadcrumb(Breadcrumb("servers", "Reconnecting ${offline.size} offline server(s)"))
        failedReChecks.clear()
        if (forceRediscovery) {
            for (serverId in offline) preferredEndpoints.clear(serverId)
            plexServerListRefreshStartedAt.clear()
        }
        val jobs = offline.mapNotNull { serverId ->
            val server = plexServers[serverId]
            if (server != null) {
                runServerTask(serverId, RECONNECT_TIMEOUT, "Reconnection") { reconnectServer(serverId, server) }
            } else {
                val client = activeMediaBrowser[serverId]?.let { mediaBrowserByScope[it] } ?: return@mapNotNull null
                runServerTask(serverId, RECONNECT_TIMEOUT, "MediaBrowser reconnection") { reconnectMediaBrowserServer(serverId, client) }
            }
        }
        jobs.joinAll()
    }

    /**
     * The app came back to the foreground (the library push channels are resumed by their owner first): probe health,
     * reconnect what is offline, then re-race demoted sessions, in that order, and retry what is still offline
     * ([retryOfflinePlexServers]). Within [resumeProbeCooldown] of the last run only the offline servers are asked.
     */
    suspend fun probeAfterResume() {
        val now = timeSource.markNow()
        val last = lastResumeProbe
        val coolingDown = last != null && now - last < resumeProbeCooldown
        if (!coolingDown) {
            lastResumeProbe = now
            checkServerHealth()
        }
        reconnectOfflineServers()
        // A server woken by these probes may answer seconds later.
        retryOfflinePlexServers()
        if (!coolingDown) reoptimizeDemotedServers("resume")
    }

    /**
     * Reconnects the offline Plex servers 2, 4, 8, 15 and 30 s after each attempt ends, then every one to two minutes
     * while one is re-checked ([setReCheckedServers]); a new call restarts the schedule. A server that sleeps to save
     * power can be woken by a bind's probes yet answer only after they gave up, and nothing else retries it: a server
     * whose connect failed has no client to report endpoint exhaustion, and a stable network reports no change.
     *
     * Every probe may wake such a server again, so only a profile bind pass and the app coming back start the schedule,
     * never [refreshTokensForProfile]: a failed reconnect fetches the server list again through it, which would renew
     * the schedule forever. An attempt that falls during a profile refresh leaves the connect to the refresh. Servers
     * that refuse the account are skipped (every endpoint gives the same answer); MediaBrowser clients retry through
     * their own endpoint exhaustion. A disconnect cancels the schedule.
     */
    fun retryOfflinePlexServers() {
        offlineRetries?.cancel()
        offlineRetries = work.launch {
            var attempt = 0
            while (offlineRetryTargets().isNotEmpty()) {
                delay(OFFLINE_RETRY_DELAYS.getOrNull(attempt) ?: reCheckBackoff(attempt))
                attempt++
                if (profileRefreshGenerations.isNotEmpty()) continue
                val targets = offlineRetryTargets()
                Log.d(TAG) { "Retrying ${targets.size} offline Plex servers" }
                targets.mapNotNull { (serverId, server) ->
                    runServerTask(serverId, RECONNECT_TIMEOUT, "Reconnection") { reconnectServer(serverId, server) }
                }.joinAll()
            }
        }
    }

    private fun offlineRetryTargets(): Map<ServerId, PlexServerEntry> =
        plexServers.filterKeys { serverStatus[it] == false && it !in refused && isReChecked(it) }

    // Endpoint exhaustion: a content request failing everywhere does not prove the server is down. Debounce the burst,
    // then confirm with the health probe before publishing offline. A server that stays down is checked again on the
    // same path, after a minute of that less and less often: every probe may wake one that sleeps to save power.
    private fun onServerEndpointsExhausted(serverId: ServerId) {
        if (!isReChecked(serverId) || clients[serverId]?.authenticationSessionId in endpointHealthChecks) return
        val failed = failedReChecks[serverId] ?: 0
        // A request failing on a server known to be down doesn't put its next check off.
        if (failed > 0 && serverId in exhaustionDebounce) return
        exhaustionDebounce[serverId]?.cancel()
        exhaustionDebounce[serverId] = work.launch {
            delay(if (failed < QUICK_RECHECKS) EXHAUSTION_DEBOUNCE else reCheckBackoff(failed - QUICK_RECHECKS + 1))
            exhaustionDebounce.remove(serverId)
            verifyFailedServer(serverId)
        }
    }

    /**
     * Only the servers of [ids] are checked again by themselves while they are offline (null: every one): in the
     * background, those something still needs. A network change, a return to the app and Retry ask the others too.
     */
    fun setReCheckedServers(ids: Set<ServerId>?) {
        reCheckedServers = ids
        for (serverId in exhaustionDebounce.keys.filterNot(::isReChecked)) stopReChecks(serverId)
        for (serverId in offlineServerIds) {
            if (serverId !in refused && serverId !in exhaustionDebounce) onServerEndpointsExhausted(serverId)
        }
    }

    private fun isReChecked(serverId: ServerId): Boolean = reCheckedServers?.contains(serverId) ?: true

    private fun stopReChecks(serverId: ServerId) {
        exhaustionDebounce.remove(serverId)?.cancel()
        failedReChecks.remove(serverId)
    }

    private fun reCheckBackoff(attempt: Int): Duration =
        Backoff.equalJitter(attempt, RECHECK_BASE_DELAY.inWholeMilliseconds, RECHECK_MAX_DELAY.inWholeMilliseconds).milliseconds

    // A refused request (401 or 403): the token or the account was revoked, or the request was one this account may not
    // make. The health probe tells them apart at once, so a revoked sign-in is published while the user is on the
    // screen that failed; a published refusal needs no probe.
    private suspend fun onServerRequestRefused(serverId: ServerId) {
        if (serverId in refused) return
        exhaustionDebounce.remove(serverId)?.cancel()
        verifyFailedServer(serverId)
    }

    private suspend fun verifyFailedServer(serverId: ServerId) {
        val client = clients[serverId] ?: return
        val session = client.authenticationSessionId
        if (!endpointHealthChecks.add(session)) return
        var reconnecting = true
        try {
            val turn = startProbe(serverId)
            val health = client.checkHealth()
            if (!isCurrentSession(serverId, client, session) || !answerCounts(serverId, turn)) return
            if (health == HealthStatus.OFFLINE) failedReChecks[serverId] = (failedReChecks[serverId] ?: 0) + 1
            if (client is MediaBrowserServerClient) mediaBrowserHealth[client.connection.id] = health
            applyHealth(serverId, health)
            if (health == HealthStatus.ONLINE) {
                Log.d(TAG) { "Request failure not confirmed for $serverId" }
                return
            }
            // The server answered: every other endpoint gets the same refusal.
            if (health == HealthStatus.AUTH_ERROR || health == HealthStatus.ACCESS_DENIED) return
            val plexServer = plexServers[serverId]
            val mediaBrowser = client as? MediaBrowserServerClient
            if (plexServer == null && mediaBrowser == null) return
            Log.i(TAG) { "Health probe confirmed $serverId offline, reconnecting" }
            reconnecting = runServerTask(serverId) {
                if (plexServer != null) reconnectServer(serverId, plexServer) else reconnectMediaBrowserServer(serverId, mediaBrowser!!)
            } != null
        } finally {
            endpointHealthChecks.remove(session)
        }
        // Another task has the server: its end may schedule no check.
        if (!reconnecting) onServerEndpointsExhausted(serverId)
    }

    // Removal and teardown.

    /** Forgets [serverId] and closes its client (every user's client on a MediaBrowser machine). Always emits. */
    fun removeServer(serverId: ServerId) {
        val machineConnections = mediaBrowserByScope.filterValues { it.connection.serverId == serverId }.keys.toList()
        val activeClient = forgetServer(serverId)
        if (machineConnections.isNotEmpty()) {
            val closed = HashSet<MediaBackend>()
            for (connectionId in machineConnections) {
                val client = mediaBrowserByScope.remove(connectionId)
                mediaBrowserHealth.remove(connectionId)
                if (client != null && closed.add(client)) closeLater(client)
            }
        } else {
            activeClient?.let { closeLater(it) }
        }
        emitStatus()
        Log.i(TAG) { "Removed server $serverId" }
    }

    // Drops every registration under [serverId] and its pending timers; returns the client to close. In-flight tasks
    // keep their guards: they belong to the work that set them.
    private fun forgetServer(serverId: ServerId): MediaBackend? {
        stopReChecks(serverId)
        stopRelayEscape(serverId)
        (connects.remove(serverId) as? MediaBrowserProbe)?.job?.cancel()
        val client = clients.remove(serverId)
        activeMediaBrowser.remove(serverId)
        plexServers.remove(serverId)
        clientIdByServer.remove(serverId)
        plexAccountByServer.remove(serverId)
        plexScopeByServer.remove(serverId)
        serverStatus.remove(serverId)
        refused.remove(serverId)
        return client
    }

    /** Disconnects every server now and closes its clients ([closeLater]). */
    fun disconnectAll() {
        detachAllClients().forEach(::closeLater)
    }

    private fun detachAllClients(): Set<MediaBackend> {
        profileRefreshEpoch++
        profileRefreshGenerations.clear()
        stopNetworkMonitoring()
        exhaustionDebounce.values.forEach { it.cancel() }
        exhaustionDebounce.clear()
        failedReChecks.clear()
        relayEscapeTimers.values.forEach { it.cancel() }
        relayEscapeTimers.clear()
        relayEscapeAttempts.clear()
        offlineRetries?.cancel()
        offlineRetries = null
        activeHealthCheck = null
        activeReconnect = null
        connects.clear()
        val detached = LinkedHashSet<MediaBackend>().apply {
            addAll(clients.values)
            addAll(mediaBrowserByScope.values)
        }
        clients.clear()
        mediaBrowserByScope.clear()
        activeMediaBrowser.clear()
        mediaBrowserHealth.clear()
        plexServers.clear()
        serverStatus.clear()
        refused.clear()
        clientIdByServer.clear()
        plexAccountByServer.clear()
        plexScopeByServer.clear()
        plexServerListRefreshStartedAt.clear()
        activeTasks.clear()
        statusEvents.emit(emptyMap())
        return detached
    }

    /**
     * The app's exit: completes the flows without a last snapshot (an empty one would flip the still-visible UI to
     * offline), stops the manager's work, then closes every client ([closeLater]) and waits for that.
     */
    suspend fun shutdown() {
        closeFlows()
        val detached = detachAllClients()
        work.cancel()
        detached.map(::closeLater).joinAll()
    }

    /** Disconnects every server, stops the manager's work, completes the flows. */
    fun dispose() {
        disconnectAll()
        closeFlows()
        work.cancel()
    }

    private fun closeFlows() {
        statusEvents.close()
        visibilityEvents.close()
    }

    private fun emitStatus() {
        statusEvents.emit(LinkedHashMap(serverStatus))
    }

    /**
     * Waits for what still uses a removed server's client before it closes: the last reports of playbacks that ended
     * (a switch to a profile without that server stops the video as it removes the server).
     */
    var beforeClose: suspend () -> Unit = {}

    /** Closes [client] once [beforeClose] returns, so that a playback's last report still goes out. */
    private fun closeLater(client: MediaBackend): Job = scope.launch {
        beforeClose()
        client.close()
    }

    private data class PlexAccountRef(val id: String, val user: PlexTvUser)

    companion object {
        val RESUME_PROBE_COOLDOWN_MOBILE: Duration = 10.seconds
        val RESUME_PROBE_COOLDOWN_DESKTOP: Duration = 2.minutes

        /** How long a bind waits for one server's connect. */
        private val PER_SERVER_CONNECT = 6500.milliseconds
        private val RELAY_ESCAPE_BASE_DELAY = 30.seconds
        private val RELAY_ESCAPE_MAX_DELAY = 2.minutes
        private val EXHAUSTION_DEBOUNCE = 5.seconds

        /** Re-checks [EXHAUSTION_DEBOUNCE] apart before they slow down: about a minute, as long as a restart takes. */
        private const val QUICK_RECHECKS = 12
        private val RECHECK_BASE_DELAY = 10.seconds
        private val RECHECK_MAX_DELAY = 2.minutes
        private val RECONNECT_TIMEOUT = 15.seconds
        private val OFFLINE_RETRY_DELAYS = listOf(2.seconds, 4.seconds, 8.seconds, 15.seconds, 30.seconds)
        private val PLEX_SERVER_LIST_REFRESH_INTERVAL = 30.seconds
        private const val TAG = "MultiServerManager"
    }
}

/**
 * The refusal a failed connect or token change carries: a rejected token (401, or a rejected sign-in) needs a new
 * sign-in; a 403 is the server refusing an account it knows. Null for any other failure.
 */
private fun refusalFor(error: Throwable): HealthStatus? = when {
    error is MediaServerAuthException -> HealthStatus.AUTH_ERROR
    error is MediaServerHttpException && error.statusCode == 401 -> HealthStatus.AUTH_ERROR
    error is MediaServerHttpException && error.statusCode == 403 -> HealthStatus.ACCESS_DENIED
    else -> null
}

/**
 * These items sorted by their server's place in [order] (the first place of a server listed twice); items of a server
 * outside it, or of none, follow, and items of one place keep their order.
 */
internal fun <T> Iterable<T>.sortedByServerOrder(order: List<ServerId>, serverId: (T) -> String?): List<T> {
    if (order.isEmpty()) return toList()
    val ranks = HashMap<String, Int>()
    order.forEachIndexed { index, id -> ranks.getOrPut(id.value) { index } }
    return sortedBy { item -> serverId(item)?.let(ranks::get) ?: Int.MAX_VALUE }
}

/**
 * An event stream that completes: every collector gets the values emitted while it collects, and finishes once
 * [close] is called (a collector arriving later finishes at once). Emitting after [close] does nothing.
 */
private class ClosableEvents<T : Any> {
    private val events = MutableSharedFlow<T?>(extraBufferCapacity = Int.MAX_VALUE)
    private var closed = false

    val flow: Flow<T> = flow {
        if (!closed) emitAll(events.takeWhile { it != null }.map { it!! })
    }

    fun emit(value: T) {
        if (!closed) events.tryEmit(value)
    }

    fun close() {
        if (closed) return
        closed = true
        events.tryEmit(null)
    }
}
