package com.edde746.plezy.plex

import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.servers.PlexProfileScopeId
import io.ktor.client.request.HttpRequestData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * `/library/metadata/{id}` is a cache row kept for good, which lighter readers also fill without streams or file checks:
 * file info asks the server, whose file can be another by now, and takes the row only when it doesn't answer.
 */
class PlexFileInfoCacheTest {
    private val endpoint = "/library/metadata/movie-1"
    private val store = MemoryApiCacheStore()
    private val scopeA = PlexProfileScopeId.of(ServerId(TEST_SERVER_ID), "profile-a")
    private val scopeB = PlexProfileScopeId.of(ServerId(TEST_SERVER_ID), "profile-b")
    private val movie = MediaItem(id = "movie-1", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = "Movie", serverId = TEST_SERVER_ID)

    private fun metadata(parts: String): String =
        """{"MediaContainer":{"Metadata":[{"ratingKey":"movie-1","title":"Movie","type":"movie","Media":[{"id":1,"container":"mkv","videoCodec":"h264","Part":[$parts]}]}]}}"""

    private val lean = metadata("""{"id":10,"file":"/media/movie.mkv","size":100}""")
    private val full = metadata(
        """{"id":10,"file":"/media/movie.mkv","size":100,"exists":true,"accessible":true,"Stream":[{"id":1,"streamType":1,"codec":"h264"}]}""",
    )

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun recordingClient(requests: MutableList<HttpRequestData>, status: Int = 200) = testPlexClient(
        { request ->
            requests += request
            if (status == 200) jsonResponse(full) else jsonResponse("boom", status)
        },
        store,
        profileScopeId = scopeA,
    )

    @Test
    fun `a lean cached row is refetched with the full file info shape`() = runTest {
        store.put(scopeA.value, endpoint, json(lean))
        val requests = mutableListOf<HttpRequestData>()

        val info = recordingClient(requests).getFileInfo(movie)

        assertEquals(1, requests.size)
        assertEquals("1", requests.single().url.parameters["includeStreams"])
        assertEquals("1", requests.single().url.parameters["checkFiles"])
        val part = info!!.versions.single().parts.single()
        assertEquals(1, part.streams.size)
        assertEquals(true, part.exists)
        assertEquals(true, part.accessible)
        assertEquals(json(full), store.get(scopeA.value, endpoint))
    }

    @Test
    fun `a file replaced since its complete row was cached shows as it is now`() = runTest {
        store.put(scopeA.value, endpoint, json(full.replace("/media/movie.mkv", "/media/old.mkv")))

        val info = recordingClient(mutableListOf()).getFileInfo(movie)

        assertEquals("/media/movie.mkv", info!!.versions.single().parts.single().filePath)
    }

    @Test
    fun `a failed fetch falls back to the cached row`() = runTest {
        store.put(scopeA.value, endpoint, json(lean))
        val requests = mutableListOf<HttpRequestData>()

        val info = recordingClient(requests, status = 500).getFileInfo(movie)

        assertTrue(requests.isNotEmpty())
        assertEquals("/media/movie.mkv", info!!.versions.single().parts.single().filePath)
    }

    @Test
    fun `an uncached item is fetched in full and cached`() = runTest {
        val requests = mutableListOf<HttpRequestData>()

        val info = recordingClient(requests).getFileInfo(movie)

        assertEquals(1, requests.size)
        assertNotNull(info)
        assertEquals(json(full), store.get(scopeA.value, endpoint))
    }

    @Test
    fun `the answer is cached for the profile that asked`() = runTest {
        val tokens = mutableListOf<String?>()
        // Holds the answer so the profile switch lands while the request is out.
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val client = testPlexClient(
            { request ->
                when (request.url.encodedPath) {
                    "/" -> jsonResponse("""{"MediaContainer":{"machineIdentifier":"$TEST_SERVER_ID"}}""")
                    "/media/providers" -> jsonResponse("""{"MediaContainer":{"MediaProvider":[]}}""")
                    endpoint -> {
                        tokens += request.headers["X-Plex-Token"]
                        reached.complete(Unit)
                        release.await()
                        jsonResponse(full)
                    }
                    else -> jsonResponse("{}")
                }
            },
            store,
            token = "token-a",
            profileScopeId = scopeA,
        )
        val info = async { client.getFileInfo(movie) }
        reached.await()
        try {
            client.forProfile("token-b", scopeB, RecordingPlexClientEvents())
        } finally {
            release.complete(Unit)
        }

        assertEquals(true, info.await()!!.versions.single().parts.single().exists)
        assertEquals(listOf<String?>("token-a"), tokens)
        assertEquals(json(full), store.get(scopeA.value, endpoint))
        assertNull(store.get(scopeB.value, endpoint))
    }
}
