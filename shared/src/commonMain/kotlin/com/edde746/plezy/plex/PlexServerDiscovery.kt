package com.edde746.plezy.plex

import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.backend.net.EndpointRacePhase
import com.edde746.plezy.backend.net.MediaServerHttpClient
import com.edde746.plezy.backend.net.busyRetryAfter
import com.edde746.plezy.backend.net.raceEndpointCandidates
import com.edde746.plezy.log.LogRedaction
import io.ktor.client.HttpClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The server's working connections, best last: the first that answers (IPv6 held until every IPv4 direct candidate
 * failed, relay until every direct one did, each hold ending once the race timeout passes; a cached fallback-tier URL
 * gets no head start), then its HTTPS upgrade when that answers, then the latency sweep's pick when it differs (local >
 * remote > relay, IPv4 > IPv6, HTTPS > HTTP, lowest latency, plex.direct on ties). A candidate fails when it can't be
 * reached within its probe's timeout; one that was reached is waited for however slowly it answers, and while it
 * answers busy ([busyRetryAfter]) it is asked again after the wait it names. Nothing is emitted when no candidate works.
 * [onFirstSuccess] gets the first success's probe, with what it read from the root.
 *
 * The token goes only to an endpoint whose unauthenticated `/identity` named this server ([probePlexIdentity]); the
 * latency sweep sends none. A LAN connection's cleartext twin ([PlexConnectionCandidate.isInsecureFallback]) is tried
 * only once its https connection failed, and never in the sweep.
 */
fun PlexServer.findBestWorkingConnection(
    httpClient: HttpClient,
    preferredUri: String? = null,
    clientIdentifier: String? = null,
    deviceName: String? = null,
    onFirstSuccess: ((ConnectionTestResult) -> Unit)? = null,
): Flow<PlexConnection> = flow {
    val all = prioritizedCandidates()
    registerServerHosts(all.map { it.url })
    val candidates = all.filter { !it.isInsecureFallback }
    if (candidates.isEmpty()) return@flow
    val insecureFallbacks = all.filter { it.isInsecureFallback }.associateBy { it.connection }
    val machineIdentifier = serverId.value
    var firstConnection: PlexConnection? = null
    suspend fun probe(url: String, connectTimeout: Duration): ConnectionTestResult {
        while (true) {
            when (val identity = probePlexIdentity(httpClient, url, machineIdentifier, connectTimeout)) {
                is PlexIdentityProbe.Busy -> delay(identity.retryAfter)
                is PlexIdentityProbe.Failed -> return ConnectionTestResult(false, identity.latencyMs, identity.error)
                is PlexIdentityProbe.Match ->
                    return PlexClient.testConnectionWithLatency(httpClient, url, accessToken, connectTimeout, clientIdentifier, deviceName)
            }
        }
    }

    raceEndpointCandidates(
        label = "Plex server connection",
        candidates = candidates,
        urlOf = { it.url },
        probe = { candidate, connectTimeout -> probe(candidate.url, connectTimeout) },
        measure = { measureIdentityLatency(httpClient, it.url, machineIdentifier) },
        isSuccess = { it.success },
        selectBestCandidate = ::selectBestCandidate,
        preferredUrl = preferredUri,
        fallbackOf = { insecureFallbacks[it.connection] },
        tierOf = { PlexServer.raceTier(it.connection) },
        displayTypeOf = { it.connection.displayType },
        // A connection URL carries no path or credentials: its scheme and host:port are the whole endpoint.
        describeFailure = { candidate, result ->
            "${candidate.url.substringBefore("://")} ${candidate.url.substringAfter("://")}, ${result.latencyMs}ms, ${result.error}"
        },
        onFirstSuccess = { _, result -> onFirstSuccess?.invoke(result) },
    ).collect { selection ->
        val upgrade: suspend () -> PlexConnectionCandidate? = {
            upgradeToHttps(selection.candidate) { url -> probe(url, MediaServerTimeouts.CONNECTION_RACE).success }
        }
        if (selection.phase == EndpointRacePhase.FIRST) {
            // The winner goes out before its HTTPS upgrade is probed: the upgrade must not gate startup.
            val first = selection.candidate.toConnection()
            firstConnection = first
            emit(first)
            val upgraded = upgrade()
            if (upgraded != null && upgraded.url != selection.candidate.url) {
                firstConnection = upgraded.toConnection()
                emit(upgraded.toConnection())
            }
        } else {
            val best = (upgrade() ?: selection.candidate).toConnection()
            if (best.uri != firstConnection?.uri) emit(best)
        }
    }
}

/**
 * Registers [urls]' hosts for redaction before a request can name one in the log. A `plex.direct` host isn't: its shape
 * goes wherever it shows, and a few servers' dozens of them would push other servers' names off the list.
 */
internal fun registerServerHosts(urls: List<String>) {
    for (url in urls) if (SimpleUri.parse(url)?.host?.endsWith(".plex.direct", ignoreCase = true) != true) LogRedaction.registerServerUrl(url)
}

private fun PlexConnectionCandidate.toConnection(): PlexConnection = if (url == connection.uri) connection else connection.copy(uri = url)

/**
 * The HTTPS twin of an http candidate when one can present a certificate (a plex.direct name, or a native hostname on
 * :32400) and [answers]; null otherwise.
 */
private suspend fun upgradeToHttps(candidate: PlexConnectionCandidate, answers: suspend (String) -> Boolean): PlexConnectionCandidate? {
    val current = candidate.url
    if (current.startsWith("https://")) return null
    var plexDirect = candidate.isPlexDirectUri
    val httpsUrl: String
    if (candidate.isPlexDirectUri) {
        if (!current.startsWith("http://")) return null
        httpsUrl = current.replaceFirst("http://", "https://")
    } else {
        // An IP literal can't present a certificate: its plex.direct alias can.
        val original = candidate.connection.uri
        httpsUrl = when {
            original.startsWith("https://") -> original
            original.startsWith("http://") -> original.replaceFirst("http://", "https://")
            else -> return null
        }
        val host = SimpleUri.parse(httpsUrl)?.host ?: return null
        if (host.lowercase().endsWith(".plex.direct")) {
            plexDirect = true
        } else if (!PlexServer.isNativePlexHostnameHttps(candidate.connection)) {
            return null
        }
    }
    if (httpsUrl == current || !answers(httpsUrl)) return null
    return PlexConnectionCandidate(candidate.connection.copy(protocol = "https", uri = httpsUrl), httpsUrl, plexDirect, true)
}

/** What an unauthenticated `GET /identity` found at an endpoint. */
internal sealed interface PlexIdentityProbe {
    /** The server asked for answered, after [latencyMs]. */
    data class Match(val latencyMs: Long) : PlexIdentityProbe

    /** A server that is there but busy ([busyRetryAfter]): ask again after [retryAfter]. */
    data class Busy(val retryAfter: Duration) : PlexIdentityProbe

    /** Unreachable, another server, or an answer that names no server. */
    data class Failed(val latencyMs: Long, val error: String) : PlexIdentityProbe
}

/**
 * An unauthenticated `GET {baseUrl}/identity`: [PlexIdentityProbe.Match] when it answers 200 with [machineIdentifier].
 * It carries no token, so an endpoint that turns out to be another server (a shared server's LAN address on this
 * network, whatever holds a home address elsewhere) learns nothing. [connectTimeout] bounds reaching it, [timeout] the
 * answer (none: waited for however slow).
 */
internal suspend fun probePlexIdentity(
    httpClient: HttpClient,
    baseUrl: String,
    machineIdentifier: String,
    connectTimeout: Duration = 5.seconds,
    timeout: Duration? = null,
): PlexIdentityProbe {
    val started = TimeSource.Monotonic.markNow()
    val client = MediaServerHttpClient(httpClient, baseUrl = baseUrl, connectTimeout = connectTimeout)
    return try {
        val response = client.get("/identity", headers = mapOf("Accept" to "application/json"), timeout = timeout)
        val latency = started.elapsedNow().inWholeMilliseconds
        val answered = response.data.mediaContainer()?.get("machineIdentifier").scalarString()
        when {
            response.statusCode == 200 && answered == machineIdentifier -> PlexIdentityProbe.Match(latency)
            response.statusCode == 200 -> PlexIdentityProbe.Failed(latency, "Another server")
            else -> response.busyRetryAfter()?.let { PlexIdentityProbe.Busy(it) } ?: PlexIdentityProbe.Failed(latency, "HTTP ${response.statusCode}")
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: MediaServerHttpException) {
        if (e.isCancellation) throw e
        PlexIdentityProbe.Failed(started.elapsedNow().inWholeMilliseconds, e.connectionTestError())
    } finally {
        client.close()
    }
}

/** Two sequential [probePlexIdentity]s: the first that doesn't match fails at once, else their integer mean latency. */
private suspend fun measureIdentityLatency(httpClient: HttpClient, baseUrl: String, machineIdentifier: String): ConnectionTestResult {
    var total = 0L
    repeat(MEASURE_ATTEMPTS) {
        val probe = probePlexIdentity(httpClient, baseUrl, machineIdentifier)
        if (probe !is PlexIdentityProbe.Match) return ConnectionTestResult(false, 0)
        total += probe.latencyMs
    }
    return ConnectionTestResult(true, total / MEASURE_ATTEMPTS)
}

private const val MEASURE_ATTEMPTS = 2

private fun selectBestCandidate(results: Map<PlexConnectionCandidate, ConnectionTestResult>): PlexConnectionCandidate? {
    fun best(entries: List<Map.Entry<PlexConnectionCandidate, ConnectionTestResult>>) = entries.sortedWith(
        compareBy<Map.Entry<PlexConnectionCandidate, ConnectionTestResult>> { it.key.connection.isIPv6 }
            .thenBy { !it.key.isHttps }
            .thenBy { it.value.latencyMs }
            .thenBy { !it.key.isPlexDirectUri },
    ).firstOrNull()?.key
    val entries = results.entries.toList()
    return best(entries.filter { it.key.connection.local && !it.key.connection.relay })
        ?: best(entries.filter { !it.key.connection.local && !it.key.connection.relay })
        ?: best(entries.filter { it.key.connection.relay })
}
