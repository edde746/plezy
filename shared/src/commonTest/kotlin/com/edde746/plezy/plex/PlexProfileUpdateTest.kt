package com.edde746.plezy.plex

import com.edde746.plezy.servers.PlexTvUser
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.MediaServerUrlException
import com.edde746.plezy.backend.PlaybackReportMetadata
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.EndpointNetworkClass
import com.edde746.plezy.servers.PlexProfileScopeId
import com.edde746.plezy.servers.RacedEndpoint
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.network.sockets.ConnectTimeoutException
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class PlexProfileUpdateTest {
    private val identity = """{"MediaContainer":{"machineIdentifier":"$TEST_SERVER_ID"}}"""
    private val emptyProviders = """{"MediaContainer":{"MediaProvider":[]}}"""
    private val providersWithLibrary = """{"MediaContainer":{"MediaProvider":[{"identifier":"com.plexapp.plugins.library","Feature":[
        {"type":"content","Directory":[{"id":"1","key":"/library/sections/1","type":"movie","title":"Movies"}]}]}]}}"""

    private fun scope(profile: String) = PlexProfileScopeId.of(ServerId(TEST_SERVER_ID), profile)

    private val HttpRequestData.token: String? get() = headers["X-Plex-Token"]

    @Test
    fun `only another token starts a new session`() = runTest {
        val client = testPlexClient({ request ->
            if (request.url.encodedPath == "/") jsonResponse(identity) else jsonResponse(emptyProviders)
        })
        val initial = client.authenticationSessionId

        client.applyLanguage("fr")
        assertSame(initial, client.authenticationSessionId)
        assertTrue(client.applyToken(TEST_TOKEN))
        assertSame(initial, client.authenticationSessionId)

        assertTrue(client.applyToken("rotated-token"))
        val rotated = client.authenticationSessionId
        assertNotSame(initial, rotated)

        assertTrue(client.applyToken(TEST_TOKEN))
        assertNotSame(initial, client.authenticationSessionId)
        assertNotSame(rotated, client.authenticationSessionId)
        client.close()
    }

    @Test
    fun `a client for another profile leaves the first its account through a late stop and a switch back`() = runTest {
        val held = CompletableDeferred<Unit>()
        val timelines = mutableListOf<Pair<String?, String?>>()
        val client = testPlexClient(
            { request ->
                when (request.url.encodedPath) {
                    "/" -> jsonResponse(identity)
                    "/:/timeline" -> {
                        timelines += request.token to request.url.parameters["state"]
                        if (timelines.size == 1) held.await()
                        jsonResponse("{}")
                    }
                    else -> jsonResponse(providersWithLibrary)
                }
            },
            token = "token-a",
            prioritizedEndpoints = listOf(TEST_BASE_URL, "https://other.test"),
            scope = backgroundScope,
            requests = StandardTestDispatcher(testScheduler),
        )
        suspend fun PlexClient.stop() = reportPlaybackStopped("9", 5.seconds, 60.seconds, "session", null, null, null, null, PlaybackReportMetadata())
        val playing = launch { client.reportPlaybackProgress("9", 5.seconds, 60.seconds, false, "session", null, null, null, null, null) }
        runCurrent()

        client.applyLanguage("fr")
        val b = client.forProfile("token-b", scope("b"), RecordingPlexClientEvents()) as PlexClient
        val stop = launch { client.stop() }
        val again = b.forProfile("token-a2", testProfileScope, RecordingPlexClientEvents()) as PlexClient
        held.complete(Unit)
        joinAll(playing, stop)

        assertEquals(listOf<Pair<String?, String?>>("token-a" to "playing", "token-a" to "stopped"), timelines)
        assertEquals("token-a" to testProfileScope, client.config.token to client.profileScopeId)
        assertEquals("token-b" to scope("b"), b.config.token to b.profileScopeId)
        assertEquals(listOf("1"), b.providers.libraries.map { it.id })
        assertEquals("fr", b.config.languageCode)
        assertEquals(client.http.endpoints, b.http.endpoints)

        again.stop()
        assertEquals("token-a2", timelines.last().first)
        listOf(client, b, again).forEach(PlexClient::close)
    }

    @Test
    fun `rejected credentials and a different server identity preserve the committed session`() = runTest {
        val client = testPlexClient({ request ->
            assertEquals("/", request.url.encodedPath)
            if (request.token == "rejected") {
                jsonResponse("Unauthorized", 401)
            } else {
                jsonResponse("""{"MediaContainer":{"machineIdentifier":"other-server"}}""")
            }
        })
        val initial = client.authenticationSessionId

        assertEquals(401, assertFailsWith<MediaServerHttpException> { client.applyToken("rejected") }.statusCode)
        assertFailsWith<MediaServerUrlException> { client.applyToken("wrong-server") }
        assertEquals(401, assertFailsWith<MediaServerHttpException> { client.forProfile("rejected", scope("b"), RecordingPlexClientEvents()) }.statusCode)
        assertFailsWith<MediaServerUrlException> { client.forProfile("wrong-server", scope("b"), RecordingPlexClientEvents()) }
        assertSame(initial, client.authenticationSessionId)
        assertEquals(TEST_TOKEN, client.config.token)
        client.close()
    }

    @Test
    fun `a superseded update cannot replace the winning session`() = runTest {
        for (blockedPath in listOf("/", "/media/providers")) {
            val started = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val client = testPlexClient({ request ->
                if (request.token == "older-token" && request.url.encodedPath == blockedPath) {
                    started.complete(Unit)
                    release.await()
                }
                if (request.url.encodedPath == "/") jsonResponse(identity) else jsonResponse(emptyProviders)
            })
            val initial = client.authenticationSessionId

            val older = async { client.applyToken("older-token") }
            started.await()
            assertSame(initial, client.authenticationSessionId, "validation is not a commit")
            assertTrue(client.applyToken("winning-token"))
            val winner = client.authenticationSessionId
            assertNotSame(initial, winner)
            release.complete(Unit)

            assertFalse(older.await(), blockedPath)
            assertSame(winner, client.authenticationSessionId)
            assertEquals("winning-token", client.config.token)
            client.close()
        }
    }

    @Test
    fun `a language applied while a new token is checked is kept with it`() = runTest {
        val providers = CompletableDeferred<Unit>()
        val seen = mutableListOf<HttpRequestData>()
        val client = testPlexClient(
            { request ->
                seen += request
                if (request.url.encodedPath == "/media/providers" && request.token == "token-b") providers.await()
                if (request.url.encodedPath == "/") jsonResponse(identity) else jsonResponse(providersWithLibrary)
            },
            scope = backgroundScope,
            requests = StandardTestDispatcher(testScheduler),
        )
        val update = async { client.applyToken("token-b") }
        runCurrent()
        assertEquals("/media/providers", seen.last().url.encodedPath, "the update waits for the providers under it")

        client.applyLanguage("fr")
        providers.complete(Unit)
        assertTrue(update.await())

        assertEquals("token-b", client.config.token)
        assertEquals("fr", client.config.languageCode)
        client.fetchChildren("9")
        assertEquals("token-b" to "fr", seen.last().token to seen.last().headers["X-Plex-Language"], "one request carries both")
        client.close()
    }

    /** One row titled with the token it was asked under, of [total]: an answer says whose it is. */
    private fun MockRequestHandleScope.rowUnderItsToken(request: HttpRequestData, total: Int = 1) = jsonResponse(
        """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"season","title":"${request.token}"}]}}""",
        headers = mapOf("X-Plex-Container-Total-Size" to "$total"),
    )

    @Test
    fun `a token replaced during a child walk leaves every page under the one that began it`() = runTest {
        val firstPage = CompletableDeferred<Unit>()
        val pages = mutableListOf<String?>()
        val store = MemoryApiCacheStore()
        val client = testPlexClient(
            { request ->
                when (request.url.encodedPath) {
                    "/" -> jsonResponse(identity)
                    "/media/providers" -> jsonResponse(emptyProviders)
                    "/:/prefs" -> jsonResponse("{}", 403)
                    else -> {
                        pages += request.token
                        if (pages.size == 1) firstPage.await()
                        rowUnderItsToken(request, total = 2)
                    }
                }
            },
            store,
        )
        val children = async { client.fetchChildren("9") }
        runCurrent()
        assertTrue(client.applyToken("token-b"))
        firstPage.complete(Unit)

        assertEquals(listOf(TEST_TOKEN, TEST_TOKEN), children.await().map { it.title })
        assertEquals(listOf<String?>(TEST_TOKEN, TEST_TOKEN), pages)
        assertEquals(setOf("${testProfileScope.value}:/library/metadata/9/children"), store.rows.keys)
        client.close()
    }

    @Test
    fun `a token replaced while an item request fails over leaves the retry under the one that began it`() = runTest {
        val primaryDown = CompletableDeferred<Unit>()
        val asked = mutableListOf<Pair<String, String?>>()
        val store = MemoryApiCacheStore()
        val client = testPlexClient(
            { request ->
                val onPrimary = request.url.host == "plex.test"
                when (request.url.encodedPath) {
                    "/" -> jsonResponse(identity)
                    "/media/providers" -> jsonResponse(emptyProviders)
                    "/:/prefs" -> jsonResponse("{}", 403)
                    // The failover's own probe: by then the primary is down.
                    "/identity" -> if (onPrimary) throw ConnectTimeoutException("primary down") else jsonResponse(identity)
                    else -> {
                        asked += request.url.host to request.token
                        if (onPrimary) {
                            primaryDown.await()
                            throw ConnectTimeoutException("primary down")
                        }
                        rowUnderItsToken(request)
                    }
                }
            },
            store,
            prioritizedEndpoints = listOf(TEST_BASE_URL, "https://fallback.test:32400"),
        )
        val item = async { client.fetchItem("9") }
        runCurrent()
        assertTrue(client.applyToken("token-b"))
        primaryDown.complete(Unit)

        assertEquals(TEST_TOKEN, item.await()?.title)
        assertEquals("fallback.test" to TEST_TOKEN, asked.last())
        assertEquals(setOf<String?>(TEST_TOKEN), asked.map { it.second }.toSet())
        assertEquals(setOf("${testProfileScope.value}:/library/metadata/9"), store.rows.keys)
        client.close()
    }

    @Test
    fun `a token replaced while playback data is read leaves its url with the one it was read under`() = runTest {
        val metadata = CompletableDeferred<Unit>()
        val client = testPlexClient({ request ->
            when (request.url.encodedPath) {
                "/" -> jsonResponse(identity)
                "/media/providers" -> jsonResponse(emptyProviders)
                else -> {
                    metadata.await()
                    jsonResponse(
                        """{"MediaContainer":{"Metadata":[{"ratingKey":"9","type":"movie","Media":[{"id":7,"container":"mkv",
                        "Part":[{"id":99,"key":"/library/parts/99/file.mkv","exists":true,"accessible":true,"Stream":[]}]}]}]}}""",
                    )
                }
            }
        })
        val data = async { client.getVideoPlaybackData("9") }
        runCurrent()
        assertTrue(client.applyToken("token-b"))
        metadata.complete(Unit)

        assertTrue(data.await().videoUrl!!.endsWith("X-Plex-Token=$TEST_TOKEN"))
        client.close()
    }

    @Test
    fun `unavailable optional providers commit the token and clear the provider state`() = runTest {
        var providersUp = true
        val client = testPlexClient({ request ->
            when {
                request.url.encodedPath == "/" -> jsonResponse(identity)
                providersUp -> jsonResponse(providersWithLibrary)
                else -> jsonResponse("Unavailable", 503)
            }
        })
        client.initMediaProviders()
        assertEquals(listOf("1"), client.fetchLibraries().map { it.id })
        providersUp = false
        val initial = client.authenticationSessionId

        assertTrue(client.applyToken("new-token"))

        assertNotSame(initial, client.authenticationSessionId)
        assertEquals("new-token", client.config.token)
        assertTrue(client.providers.libraries.isEmpty())
        client.close()
    }

    @Test
    fun `the probe and provider discovery go out under the candidate token`() = runTest {
        val seen = mutableListOf<Pair<String, String?>>()
        val client = testPlexClient({ request ->
            seen += request.url.encodedPath to request.token
            if (request.url.encodedPath == "/") jsonResponse(identity) else jsonResponse(providersWithLibrary)
        })

        assertTrue(client.applyToken("candidate"))

        assertEquals(listOf<Pair<String, String?>>("/" to "candidate", "/media/providers" to "candidate"), seen.take(2))
        assertEquals(listOf("1"), client.providers.libraries.map { it.id })
        client.close()
    }

    @Test
    fun `preferences refused to one user are read for the next and then kept`() = runTest {
        var reads = 0
        val client = testPlexClient(
            { request ->
                when (request.url.encodedPath) {
                    "/" -> jsonResponse(identity)
                    "/:/prefs" -> {
                        reads++
                        if (request.token == "owner") jsonResponse("""{"MediaContainer":{"Setting":[{"id":"LibraryVideoPlayedThreshold","value":80}]}}""") else jsonResponse("{}", 403)
                    }
                    else -> jsonResponse(emptyProviders)
                }
            },
            scope = this,
        )
        client.fetchServerPrefs()
        assertFalse(client.hasServerPrefs)

        val owner = client.forProfile("owner", scope("owner"), RecordingPlexClientEvents()) as PlexClient
        runCurrent()
        assertEquals(80, owner.watchedThresholdPercent)

        val guest = owner.forProfile("guest", scope("guest"), RecordingPlexClientEvents()) as PlexClient
        runCurrent()
        assertEquals(80, guest.watchedThresholdPercent)
        assertEquals(2, reads)
        listOf(client, owner, guest).forEach(PlexClient::close)
    }

    @Test
    fun `bindPlexTvUser and the events wiring reach the manager`() = runTest {
        val events = RecordingPlexClientEvents()
        val client = testPlexClient({ jsonResponse(identity) }, events = events, prioritizedEndpoints = listOf(TEST_BASE_URL, "https://other.test"))

        client.bindPlexTvUser(PlexTvUser("plex.account-1", "account-token"))
        client.updateEndpointPreferences(listOf("https://other.test", TEST_BASE_URL), switchToFirst = true)

        assertEquals("plex.account-1", client.plexTvUser?.id)
        assertEquals("account-token", client.plexTvUser?.token)
        assertEquals("https://other.test", client.baseUrl)
        assertEquals(listOf("https://other.test"), events.endpointChanges)
        client.close()
    }

    // The server entry and the connector.

    private fun server(vararg connections: String) = PlexServer.fromJson(
        Json.parseToJsonElement(
            """{"name":"Home","clientIdentifier":"$TEST_SERVER_ID","accessToken":"server-token","owned":true,"connections":[${connections.joinToString(",")}]}""",
        ).jsonObject,
    )

    private fun connection(uri: String, address: String, port: Int, local: Boolean, relay: Boolean = false) =
        """{"protocol":"${uri.substringBefore(':')}","address":"$address","port":$port,"uri":"$uri","local":$local,"relay":$relay}"""

    @Test
    fun `a Plex server entry reports its identity and classifies its endpoints`() {
        val lan = "https://192-168-1-5.abc.plex.direct:32400"
        val wan = "https://203-0-113-5.abc.plex.direct:32400"
        val relay = "https://relay.abc.plex.direct:8443"
        val s = server(
            connection(lan, "192.168.1.5", 32400, local = true),
            connection(wan, "203.0.113.5", 32400, local = false),
            connection(relay, "relay", 8443, local = false, relay = true),
        )

        assertEquals(ServerId(TEST_SERVER_ID), s.serverId)
        assertTrue(s.publishesLocalDirectConnection)
        assertEquals(EndpointNetworkClass.LOCAL, s.networkClassForUrl(lan))
        assertEquals(EndpointNetworkClass.REMOTE, s.networkClassForUrl(wan))
        assertEquals(EndpointNetworkClass.RELAY, s.networkClassForUrl(relay))
        assertEquals(EndpointNetworkClass.LOCAL, s.networkClassForUrl("http://10.0.0.9:32400"))
        assertEquals(wan, s.prioritizedEndpointUrls(wan).first())
        assertFalse(server(connection(relay, "relay", 8443, local = true, relay = true)).publishesLocalDirectConnection)
    }

    private fun TestScope.connector(
        handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
        languageCode: String? = "de",
        environment: PlexClientEnvironment = PlexClientEnvironment(),
    ) = PlexPlatformConnector(
        httpClient = HttpClient(
            MockEngine(
                MockEngineConfig().apply {
                    dispatcher = Dispatchers.Unconfined
                    addHandler { request -> handler(request) }
                },
            ),
        ) { install(HttpTimeout) },
        cache = PlexApiCache(MemoryApiCacheStore()),
        scope = backgroundScope,
        environment = environment,
        appVersion = "2.0",
        platform = "Linux",
        device = "PC",
        deviceName = "Desk",
        model = null,
        languageCode = { languageCode },
        refreshServers = {},
    )

    @Test
    fun `the race reports the first endpoint with what its probe read from the root`() = runTest {
        val lan = "http://127.0.0.1:32400"
        val raced = connector({ jsonResponse("""{"MediaContainer":{"machineIdentifier":"$TEST_SERVER_ID","transcoderVideo":false}}""") })
            .raceEndpoints(server(connection(lan, "127.0.0.1", 32400, local = true)), null, "client-1")
            .toList()

        assertEquals(RacedEndpoint(lan, transcoderVideo = false, allowMediaDeletion = false), raced.first())
    }

    @Test
    fun `a created client is configured from the server the endpoint and the app identity`() = runTest {
        val seen = mutableListOf<HttpRequestData>()
        val s = server(connection("https://203-0-113-5.abc.plex.direct:32400", "203.0.113.5", 32400, local = false))
        val client = connector({ request ->
            seen += request
            jsonResponse("""{"MediaContainer":{"MediaProvider":[]}}""")
        }).createClient(
            s,
            RacedEndpoint("https://203-0-113-5.abc.plex.direct:32400", transcoderVideo = false),
            listOf("https://203-0-113-5.abc.plex.direct:32400"),
            "client-1",
            scope("p"),
            RecordingPlexClientEvents(),
        ) as PlexClient

        assertEquals("https://203-0-113-5.abc.plex.direct:32400", client.baseUrl)
        assertEquals("server-token", client.config.token)
        assertEquals("client-1", client.config.clientIdentifier)
        assertEquals("2.0", client.config.version)
        assertEquals("de", client.config.languageCode)
        assertEquals(scope("p").value, client.cacheServerId)
        assertFalse(client.capabilities.videoTranscoding)
        assertEquals(listOf("/media/providers"), seen.map { it.url.encodedPath })
        assertEquals("server-token", seen.single().headers["X-Plex-Token"])
        client.close()
    }

    private val lanServer = server(connection("http://127.0.0.1:32400", "127.0.0.1", 32400, local = true))

    private fun prefs(threshold: Int) =
        """{"MediaContainer":{"Setting":[{"id":"FriendlyName","value":"Home"},{"id":"LibraryVideoPlayedThreshold","value":$threshold}]}}"""

    @Test
    fun `a connected client marks watched at the threshold its server sets`() = runTest {
        val recorded = mutableListOf<Int>()
        val client = connector(
            { request -> if (request.url.encodedPath == "/:/prefs") jsonResponse(prefs(95)) else jsonResponse("""{"MediaContainer":{"MediaProvider":[]}}""") },
            environment = PlexClientEnvironment(onWatchedThresholdChanged = { _, percent -> recorded += percent }),
        ).createClient(lanServer, RacedEndpoint("http://127.0.0.1:32400", transcoderVideo = true), emptyList(), "client-1", scope("p"), RecordingPlexClientEvents()) as PlexClient
        // The preferences load on the app's thread, after the connect.
        runCurrent()

        assertEquals(listOf(95), recorded)
        assertFalse(client.watchedRule("7").isWatched(92_000, 100_000))
        assertTrue(client.watchedRule("7").isWatched(95_000, 100_000))
        client.close()
    }

    @Test
    fun `a server that keeps its preferences from this user leaves the default threshold`() = runTest {
        val recorded = mutableListOf<Int>()
        val client = connector(
            { request -> if (request.url.encodedPath == "/:/prefs") jsonResponse("", status = 401) else jsonResponse("""{"MediaContainer":{"MediaProvider":[]}}""") },
            environment = PlexClientEnvironment(onWatchedThresholdChanged = { _, percent -> recorded += percent }),
        ).createClient(lanServer, RacedEndpoint("http://127.0.0.1:32400", transcoderVideo = true), emptyList(), "client-1", scope("p"), RecordingPlexClientEvents()) as PlexClient
        runCurrent()

        assertTrue(recorded.isEmpty())
        client.close()
    }

    @Test
    fun `a server that answers XML unless asked for JSON gives the race its root and gets no second probe`() = runTest {
        val rootProbes = mutableListOf<HttpRequestData>()
        val connector = connector({ request ->
            when (request.url.encodedPath) {
                "/" -> {
                    rootProbes += request
                    if (request.headers["Accept"]?.contains("application/json") == true) {
                        jsonResponse("""{"MediaContainer":{"machineIdentifier":"$TEST_SERVER_ID","transcoderVideo":false,"allowMediaDeletion":"1"}}""")
                    } else {
                        respond("""<MediaContainer machineIdentifier="$TEST_SERVER_ID" transcoderVideo="0"/>""", HttpStatusCode.OK, headersOf("Content-Type", "text/xml"))
                    }
                }
                "/identity" -> jsonResponse(identity)
                "/:/prefs" -> jsonResponse(prefs(90))
                else -> jsonResponse("""{"MediaContainer":{"MediaProvider":[]}}""")
            }
        })
        val first = connector.raceEndpoints(lanServer, null, "client-1").first()
        val racedProbes = rootProbes.size
        val client = connector.createClient(lanServer, first, emptyList(), "client-1", scope("p"), RecordingPlexClientEvents()) as PlexClient
        runCurrent()

        assertEquals(false, first.transcoderVideo)
        assertFalse(client.capabilities.videoTranscoding)
        assertEquals(true, client.carriedDeletePermission(MediaItem("42", BackendKind.PLEX, MediaKind.MOVIE)), "menus that show at once know the switch")
        assertEquals(racedProbes, rootProbes.size, "the connected client probes the root no more")
        client.close()
    }
}
