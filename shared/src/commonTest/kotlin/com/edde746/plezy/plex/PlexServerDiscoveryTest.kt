package com.edde746.plezy.plex

import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.log.Log
import com.edde746.plezy.settings.PlexCustomAddressMode
import com.edde746.plezy.settings.PlexServerAddressConfig
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class PlexServerDiscoveryTest {
    private val logs = mutableListOf<String>()
    private val originalSink = Log.sink

    @BeforeTest
    fun captureLogs() {
        Log.sink = Log.Sink { _, _, message, _ -> logs += message }
    }

    @AfterTest
    fun restoreLogs() {
        Log.sink = originalSink
        PlexCustomAddresses.applySettings(emptyMap(), null)
    }

    /** An owned server, on this device's network and accepting cleartext unless [httpsRequired]. */
    private fun server(vararg connections: PlexConnection, httpsRequired: Boolean = false) = PlexServer.fromJson(
        buildJsonObject {
            put("name", "Home Server")
            put("clientIdentifier", "srv-1")
            put("accessToken", "token-1")
            put("owned", true)
            put("httpsRequired", httpsRequired)
            put("publicAddressMatches", true)
            put("connections", JsonArray(connections.map { it.toJson() }))
        },
    )

    private fun http(port: Int, local: Boolean = true, ipv6: Boolean = false, address: String = "127.0.0.1") =
        PlexConnection("http", address, port, "http://127.0.0.1:$port", local = local, relay = false, ipv6 = ipv6)

    private fun https(port: Int) = PlexConnection("https", "127.0.0.1", port, "https://127.0.0.1:$port", local = true, relay = false, ipv6 = false)

    private fun MockRequestHandleScope.answer(machineIdentifier: String = "srv-1") =
        respond("""{"MediaContainer":{"machineIdentifier":"$machineIdentifier"}}""", headers = headersOf(HttpHeaders.ContentType, "application/json"))

    /** One request the fake servers saw, at virtual [atMs]. */
    private data class Seen(val url: String, val path: String, val token: String?, val atMs: Long)

    private class Fake(val http: HttpClient, val seen: List<Seen>) {
        val withToken: List<Seen> get() = seen.filter { it.token != null }
    }

    private fun TestScope.fake(handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData): Fake {
        val seen = mutableListOf<Seen>()
        val http = HttpClient(
            MockEngine(
                MockEngineConfig().apply {
                    dispatcher = StandardTestDispatcher(testScheduler)
                    addHandler { request ->
                        val base = "${request.url.protocol.name}://${request.url.host}:${request.url.port}"
                        seen += Seen(base, request.url.encodedPath, request.headers["X-Plex-Token"], testScheduler.currentTime)
                        handler(request)
                    }
                },
            ),
        ) { install(HttpTimeout) }
        return Fake(http, seen)
    }

    /** Answers per port: a delay in ms (virtual time), or null for a server error. */
    private fun TestScope.client(delays: Map<Int, Long?>) = fake { request ->
        val d = delays[request.url.port]
        if (d == null) {
            respondError(HttpStatusCode.ServiceUnavailable)
        } else {
            delay(d)
            answer()
        }
    }.http

    @Test
    fun `keeps a slower IPv4 endpoint over a faster IPv6 sibling in both race phases`() = runTest {
        val s = server(http(2, ipv6 = true, address = "::1"), http(1))
        val emitted = s.findBestWorkingConnection(client(mapOf(1 to 100L, 2 to 0L))).toList().map { it.uri }
        assertEquals(listOf("http://127.0.0.1:1"), emitted)
    }

    @Test
    fun `accepts an IPv6 endpoint once every IPv4 sibling has failed`() = runTest {
        val s = server(http(2, ipv6 = true, address = "::1"), http(1))
        val emitted = s.findBestWorkingConnection(client(mapOf(1 to null, 2 to 0L))).toList().map { it.uri }
        assertEquals(listOf("http://127.0.0.1:2"), emitted)
    }

    @Test
    fun `uses a local endpoint that takes seconds to answer`() = runTest {
        val s = server(http(1))
        val emitted = s.findBestWorkingConnection(client(mapOf(1 to 4_000L))).toList().map { it.uri }
        assertEquals(listOf("http://127.0.0.1:1"), emitted)
    }

    @Test
    fun `an IPv4 endpoint that never answers holds its IPv6 sibling no longer than the race timeout`() = runTest {
        val s = server(http(2, ipv6 = true, address = "::1"), http(1))
        val first = s.findBestWorkingConnection(client(mapOf(1 to 10.minutes.inWholeMilliseconds, 2 to 0L))).first()
        assertEquals("http://127.0.0.1:2", first.uri)
        assertEquals(MediaServerTimeouts.CONNECTION_RACE.inWholeMilliseconds, testScheduler.currentTime)
    }

    @Test
    fun `emits nothing when every candidate fails`() = runTest {
        val s = server(http(1))
        assertEquals(emptyList(), s.findBestWorkingConnection(client(emptyMap())).toList())
    }

    @Test
    fun `the token goes only to the endpoint that names this server and never in the latency sweep`() = runTest {
        // Port 1 is another server at an address this one publishes: it answers first, and is passed over.
        val f = fake { request ->
            if (request.url.port == 1) answer("someone-else") else answer().also { delay(100) }
        }
        val emitted = server(http(1), http(2)).findBestWorkingConnection(f.http).toList().map { it.uri }

        assertEquals(listOf("http://127.0.0.1:2"), emitted)
        assertEquals(listOf("http://127.0.0.1:2" to "/"), f.withToken.map { it.url to it.path })
        assertTrue(f.seen.filter { it.url == "http://127.0.0.1:1" }.all { it.path == "/identity" })
    }

    @Test
    fun `a cleartext twin is tried only after its https connection failed and never in the sweep`() = runTest {
        val f = fake { request ->
            if (request.url.protocol.name == "https") {
                delay(50)
                respondError(HttpStatusCode.BadGateway)
            } else {
                answer()
            }
        }
        val emitted = server(https(5)).findBestWorkingConnection(f.http).toList().map { it.uri }

        assertEquals(listOf("http://127.0.0.1:5"), emitted)
        val cleartext = f.seen.filter { it.url.startsWith("http://") }
        assertEquals(listOf("/identity", "/"), cleartext.map { it.path })
        assertTrue(cleartext.first().atMs >= 50, "the twin waited for its https connection to fail")
        assertEquals(null, cleartext.first().token)
    }

    @Test
    fun `a server that requires secure connections gets no cleartext twin`() = runTest {
        val f = fake { request -> if (request.url.protocol.name == "https") respondError(HttpStatusCode.BadGateway) else answer() }
        val emitted = server(https(5), httpsRequired = true).findBestWorkingConnection(f.http).toList()

        assertEquals(emptyList(), emitted)
        assertTrue(f.seen.none { it.url.startsWith("http://") })
    }

    @Test
    fun `a server starting up is asked again after the wait it names and then connects`() = runTest {
        var busy = true
        val f = fake { request ->
            when {
                request.url.encodedPath == "/identity" && busy -> {
                    busy = false
                    respond(
                        """{"Response":{"code":503,"title":"Maintenance","state":"databaseMigration"}}""",
                        HttpStatusCode.ServiceUnavailable,
                        headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.RetryAfter to listOf("5")),
                    )
                }
                else -> answer()
            }
        }
        val first = server(http(1)).findBestWorkingConnection(f.http).first()

        assertEquals("http://127.0.0.1:1", first.uri)
        assertEquals(5_000L, f.withToken.single().atMs)
    }

    @Test
    fun `a refused token and a timeout are logged apart with their endpoint and never the token`() = runTest {
        val f = fake { request ->
            when {
                request.url.port == 2 -> throw ConnectTimeoutException("Connect timeout has expired")
                request.url.encodedPath == "/" -> respondError(HttpStatusCode.Unauthorized)
                else -> answer()
            }
        }
        assertEquals(emptyList(), server(http(1), http(2)).findBestWorkingConnection(f.http).toList())

        val failures = logs.filter { "endpoint candidate failed" in it }
        assertEquals(2, failures.size)
        assertTrue(failures.any { ":1, " in it && it.endsWith(", HTTP 401)") }, "$failures")
        assertTrue(failures.any { ":2, " in it && "Connection timeout: ConnectTimeoutException: Connect timeout has expired" in it }, "$failures")
        assertTrue(failures.all { "(Local, http " in it }, "$failures")
        assertTrue(logs.none { "token-1" in it }, "$logs")
    }

    @Test
    fun `custom endpoint gets tier 0 priority over a faster published IPv4 sibling`() = runTest {
        PlexCustomAddresses.applySettings(
            configs = mapOf("srv-1" to PlexServerAddressConfig(listOf("http://127.0.0.1:10"))),
            globalMode = PlexCustomAddressMode.PREFER_CUSTOM,
        )
        val s = server(http(1))
        // Per-request 400ms (800ms for /identity + /) outlasts the 300ms head start so both race,
        // while staying under the 2s tier-hold window so tier 0 holds and beats tier 1.
        val emitted = s.findBestWorkingConnection(client(mapOf(1 to 0L, 10 to 400L))).toList().map { it.uri }
        assertEquals(listOf("http://127.0.0.1:10"), emitted)
    }

    @Test
    fun `customOrder picks the earlier configured custom URL over a faster later one`() = runTest {
        PlexCustomAddresses.applySettings(
            configs = mapOf(
                "srv-1" to PlexServerAddressConfig(listOf("http://127.0.0.1:10", "http://127.0.0.1:20")),
            ),
            globalMode = PlexCustomAddressMode.CUSTOM_ONLY,
        )
        val s = server(http(1))
        // Canonical preferredUri matches the second custom URL so Phase 1 emits :20 quickly,
        // then Phase 2 switches to :10 because customOrder outranks latency.
        val emitted = s.findBestWorkingConnection(
            httpClient = client(mapOf(10 to 80L, 20 to 10L)),
            preferredUri = "HTTP://127.0.0.1:20/",
        ).toList().map { it.uri }
        assertEquals(listOf("http://127.0.0.1:20", "http://127.0.0.1:10"), emitted)
    }

    @Test
    fun `upgradeToHttps is skipped for an HTTP custom candidate`() = runTest {
        val customHttp = "http://127-0-0-1.abc.plex.direct:32400"
        PlexCustomAddresses.applySettings(
            configs = mapOf("srv-1" to PlexServerAddressConfig(listOf(customHttp))),
            globalMode = PlexCustomAddressMode.CUSTOM_ONLY,
        )
        val f = fake { answer() }
        val emitted = server(http(1)).findBestWorkingConnection(f.http).toList().map { it.uri }
        assertEquals(listOf(customHttp), emitted)
        assertTrue(f.seen.none { it.url.startsWith("https://") }, "custom HTTP URL must not probe HTTPS: ${f.seen}")
    }

    @Test
    fun `probePlexIdentity reports WrongServer Busy Failed and sanitized invalid URL`() = runTest {
        val f = fake { request ->
            when (request.url.port) {
                1 -> answer("other-server")
                2 -> respond(
                    """{"Response":{"code":503,"title":"Maintenance","state":"databaseMigration"}}""",
                    HttpStatusCode.ServiceUnavailable,
                    headersOf(HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.RetryAfter to listOf("5")),
                )
                else -> respondError(HttpStatusCode.InternalServerError)
            }
        }
        assertIs<PlexIdentityProbe.WrongServer>(probePlexIdentity(f.http, "http://127.0.0.1:1", "srv-1"))

        val busy = assertIs<PlexIdentityProbe.Busy>(probePlexIdentity(f.http, "http://127.0.0.1:2", "srv-1"))
        assertEquals(5.seconds, busy.retryAfter)

        val failed = assertIs<PlexIdentityProbe.Failed>(probePlexIdentity(f.http, "http://127.0.0.1:3", "srv-1"))
        assertEquals("HTTP 500", failed.error)

        for (badUrl in listOf("http://[::1", "http://127.0.0.1:notaport")) {
            val invalid = assertIs<PlexIdentityProbe.Failed>(probePlexIdentity(f.http, badUrl, "srv-1"))
            assertEquals("Invalid URL", invalid.error, badUrl)
        }
    }
}
