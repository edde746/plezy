package com.edde746.plezy.trackers.relay

import com.edde746.plezy.catalog.flexibleLong
import com.edde746.plezy.catalog.string
import com.edde746.plezy.log.Log
import com.edde746.plezy.net.readBody
import dev.edde746.trackers.OAuthRelay
import dev.edde746.trackers.RelayResult
import dev.edde746.trackers.RelayStart
import dev.edde746.trackers.TrackerException
import dev.edde746.trackers.TrackerService
import dev.edde746.trackers.TrackerSetup
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.expectSuccess
import io.ktor.client.request.header
import io.ktor.client.request.prepareRequest
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.utils.io.readBuffer
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.readString
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * The app's side of Plezy's OAuth relay at [baseUrl] (MyAnimeList and AniList, whose secrets only the relay holds).
 *
 * [start] opens a relay session (`POST /auth/start`); the user opens its URL on any device and authorizes there, while
 * [poll] long-polls `GET /auth/result` for the outcome. The relay holds each poll up to 50 s and answers 204 when nothing
 * happened yet, so a poll gets [POLL_TIMEOUT]: one that times out is sent again at once, a 204 too. A transport failure
 * and a proxy's 502 to 504 are sent again after [RETRY_DELAY], a 429 after its `Retry-After` (else [RETRY_DELAY]). All
 * of it, waits included, lasts as long as the relay's session ([SESSION_TIMEOUT]), then fails as the last poll did. A
 * 410 is a session expired or used up.
 * Failures carry fixed categories, never a body. The relay never sends the user back to this device's browser, so
 * [start] gives no browser URL and [collect] has nothing to collect.
 */
class OAuthRelayClient internal constructor(
    http: HttpClient,
    baseUrl: String,
    private val maxBodyBytes: Long,
) : OAuthRelay {
    constructor(http: HttpClient, baseUrl: String) : this(http, baseUrl, TrackerSetup.DEFAULT_MAX_BODY_BYTES)

    private val base = baseUrl.trimEnd('/')

    // A held poll sends nothing for up to 50 s: longer than the app client's idle socket timeout.
    private val http: HttpClient = http.config { install(HttpTimeout) { socketTimeoutMillis = (POLL_TIMEOUT + 5.seconds).inWholeMilliseconds } }

    override suspend fun start(service: TrackerService, redirectUri: String?): RelayStart {
        val response = exchange(service, HttpMethod.Post, "$base/auth/start", buildJsonObject { put("service", service.id) }, START_TIMEOUT)
            ?: throw TrackerException.Network(service, RelayTimeout(START_TIMEOUT))
        if (response.status != 200) throw TrackerException.SignIn(service, "OAuth relay start failed: HTTP ${response.status}")
        val body = response.fields()
        val session = body["session"].string
        val url = body["url"].string
        if (session == null || url == null) throw TrackerException.SignIn(service, "OAuth relay start answer unreadable")
        return RelayStart(session, url)
    }

    override suspend fun poll(service: TrackerService, session: String): RelayResult? {
        val expired = TrackerException.SignIn(service, "OAuth relay session expired or already used")
        var last: TrackerException = expired
        val outcome = withTimeoutOrNull(SESSION_TIMEOUT) {
            Outcome(pollUntilAnswered(service, "$base/auth/result?session=${session.encodeURLParameter()}") { last = it ?: expired })
        }
        return if (outcome != null) outcome.result else throw last
    }

    /** How the user's sign-in ended: with its tokens, or `null` when they cancelled it. */
    private class Outcome(val result: RelayResult?)

    /** Polls [url] until it has the outcome; [onUnanswered] gets each poll's failure, `null` when nothing happened yet. */
    private suspend fun pollUntilAnswered(service: TrackerService, url: String, onUnanswered: (TrackerException?) -> Unit): RelayResult? {
        while (true) {
            val response = try {
                // A poll the relay held past its timeout is sent again at once.
                exchange(service, HttpMethod.Get, url, body = null, POLL_TIMEOUT)
            } catch (e: TrackerException.Network) {
                onUnanswered(e)
                Log.d(TAG) { "${service.id} relay poll failed (${e.cause?.let { it::class.simpleName }}), retrying" }
                delay(RETRY_DELAY)
                continue
            }
            if (response == null || response.status == 204) {
                onUnanswered(null)
                continue
            }
            when {
                response.status == 410 -> throw TrackerException.SignIn(service, "OAuth relay session expired or already used")
                response.status == 429 || response.status in 502..504 -> {
                    onUnanswered(TrackerException.SignIn(service, "OAuth relay poll failed: HTTP ${response.status}"))
                    val retryAfter = response.headers[HttpHeaders.RetryAfter]?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                    delay(retryAfter?.seconds ?: RETRY_DELAY)
                    continue
                }
                response.status != 200 -> throw TrackerException.SignIn(service, "OAuth relay poll failed: HTTP ${response.status}")
            }
            val body = response.fields()
            when (val error = body["error"].string) {
                null -> Unit
                // The user cancelled in the browser: not a failure.
                ACCESS_DENIED -> return null
                else -> throw TrackerException.SignIn(service, "OAuth relay failed: ${category(error)}")
            }
            val accessToken = body["accessToken"].string?.takeIf { it.isNotEmpty() }
                ?: throw TrackerException.SignIn(service, "OAuth relay answer unreadable")
            return RelayResult(accessToken, body["refreshToken"].string, body["expiresIn"].flexibleLong)
        }
    }

    /** Plezy's relay never sends the user back to this device's browser ([start] names no redirect). */
    override suspend fun collect(service: TrackerService, session: String, proof: String): RelayResult =
        throw TrackerException.SignIn(service, "OAuth relay has no browser return")

    /** One relay answer. */
    private class Answer(val status: Int, val headers: Headers, val text: String) {
        /** The body's fields; none when it isn't a JSON object. */
        fun fields(): JsonObject = try {
            json.parseToJsonElement(text) as? JsonObject
        } catch (e: SerializationException) {
            null
        } ?: JsonObject(emptyMap())
    }

    /**
     * Sends one request to the relay for [service]: its answer, at most [maxBodyBytes] of body, or `null` when none
     * came within [timeout].
     *
     * @throws TrackerException.Network when it never got an answer (a transport failure, an answer over the cap).
     */
    private suspend fun exchange(service: TrackerService, method: HttpMethod, url: String, body: JsonObject?, timeout: Duration): Answer? = try {
        withTimeoutOrNull(timeout) {
            http.prepareRequest(url) {
                this.method = method
                expectSuccess = false
                header(HttpHeaders.Accept, ContentType.Application.Json.toString())
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }.execute { response ->
                val bytes = response.readBody { it.readBuffer(maxBodyBytes + 1) }
                check(bytes.size <= maxBodyBytes) { "the relay answered more than $maxBodyBytes bytes" }
                Answer(response.status.value, response.headers, bytes.readString())
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        throw TrackerException.Network(service, e)
    }

    /** The cause of a [TrackerException.Network] for a start that got no answer within its timeout. */
    private class RelayTimeout(timeout: Duration) : Exception("no answer within $timeout")

    companion object {
        private const val TAG = "trackers"
        private const val ACCESS_DENIED = "access_denied"

        private val json = Json { ignoreUnknownKeys = true }

        /** How long opening a relay session may take. */
        val START_TIMEOUT: Duration = 15.seconds

        /** How long one long-poll may take: past the relay's 50 s hold. */
        val POLL_TIMEOUT: Duration = 65.seconds

        /** The wait after a transport failure or a proxy's error, and after a 429 that names none. */
        val RETRY_DELAY: Duration = 2.seconds

        /** The relay session's lifetime: no poll goes on past it. */
        val SESSION_TIMEOUT: Duration = 10.minutes

        /** The relay's error [code] as a fixed category: the relay's own words are never kept. */
        private fun category(code: String): String = when (code) {
            "missing_code" -> "missing authorization code"
            "exchange_failed" -> "token exchange failed"
            else -> "upstream authorization failed"
        }
    }
}
