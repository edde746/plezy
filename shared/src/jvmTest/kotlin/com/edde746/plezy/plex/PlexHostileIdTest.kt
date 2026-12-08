package com.edde746.plezy.plex

import com.edde746.plezy.model.ServerId
import com.edde746.plezy.net.platformHttpEngine
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetAddress
import java.net.ServerSocket
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull

/**
 * An item id from outside the app (a link, a Watch Together room) reaches the user's own Plex server as one path
 * segment: through the app's real HTTP engine it never becomes another path or another query.
 */
class PlexHostileIdTest {
    private val server = ServerSocket(0, 50, InetAddress.getLoopbackAddress())
    private val targets: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val scope = CoroutineScope(SupervisorJob())
    private val store = MemoryApiCacheStore()
    private val client = PlexClient(
        config = PlexConfig(
            baseUrl = "http://127.0.0.1:${server.localPort}", token = TEST_TOKEN, clientIdentifier = "client-1", version = "1.0",
            platform = "Linux",
        ),
        serverId = ServerId(TEST_SERVER_ID),
        profileScopeId = testProfileScope,
        serverName = "Test Server",
        httpClient = HttpClient(platformHttpEngine) { install(HttpTimeout) },
        cache = PlexApiCache(store),
        appScope = scope,
    )

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use {
                    val input = it.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                    targets += input.readLine().split(' ')[1]
                    while (input.readLine()?.isNotEmpty() == true) Unit
                    val body = """{"MediaContainer":{"Metadata":[{"ratingKey":"1","type":"movie","title":"Alien"}]}}""".toByteArray()
                    it.getOutputStream().write(
                        "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body,
                    )
                }
            }
        }
    }

    @AfterTest
    fun stop() {
        client.close()
        scope.cancel()
        server.close()
    }

    @Test
    fun aRatingKeyWithSlashesAQueryOrAFragmentStaysOneSegmentOfTheMetadataPath() = runBlocking {
        val ids = mapOf(
            "1/../../:/scrobble?key=1&identifier=com.plexapp.plugins.library" to
                "/library/metadata/1%2F..%2F..%2F%3A%2Fscrobble%3Fkey%3D1%26identifier%3Dcom.plexapp.plugins.library",
            "1#x" to "/library/metadata/1%23x",
            "a b" to "/library/metadata/a%20b",
        )
        for ((id, path) in ids) {
            targets.clear()
            assertNotNull(withTimeout(5_000) { client.fetchItem(id) }, id)
            val target = targets.single()
            assertEquals(path, target.substringBefore('?'), id)
            val params = target.substringAfter('?').split('&').map { it.substringBefore('=') }
            assertEquals(false, "key" in params || "identifier" in params, id)
            assertNotNull(store.get(testProfileScope.value, path), id)
        }
    }

    @Test
    fun aDotSegmentRatingKeyIsRefusedBeforeAnyRequest() = runBlocking {
        for (id in listOf(".", "..")) {
            assertFailsWith<IllegalArgumentException>(id) { withTimeout(5_000) { client.fetchItem(id) } }
            assertFailsWith<IllegalArgumentException>(id) { withTimeout(5_000) { client.fetchChildren(id) } }
        }
        assertEquals(emptyList(), targets.toList())
    }
}
