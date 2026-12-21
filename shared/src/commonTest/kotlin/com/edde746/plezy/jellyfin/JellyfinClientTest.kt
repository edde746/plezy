package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.data.testData
import com.edde746.plezy.image.ImageKind
import com.edde746.plezy.image.PixelSize
import com.edde746.plezy.image.sizedImageUrl
import com.edde746.plezy.log.LogRedaction
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.ServerCapabilities
import com.edde746.plezy.servers.MediaBrowserClientEvents
import com.edde746.plezy.servers.MediaBrowserConnection
import io.ktor.http.Url
import io.ktor.utils.io.errors.IOException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest

class JellyfinClientTest {
    private val data = testData()

    @AfterTest
    fun closeData() = data.close()

    private fun TestScope.client(
        server: JellyfinTestServer,
        connection: JellyfinConnection = server.connection(),
        updates: MutableList<JellyfinConnection> = mutableListOf(),
        onExhausted: () -> Unit = {},
    ) = JellyfinClient(
        connection = connection,
        http = server.http,
        identity = JellyfinDeviceIdentity("Plezy Linux", "Test Box", "1.2.3", connection.deviceId),
        cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { listOf(connection) }, { emptyList() })),
        scope = CoroutineScope(coroutineContext),
        favorites = data.liveTvFavorites,
        onConnectionUpdated = { updates += it },
        onAllEndpointsExhausted = onExhausted,
    )

    private fun publicInfo(id: String = "machine-1") = FakeResponse(body = """{"Id":"$id","ServerName":"Home","Version":"10.10.7"}""")

    // Both auth headers on every request, Content-Type exactly application/json.
    @Test fun everyRequestCarriesBothAuthHeaders() = runTest {
        val server = JellyfinTestServer { publicInfo() }
        client(server).getMachineIdentifier()
        val headers = server.single("/System/Info/Public").headers
        assertEquals("MediaBrowser Client=\"Plezy%20Linux\", Device=\"Test%20Box\", DeviceId=\"dev-1\", Version=\"1.2.3\", Token=\"tok-abc\"", headers["Authorization"])
        assertEquals("tok-abc", headers["X-Emby-Token"])
        assertEquals("application/json", headers["Accept"])
        val post = JellyfinTestServer()
        client(post).reportPlaybackStarted("item-1", kotlin.time.Duration.ZERO)
        assertEquals("application/json", post.single("/Sessions/Playing").headers["Content-Type"])
    }

    // Identity and watched policy.
    @Test fun identityAndWatchedPolicyFollowTheConnection() = runTest {
        val server = JellyfinTestServer()
        val jellyfin = client(server)
        assertEquals("machine-1", jellyfin.serverId.value)
        assertEquals("machine-1/user-1", jellyfin.cacheServerId)
        assertEquals("Home", jellyfin.serverName)
        assertEquals(BackendKind.JELLYFIN, jellyfin.backend)
        assertEquals(ServerCapabilities.JELLYFIN, jellyfin.capabilities)
        assertFalse(jellyfin.capabilities.continueWatchingRemoval)
        assertTrue(jellyfin.marksWatchedOnPlaybackStopped)
        assertTrue(jellyfin.streamHeaders.isEmpty())
        val emby = client(server, server.connection(MediaBrowserDialect.EMBY))
        assertEquals(BackendKind.EMBY, emby.backend)
        assertTrue(emby.capabilities.continueWatchingRemoval)
    }

    // Machine identifier.
    @Test fun machineIdentifierFallsBackToTheStoredId() = runTest {
        assertEquals("srv-live", client(JellyfinTestServer { publicInfo("srv-live") }).getMachineIdentifier())
        assertEquals("machine-1", client(JellyfinTestServer { FakeResponse(500) }).getMachineIdentifier())
        assertEquals("machine-1", client(JellyfinTestServer { throw IOException("down") }).getMachineIdentifier())
    }

    @Test fun theTokenAndEveryUrlAreRedactedBeforeTheFirstRequest() = runTest {
        val line = "token tok-redact-1 at https://primary.jf-redact.example/Items and https://lan.jf-redact.example:8096/Items"
        val secrets = listOf("tok-redact-1", "primary.jf-redact.example", "lan.jf-redact.example")
        var seen: String? = null
        val server = JellyfinTestServer {
            if (seen == null) seen = LogRedaction.redactLiterals(line)
            publicInfo()
        }
        val connection = server.connection(baseUrls = listOf("https://primary.jf-redact.example", "https://lan.jf-redact.example:8096"))
            .copy(baseUrl = "https://primary.jf-redact.example", accessToken = "tok-redact-1")
        LogRedaction.clear()
        try {
            assertTrue(secrets.all { it in LogRedaction.redactLiterals(line) }, "nothing is redacted before the client exists")
            client(server, connection).getMachineIdentifier()
        } finally {
            LogRedaction.clear()
        }
        val redacted = assertNotNull(seen)
        for (secret in secrets) assertFalse(secret in redacted, redacted)
    }

    // Health probe.
    @Test fun healthProbesTheCurrentUserRoute() = runTest {
        val jellyfin = JellyfinTestServer { FakeResponse(body = "{}") }
        assertEquals(HealthStatus.ONLINE, client(jellyfin).checkHealth())
        assertEquals("/Users/Me", jellyfin.requests.single().path)
        val emby = JellyfinTestServer { FakeResponse(body = "{}") }
        client(emby, emby.connection(MediaBrowserDialect.EMBY)).checkHealth()
        assertEquals("/Users/user-1", emby.requests.single().path)
    }

    @Test fun healthTellsRevokedTokensAndRefusedAccountsFromOutages() = runTest {
        assertEquals(HealthStatus.AUTH_ERROR, client(JellyfinTestServer { FakeResponse(401) }).checkHealth())
        assertEquals(HealthStatus.ACCESS_DENIED, client(JellyfinTestServer { FakeResponse(403) }).checkHealth())
        assertEquals(HealthStatus.OFFLINE, client(JellyfinTestServer { FakeResponse(500) }).checkHealth())
        assertEquals(HealthStatus.OFFLINE, client(JellyfinTestServer { throw IOException("down") }).checkHealth())
    }

    @Test fun aProbeThatFindsTheServerDownReportsTheOutage() = runTest {
        val server = JellyfinTestServer { throw IOException("down") }
        var exhausted = 0
        val c = client(
            server,
            server.connection().copy(baseUrl = "https://primary.example.com", baseUrls = listOf("https://primary.example.com")),
            onExhausted = { exhausted++ },
        )
        assertEquals(HealthStatus.OFFLINE, c.checkHealth())
        assertEquals(1, exhausted)
    }

    @Test fun healthRefreshesAdminStatusAndAvatarTagOnlyWhenChanged() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = """{"Policy":{"IsAdministrator":true},"PrimaryImageTag":" tag-2 "}""") }
        val updates = mutableListOf<JellyfinConnection>()
        val c = client(server, updates = updates)
        c.checkHealth()
        assertTrue(c.connection.isAdministrator)
        assertEquals("tag-2", c.connection.primaryImageTag)
        assertEquals(1, updates.size)
        c.checkHealth()
        assertEquals(1, updates.size)
        // A user DTO without Policy leaves the admin flag alone.
        server.handler = { FakeResponse(body = """{"PrimaryImageTag":"tag-2"}""") }
        c.checkHealth()
        assertTrue(c.connection.isAdministrator)
        assertEquals(1, updates.size)
        server.handler = { FakeResponse(body = """{"Policy":{"IsAdministrator":true}}""") }
        c.checkHealth()
        assertEquals(null, c.connection.primaryImageTag)
        assertEquals(2, updates.size)
    }

    // Fallback endpoints.
    @Test fun `a request cancelled on a fallback leaves the client on its preferred endpoint`() = runTest {
        val primary = "https://primary.example.com"
        var primaryUp = false
        val server = JellyfinTestServer { req ->
            when {
                req.url.host == "primary.example.com" && !primaryUp -> throw IOException("primary down")
                req.path == "/System/Info/Public" -> publicInfo()
                req.url.host == "primary.example.com" -> FakeResponse(body = """{"Items":[]}""")
                else -> awaitCancellation()
            }
        }
        val c = client(server, server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, "https://fallback.example.com")))
        val onFallback = launch { c.fetchLibraries() }
        runCurrent()
        assertEquals("fallback.example.com", server.requests.last().url.host)

        onFallback.cancelAndJoin()
        primaryUp = true

        assertEquals(primary, c.connection.baseUrl)
        c.fetchLibraries()
        assertEquals("primary.example.com", server.requests.last().url.host)
    }

    @Test fun failsOverToAFallbackOfTheSameServerAndPersistsIt() = runTest {
        val primary = "https://primary.example.com"
        val fallback = "https://fallback.example.com"
        val server = JellyfinTestServer { req ->
            when {
                req.url.host == "primary.example.com" -> throw IOException("primary down")
                req.path == "/System/Info/Public" -> publicInfo()
                else -> FakeResponse(body = """{"Items":[]}""")
            }
        }
        val updates = mutableListOf<JellyfinConnection>()
        val c = client(server, server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, fallback)), updates)
        c.fetchLibraries()
        assertEquals(fallback, c.connection.baseUrl)
        assertEquals(listOf(fallback, primary), c.connection.baseUrls)
        assertEquals(fallback, updates.last().baseUrl)
        val probes = server.requests.filter { it.path == "/System/Info/Public" }
        assertTrue(probes.isNotEmpty())
        // The public probe is unauthenticated.
        probes.forEach { assertFalse("X-Emby-Token" in it.headers || "Authorization" in it.headers) }
        assertEquals("fallback.example.com", server.requests.last().url.host)
    }

    @Test fun `a failover keeps its URL while a later pick corrects the list`() = runTest {
        val primary = "https://primary.example.com"
        val fallback = "https://fallback.example.com"
        val other = "https://other.example.com"
        val server = JellyfinTestServer { req ->
            when {
                req.path == "/System/Info/Public" -> publicInfo()
                req.url.host == "primary.example.com" -> FakeResponse(status = 503, body = "")
                else -> FakeResponse(body = """{"Items":[]}""")
            }
        }
        val updates = mutableListOf<JellyfinConnection>()
        val first = server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, fallback, other))
        val c = client(server, first, updates)
        c.fetchLibraries()
        assertEquals(fallback, c.connection.baseUrl)

        // The race's last pick: the primary again, the other URL found to be another server.
        assertFalse(c.useEndpoints(first.copy(baseUrls = listOf(primary, fallback))))
        assertEquals(fallback, c.connection.baseUrl)
        assertEquals(listOf(fallback, primary), c.connection.baseUrls)
        assertEquals(c.connection, updates.last())
        c.fetchLibraries()
        assertEquals("fallback.example.com", server.requests.last().url.host)
    }

    @Test fun `a pick that moves the client sends its next health probe to the picked URL`() = runTest {
        val primary = "https://primary.example.com"
        val picked = "https://picked.example.com"
        val server = JellyfinTestServer { req ->
            when {
                req.path == "/System/Info/Public" -> publicInfo()
                req.url.host == "primary.example.com" -> FakeResponse(status = 404, body = "")
                else -> FakeResponse(body = """{"Id":"user-1","Name":"edde"}""")
            }
        }
        val start = server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, picked))
        val c = client(server, start)
        assertEquals(HealthStatus.OFFLINE, c.checkHealth())

        assertTrue(c.useEndpoints(start.copy(baseUrl = picked)))
        assertEquals(HealthStatus.ONLINE, c.checkHealth())
        assertEquals("picked.example.com", server.requests.last().url.host)
    }

    @Test fun `a fallback that redirects gets no token`() = runTest {
        val primary = "https://primary.example.com"
        val server = JellyfinTestServer { req ->
            when {
                req.url.host == "primary.example.com" -> throw IOException("primary down")
                req.url.protocol.name == "http" ->
                    FakeResponse(status = 302, body = "", headers = mapOf("Location" to req.url.toString().replace("http://", "https://")))
                req.path == "/System/Info/Public" -> publicInfo()
                else -> FakeResponse(body = """{"Items":[]}""")
            }
        }
        val c = client(server, server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, "http://fallback.example.com")))
        assertFails { c.fetchLibraries() }
        assertEquals(primary, c.connection.baseUrl)
        assertTrue(server.requests.any { it.url.host == "fallback.example.com" })
        assertTrue(server.requests.none { it.url.host == "fallback.example.com" && ("X-Emby-Token" in it.headers || "Authorization" in it.headers) })
    }

    @Test fun `a fallback whose public info takes seconds is taken after a hung one`() = runTest {
        val primary = "https://primary.example.com"
        val slow = "https://slow.example.com"
        val server = JellyfinTestServer(StandardTestDispatcher(testScheduler)) { req ->
            when {
                req.url.host == "primary.example.com" -> throw IOException("primary down")
                req.url.host == "hung.example.com" -> awaitCancellation()
                req.path == "/System/Info/Public" -> {
                    delay(3_000)
                    publicInfo()
                }
                else -> FakeResponse(body = """{"Items":[]}""")
            }
        }
        val c = client(server, server.connection().copy(baseUrl = primary, baseUrls = listOf(primary, "https://hung.example.com", slow)))
        c.fetchLibraries()
        assertEquals(slow, c.connection.baseUrl)
        assertEquals((MediaServerTimeouts.JELLYFIN_PROBE + 3.seconds).inWholeMilliseconds, testScheduler.currentTime)
    }

    @Test fun neverFailsOverToAnotherServerAndReportsExhaustion() = runTest {
        val server = JellyfinTestServer { req ->
            when {
                req.url.host == "primary.example.com" -> throw IOException("primary down")
                req.path == "/System/Info/Public" -> publicInfo("srv-other")
                else -> FakeResponse(body = """{"Items":[]}""")
            }
        }
        var exhausted = 0
        val c = client(
            server,
            server.connection().copy(baseUrl = "https://primary.example.com", baseUrls = listOf("https://primary.example.com", "https://other.example.com")),
            onExhausted = { exhausted++ },
        )
        kotlin.test.assertFails { c.fetchLibraries() }
        assertEquals("https://primary.example.com", c.connection.baseUrl)
        assertTrue(server.requests.none { it.url.host == "other.example.com" && it.path != "/System/Info/Public" })
        assertEquals(1, exhausted)
    }

    // Emby ignores a ParentId naming its Live TV view and answers with every library's items.
    @Test fun searchSkipsTheLiveTvViewSoAHitNamesItsOwnLibrary() = runTest {
        val server = JellyfinTestServer { request ->
            when (request.path) {
                "/Users/user-1/Views" -> FakeResponse(
                    body = """{"Items":[{"Id":"tv","Name":"Live TV","Type":"UserView","CollectionType":"livetv"},""" +
                        """{"Id":"movies","Name":"Movies","Type":"CollectionFolder","CollectionType":"movies"}]}""",
                )
                "/Items" -> FakeResponse(body = """{"Items":[{"Id":"movie-1","Name":"Film","Type":"Movie"}]}""")
                else -> FakeResponse()
            }
        }
        val emby = client(server, server.connection(MediaBrowserDialect.EMBY))
        val results = emby.searchItems("film", 100, emptySet())
        assertEquals(listOf("Movies"), results.map { it.libraryTitle })
        assertTrue(server.requests.none { it.query["ParentId"] == "tv" })
    }

    // Item images load without a token on both dialects: neither an item's image paths nor the URLs drawn from them
    // carry one, so none reaches a download row, a saved queue or an image cache key.
    @Test fun posterUrlsAreSizedAndCarryNoToken() = runTest {
        val server = JellyfinTestServer { request ->
            if (request.path.endsWith("/Items/movie-1")) FakeResponse(body = """{"Id":"movie-1","Type":"Movie","ImageTags":{"Primary":"abc"}}""") else FakeResponse()
        }
        for (dialect in MediaBrowserDialect.entries) {
            val client = client(server, server.connection(dialect))
            val movie = assertNotNull(client.fetchItem("movie-1"), "$dialect")
            assertEquals("http://jf.local:8096/Items/movie-1/Images/Primary?tag=abc", movie.thumbPath, "$dialect")
            val url = Url(sizedImageUrl(client, movie.thumbPath, ImageKind.POSTER, PixelSize(240, 360)))
            assertEquals(mapOf("tag" to "abc", "maxWidth" to "240", "maxHeight" to "360"), url.parameters.names().associateWith { url.parameters[it] }, "$dialect")
        }
    }

    @Test fun `a fresh client sends the account rewatching switch on its first Next Up request`() = runTest {
        val server = JellyfinTestServer { request ->
            if (request.path == "/DisplayPreferences/usersettings") {
                FakeResponse(body = """{"CustomPrefs":{"enableRewatchingInNextUp":"true"}}""")
            } else {
                FakeResponse(body = """{"Items":[]}""")
            }
        }
        client(server).fetchContinueWatching(5, emptySet())
        assertEquals("true", server.single("/Shows/NextUp").query["EnableRewatching"])
    }
}

class JellyfinConnectorTest {
    private val data = testData()
    private val lan = "http://jf.local:8096"
    private val wan = "https://jf.example.com"
    private val base = JellyfinTestServer().connection().copy(baseUrls = listOf(lan, wan))

    @AfterTest
    fun closeData() = data.close()

    private fun connector(server: JellyfinTestServer, scope: CoroutineScope, timeSource: TimeSource = TimeSource.Monotonic) = JellyfinConnector(
        http = server.http,
        identity = { JellyfinDeviceIdentity("Plezy Linux", "Test Box", "1.2.3", it.deviceId) },
        cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { emptyList() }, { emptyList() })),
        scope = scope,
        favorites = data.liveTvFavorites,
        persist = { _, _ -> },
        timeSource = timeSource,
    )

    /** The server on the test clock: the LAN URL answers after [lanMs], the WAN one after [wanMs]; null never answers. */
    private fun TestScope.server(lanMs: Long?, wanMs: Long?) = JellyfinTestServer(StandardTestDispatcher(testScheduler)) { req ->
        val latency = (if (req.url.host == "jf.local") lanMs else wanMs) ?: awaitCancellation()
        delay(latency)
        if (req.path == "/System/Info/Public") FakeResponse(body = """{"Id":"machine-1","ServerName":"Home","Version":"10.10.7"}""") else FakeResponse(body = """{"Items":[]}""")
    }

    private class Events : MediaBrowserClientEvents {
        val updates = mutableListOf<MediaBrowserConnection>()
        var refused = 0
        override fun onAllEndpointsExhausted() = Unit
        override fun onRequestRefused() {
            refused++
        }
        override suspend fun onConnectionUpdated(updated: MediaBrowserConnection) {
            updates += updated
        }
    }

    @Test fun aLoadTheServerAnswersWith401IsReportedAsARefusal() = runTest {
        val server = JellyfinTestServer { FakeResponse(status = 401, body = "") }
        val events = Events()
        val client = connector(server, this).createClient(server.connection(), events)

        runCatching { client.fetchContinueWatching(5, emptySet()) }

        assertTrue(events.refused > 0)
    }

    @Test fun reusesALiveClientOnlyWhileItsBakedInFieldsMatch() = runTest {
        val c = connector(JellyfinTestServer(), this)
        assertTrue(c.canReuse(base, base.copy(baseUrls = base.baseUrls.reversed(), baseUrl = "https://jf.example.com", isAdministrator = true, serverName = "Renamed")))
        assertFalse(c.canReuse(base, base.copy(accessToken = "other")))
        assertFalse(c.canReuse(base, base.copy(deviceId = "other")))
        assertFalse(c.canReuse(base, base.copy(dialect = MediaBrowserDialect.EMBY)))
        assertFalse(c.canReuse(base, base.copy(baseUrls = base.baseUrls + "https://third.example.com")))
    }

    @Test fun theFirstPickIsTheUrlThatAnswersWithItsListAndServerName() = runTest {
        val server = JellyfinTestServer { req ->
            if (req.url.host == "jf.local") throw IOException("lan unreachable")
            FakeResponse(body = """{"Id":"machine-1","ServerName":"Home 2","Version":"10.10.7"}""")
        }
        val first = connector(server, this).raceEndpoints(base).first() as JellyfinConnection
        assertEquals(wan, first.baseUrl)
        assertEquals(listOf(wan, lan), first.baseUrls)
        assertEquals("Home 2", first.serverName)
    }

    @Test fun aHistoricWrongMachineAlternateIsDroppedAndAnUnreachableOneKept() = runTest {
        val stored = base.copy(baseUrls = listOf(lan, wan, "https://reused-host.example.com", "https://offline.example.com"))
        val server = JellyfinTestServer { req ->
            when (req.url.host) {
                "offline.example.com" -> throw IOException("unreachable")
                "reused-host.example.com" -> FakeResponse(body = """{"Id":"srv-other","ServerName":"Other"}""")
                else -> FakeResponse(body = """{"Id":"machine-1","ServerName":"Home"}""")
            }
        }
        val last = connector(server, this).raceEndpoints(stored).toList().last() as JellyfinConnection
        assertFalse("https://reused-host.example.com" in last.baseUrls)
        assertTrue("https://offline.example.com" in last.baseUrls)
    }

    @Test fun `the first pick comes while a dead URL is still probed`() = runTest {
        val server = server(lanMs = null, wanMs = 50)
        val first = connector(server, this, testScheduler.timeSource).raceEndpoints(base.copy(baseUrl = wan)).first() as JellyfinConnection
        assertEquals(50L, testScheduler.currentTime)
        assertEquals(wan, first.baseUrl)
        assertEquals(listOf(wan, lan), first.baseUrls)
    }

    @Test fun `a dead stored active URL holds the first pick back only for its head start`() = runTest {
        val server = server(lanMs = null, wanMs = 50)
        val first = connector(server, this, testScheduler.timeSource).raceEndpoints(base).first() as JellyfinConnection
        assertEquals(MediaServerTimeouts.PREFERRED_ENDPOINT_HEAD_START.inWholeMilliseconds + 50, testScheduler.currentTime)
        assertEquals(wan, first.baseUrl)
        assertEquals(listOf(wan, lan), first.baseUrls)
    }

    @Test fun `a faster URL the race measures after the first pick is the last pick`() = runTest {
        val server = server(lanMs = 10, wanMs = 100)
        val picks = connector(server, this, testScheduler.timeSource).raceEndpoints(base.copy(baseUrl = wan)).toList().map { it as JellyfinConnection }
        assertEquals(listOf(wan, lan), picks.map { it.baseUrl })
        assertEquals(listOf(lan, wan), picks.last().baseUrls)
    }

    @Test fun `a wrong first responder loses to a later URL of the server`() = runTest {
        for (dialect in MediaBrowserDialect.entries) {
            val server = JellyfinTestServer(StandardTestDispatcher(testScheduler)) { req ->
                if (req.url.host == "jf.local") {
                    FakeResponse(body = """{"Id":"srv-other","ServerName":"Portal","Version":"10.10.7"}""")
                } else {
                    delay(500)
                    FakeResponse(body = """{"Id":"machine-1","ServerName":"Home","Version":"10.10.7"}""")
                }
            }
            val first = connector(server, this, testScheduler.timeSource).raceEndpoints(base.copy(dialect = dialect)).first() as JellyfinConnection
            assertEquals(wan, first.baseUrl, "$dialect")
            assertEquals(listOf(wan), first.baseUrls, "$dialect")
        }
    }

    @Test fun `a sole stored URL is used as it is without a probe`() = runTest {
        val server = JellyfinTestServer { error("no request expected") }
        val sole = base.copy(baseUrls = listOf(lan))
        assertEquals(listOf<MediaBrowserConnection>(sole), connector(server, this).raceEndpoints(sole).toList())
        assertTrue(server.requests.isEmpty())
    }

    @Test fun `stored URLs that all report another server give no pick and no token`() = runTest {
        for (dialect in MediaBrowserDialect.entries) {
            val server = JellyfinTestServer(StandardTestDispatcher(testScheduler)) {
                FakeResponse(body = """{"Id":"srv-other","ServerName":"Portal","Version":"10.10.7"}""")
            }
            val started = testScheduler.currentTime
            assertTrue(connector(server, this, testScheduler.timeSource).raceEndpoints(base.copy(dialect = dialect)).toList().isEmpty(), "$dialect")
            assertEquals(started, testScheduler.currentTime, "$dialect")
            assertTrue(server.requests.all { it.path == "/System/Info/Public" }, "$dialect")
            assertTrue(server.requests.none { "X-Emby-Token" in it.headers || "Authorization" in it.headers }, "$dialect")
        }
    }
}
