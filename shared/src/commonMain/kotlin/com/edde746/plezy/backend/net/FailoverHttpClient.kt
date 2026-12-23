package com.edde746.plezy.backend.net

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.log.Log
import io.ktor.client.HttpClient
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlin.concurrent.Volatile
import kotlin.concurrent.atomics.AtomicReference
import kotlin.concurrent.atomics.ExperimentalAtomicApi
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * A [MediaServerHttpClient] over a server's endpoints in priority order, moving to the next one when the current fails.
 *
 * Only GETs fail over by default; a POST does when its caller says replaying it is safe (`allowEndpointFailover`).
 * Failover triggers on a transient failure or a 5xx other than a busy answer ([busyRetryAfter]: the server is there,
 * and every endpoint of it would say the same), and only when no other failover is running and the endpoint list
 * hasn't changed since the request began. What happens then:
 * - a connection error: when the current endpoint still [validateCandidate]s, the request is sent once more in place
 *   (a dead pooled socket, not a dead server); otherwise the cascade;
 * - a timeout: when the current endpoint still answers it is kept (the request is resent in place with
 *   `retryTimeoutInPlace`, the timeout surfacing if that fails too); otherwise the cascade;
 * - a 5xx: when the current endpoint still answers, the 5xx is the server's answer; otherwise the cascade.
 *
 * The cascade validates the other endpoints, those after the current one first, and moves to the first that answers
 * ([onEndpointSwitch] with `persist = false`), then resends; an answer other than such a 5xx persists the switch
 * (`persist = true`). No candidate answering or the resend failing: requests stay on, or go back to, the endpoint they
 * were on, [onAllEndpointsExhausted] runs (not for a cancellation), and the original failure stands. When
 * [resetEndpoints] replaces the list while the resend is pending, the resend's outcome goes to the caller and the newer
 * endpoint state is left untouched.
 *
 * Without [startsVerified] none of the endpoints may be this server: nothing is sent until one [validateCandidate]s, the
 * current one asked first, and each request until then fails as a connection error after asking.
 *
 * Any request the server answers with a 401 or 403 (the token or the account refused) is reported to [onRequestRefused]
 * as it returns to its caller.
 *
 * Requests may come from any thread. The failover and its callbacks run on the thread of the request that failed: a
 * receiver that is confined to one thread moves to it.
 */
class FailoverHttpClient(
    http: HttpClient,
    baseUrl: String,
    defaultHeaders: Map<String, String>,
    private val logLabel: String,
    prioritizedEndpoints: List<String>,
    private val onEndpointSwitch: suspend (newBaseUrl: String, persist: Boolean) -> Unit,
    private val onAllEndpointsExhausted: (() -> Unit)? = null,
    private val onRequestRefused: (() -> Unit)? = null,
    private val validateCandidate: (suspend (candidateBaseUrl: String) -> Boolean)? = null,
    startsVerified: Boolean = true,
    connectTimeout: Duration = MediaServerTimeouts.CONNECT,
    responseTimeout: Duration = MediaServerTimeouts.RESPONSE,
    receiveTimeout: Duration = MediaServerTimeouts.RECEIVE,
) : MediaServerHttpClient(http, baseUrl, defaultHeaders, connectTimeout, responseTimeout, receiveTimeout) {
    private val endpointManager: EndpointFailoverManager? =
        if (prioritizedEndpoints.isNotEmpty()) EndpointFailoverManager(prioritizedEndpoints) else null
    // Held by the one failover running; requests failing meanwhile keep their own failure.
    private val failover = Mutex()

    @Volatile
    private var verified = startsVerified

    val endpoints: List<String> get() = endpointManager?.endpoints ?: emptyList()

    /**
     * [url] on the endpoint requests go to now: a download queued over another of the server's endpoints (a local
     * address away from home, a name that stopped resolving) continues over the current one. Null for a URL on none of
     * the server's endpoints and while none is verified: it must not get the token.
     */
    fun onCurrentEndpoint(url: String): String? {
        if (!verified) return null
        val current = baseUrl.trimEnd('/')
        val queuedOn = (endpoints.map { it.trimEnd('/') } + current).filter { url.startsWith("$it/") }.maxByOrNull { it.length } ?: return null
        return current + url.removePrefix(queuedOn)
    }

    /** Replaces the endpoint list, pointing at [currentBaseUrl] when it is in it. */
    fun resetEndpoints(prioritizedEndpoints: List<String>, currentBaseUrl: String? = null) {
        endpointManager?.reset(prioritizedEndpoints, currentBaseUrl)
    }

    override suspend fun get(path: String, query: Map<String, Any?>?, headers: Map<String, String>?, timeout: Duration?): MediaServerResponse =
        get(path, query, headers, timeout, allowEndpointFailover = true, retryTimeoutInPlace = false)

    suspend fun get(
        path: String,
        query: Map<String, Any?>? = null,
        headers: Map<String, String>? = null,
        timeout: Duration? = null,
        allowEndpointFailover: Boolean = true,
        retryTimeoutInPlace: Boolean = false,
    ): MediaServerResponse = sendWithFailover("GET", allowEndpointFailover, retryTimeoutInPlace) { super.get(path, query, headers, timeout) }

    override suspend fun post(path: String, query: Map<String, Any?>?, headers: Map<String, String>?, body: Any?, timeout: Duration?): MediaServerResponse =
        post(path, query, headers, body, timeout, allowEndpointFailover = false)

    suspend fun post(
        path: String,
        query: Map<String, Any?>? = null,
        headers: Map<String, String>? = null,
        body: Any? = null,
        timeout: Duration? = null,
        allowEndpointFailover: Boolean = false,
    ): MediaServerResponse = sendWithFailover("POST", allowEndpointFailover, false) { super.post(path, query, headers, body, timeout) }

    override suspend fun put(path: String, query: Map<String, Any?>?, headers: Map<String, String>?, body: Any?, timeout: Duration?): MediaServerResponse =
        sendWithFailover("PUT", false, false) { super.put(path, query, headers, body, timeout) }

    override suspend fun delete(path: String, query: Map<String, Any?>?, headers: Map<String, String>?, timeout: Duration?): MediaServerResponse =
        sendWithFailover("DELETE", false, false) { super.delete(path, query, headers, timeout) }

    private suspend fun sendWithFailover(
        verb: String,
        allowEndpointFailover: Boolean,
        retryTimeoutInPlace: Boolean,
        send: suspend () -> MediaServerResponse,
    ): MediaServerResponse {
        val response = sendFailingOver(verb, allowEndpointFailover, retryTimeoutInPlace, send)
        if (response.statusCode == 401 || response.statusCode == 403) onRequestRefused?.invoke()
        return response
    }

    private suspend fun sendFailingOver(
        verb: String,
        allowEndpointFailover: Boolean,
        retryTimeoutInPlace: Boolean,
        send: suspend () -> MediaServerResponse,
    ): MediaServerResponse {
        if (!verified) verifyEndpoint()
        val generation = endpointManager?.generation
        val response = try {
            send()
        } catch (e: MediaServerHttpException) {
            if (!allowEndpointFailover || !shouldAttemptFailover(e) || !canFailover(generation)) throw e
            return failoverOnce(verb, send, e.type, retryTimeoutInPlace) ?: throw e
        }
        if (!allowEndpointFailover || !isFailoverStatus(response) || !canFailover(generation)) return response
        return failoverOnce(verb, send, null, false) ?: response
    }

    /** Moves to the first endpoint that validates; throws when none does or another request is asking them. */
    private suspend fun verifyEndpoint() {
        val manager = endpointManager
        if (manager != null && failover.tryLock()) {
            try {
                val answering = (listOf(manager.current) + manager.endpoints).distinct().firstOrNull { validate(it) }
                if (answering != null) {
                    if (manager.moveTo(answering)) onEndpointSwitch(answering, true)
                    verified = true
                    return
                }
                onAllEndpointsExhausted?.invoke()
            } finally {
                failover.unlock()
            }
        }
        throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "No $logLabel endpoint answered as this server")
    }

    private fun canFailover(requestGeneration: Int?): Boolean {
        val manager = endpointManager ?: return false
        return !failover.isLocked && requestGeneration == manager.generation
    }

    private suspend fun failoverOnce(
        verb: String,
        send: suspend () -> MediaServerResponse,
        failure: MediaServerHttpErrorType?,
        retryTimeoutInPlace: Boolean,
    ): MediaServerResponse? {
        val manager = endpointManager!!
        if (!failover.tryLock()) return null
        val generation = manager.generation
        try {
            when (failure) {
                MediaServerHttpErrorType.CONNECTION_ERROR -> {
                    if (currentEndpointAnswers(manager)) {
                        resendInPlace(manager, generation, verb, "connection error", send)?.let { return it }
                    }
                    if (manager.generation != generation) return null
                }
                MediaServerHttpErrorType.CONNECTION_TIMEOUT, MediaServerHttpErrorType.RECEIVE_TIMEOUT -> {
                    if (currentEndpointAnswers(manager)) {
                        if (retryTimeoutInPlace) return resendInPlace(manager, generation, verb, "timeout", send)
                        Log.i(TAG) { "$logLabel endpoint still answers after $verb timeout, keeping it" }
                        return null
                    }
                    if (manager.generation != generation) return null
                }
                else -> {
                    if (currentEndpointAnswers(manager) || manager.generation != generation) return null
                }
            }
            return cascade(manager, verb, send)
        } finally {
            failover.unlock()
        }
    }

    private suspend fun currentEndpointAnswers(manager: EndpointFailoverManager): Boolean = validate(manager.current)

    private suspend fun validate(candidate: String): Boolean {
        val validator = validateCandidate ?: return false
        return try {
            validator(candidate)
        } catch (e: CancellationException) {
            throw e
        } catch (e: MediaServerHttpException) {
            if (e.isCancellation) throw e
            false
        } catch (e: Exception) {
            false
        }
    }

    private suspend fun resendInPlace(
        manager: EndpointFailoverManager,
        generation: Int,
        verb: String,
        failure: String,
        send: suspend () -> MediaServerResponse,
    ): MediaServerResponse? {
        if (manager.generation != generation) return null
        Log.i(TAG) { "$logLabel endpoint still answers after $verb $failure, retrying in place" }
        return try {
            val response = send()
            if (isFailoverStatus(response)) null else response
        } catch (e: MediaServerHttpException) {
            if (e.isCancellation || !shouldAttemptFailover(e)) throw e
            null
        }
    }

    private suspend fun cascade(manager: EndpointFailoverManager, verb: String, send: suspend () -> MediaServerResponse): MediaServerResponse? {
        val candidateGeneration = manager.generation
        val endpoints = manager.endpoints
        val accepted = manager.current
        val position = endpoints.indexOf(accepted)
        // Set once the cursor moves; a concurrent resetEndpoints (background promotion) takes ownership away from us,
        // and then the newer state is left alone.
        var ownedEndpoint: String? = null
        var ownedGeneration = -1
        fun ownsState() = ownedEndpoint != null && ownedGeneration == manager.generation && manager.current == ownedEndpoint
        try {
            val selected = (endpoints.drop(position + 1) + endpoints.take(position)).firstOrNull { candidate ->
                validateCandidate == null || validate(candidate)
            }
            if (manager.generation != candidateGeneration) return null
            if (selected == null) {
                // Validation runs before the cursor moves, so the last accepted endpoint stays authoritative.
                onAllEndpointsExhausted?.invoke()
                return null
            }
            if (!manager.moveTo(selected)) return null
            ownedEndpoint = selected
            ownedGeneration = manager.generation
            Log.i(TAG) { "Switching $logLabel endpoint after $verb failure" }
            onEndpointSwitch(selected, false)
            val response = send()
            if (!ownsState()) return response
            if (!isFailoverStatus(response)) {
                Log.i(TAG) { "$logLabel endpoint failover retry succeeded" }
                onEndpointSwitch(selected, true)
                return response
            }
            goBack(manager, accepted)
            onAllEndpointsExhausted?.invoke()
            return response
        } catch (e: Throwable) {
            if (ownsState()) {
                goBack(manager, accepted)
                val cancelled = e is CancellationException || (e is MediaServerHttpException && e.isCancellation)
                if (!cancelled) onAllEndpointsExhausted?.invoke()
            }
            throw e
        }
    }

    private suspend fun goBack(manager: EndpointFailoverManager, endpoint: String) {
        if (manager.moveTo(endpoint)) onEndpointSwitch(endpoint, false)
    }

    private companion object {
        const val TAG = "FailoverHttp"

        fun isServerError(status: Int?) = status != null && status in 500..599

        fun isFailoverStatus(response: MediaServerResponse) = isServerError(response.statusCode) && response.busyRetryAfter() == null

        fun shouldAttemptFailover(e: MediaServerHttpException) = e.isTransient || isServerError(e.statusCode)
    }
}

/**
 * A server's endpoints in priority order and which one is current. Empty and duplicate URLs are dropped; an empty list
 * throws. [generation] changes on every move and reset, so a request started on an older list knows it is stale. Safe
 * from any thread: every read sees one consistent list and position.
 */
@OptIn(ExperimentalAtomicApi::class)
class EndpointFailoverManager(urls: List<String>) {
    private class State(val list: List<String>, val index: Int, val generation: Int)

    private val state = AtomicReference(State(sanitize(urls), 0, 0))

    val generation: Int get() = state.load().generation
    val endpoints: List<String> get() = state.load().list
    val current: String get() = state.load().let { it.list[it.index] }

    /** Makes [url] the current endpoint; false when it already is, or isn't in the list. */
    fun moveTo(url: String): Boolean = change {
        val index = it.list.indexOf(url)
        if (index < 0 || index == it.index) null else State(it.list, index, it.generation + 1)
    }

    fun reset(urls: List<String>, currentBaseUrl: String? = null) {
        val list = sanitize(urls)
        val index = currentBaseUrl?.let { list.indexOf(it) }?.takeIf { it >= 0 } ?: 0
        change { State(list, index, it.generation + 1) }
    }

    /** Applies [next] atomically; false when [next] declines the change. */
    private inline fun change(next: (State) -> State?): Boolean {
        while (true) {
            val seen = state.load()
            val updated = next(seen) ?: return false
            if (state.compareAndSet(seen, updated)) return true
        }
    }

    private companion object {
        fun sanitize(urls: List<String>): List<String> {
            val sanitized = urls.filter { it.isNotEmpty() }.distinct()
            require(sanitized.isNotEmpty()) { "At least one endpoint is required" }
            return sanitized
        }
    }
}

/**
 * How long a busy server asks to be left alone: a 503 with `Retry-After` in seconds (Plex answers every request so
 * while it starts up or migrates its database), at least 1 s and at most [BUSY_RECHECK_MAX] so a long estimate is
 * still checked on; null for any other answer.
 */
fun MediaServerResponse.busyRetryAfter(): Duration? {
    if (statusCode != 503) return null
    val value = headers.entries.firstOrNull { it.key.equals(HttpHeaders.RetryAfter, ignoreCase = true) }?.value
    val seconds = value?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: return null
    return seconds.seconds.coerceIn(1.seconds, BUSY_RECHECK_MAX)
}

private val BUSY_RECHECK_MAX = 30.seconds
