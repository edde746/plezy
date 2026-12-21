package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.HeldCaller
import com.edde746.plezy.backend.HeldCalls
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.backend.rowsReadByACancelledMapping
import com.edde746.plezy.data.testData
import com.edde746.plezy.model.AccountPreferenceKey
import com.edde746.plezy.model.AccountPreferencesPatch
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.playback.session.SubtitleSearchHit
import com.edde746.plezy.playback.tracks.SourceSwitchOutcome
import com.edde746.plezy.playback.tracks.SubtitleSearchVideo
import kotlin.coroutines.CoroutineContext
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** What a caller sees of a client that runs its calls somewhere else: one answer, its progress in order, its cancellation obeyed. */
class JellyfinClientCallsTest {
    private val data = testData()

    @AfterTest
    fun closeData() = data.close()

    private val seasonRows = """{"Items":[{"Id":"2","Type":"Season","Name":"Season 1"}]}"""

    /** A client whose calls and row mappings each have a dispatcher on the test scheduler, apart from its callers. */
    private fun TestScope.client(server: JellyfinTestServer, mapping: CoroutineContext = StandardTestDispatcher(testScheduler)): JellyfinClient {
        val connection = server.connection()
        return JellyfinClient(
            connection = connection,
            http = server.http,
            identity = JellyfinDeviceIdentity("Plezy Linux", "Test Box", "1.2.3", connection.deviceId),
            cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { listOf(connection) }, { emptyList() })),
            scope = backgroundScope,
            favorites = data.liveTvFavorites,
            requests = StandardTestDispatcher(testScheduler),
            mapping = mapping,
        )
    }

    private val folder = MediaItem(id = "folder-1", backend = BackendKind.JELLYFIN, kind = MediaKind.FOLDER, serverId = "machine-1")

    /** A folder of 1001 films and no folders, answered 500 at a time. */
    private fun folderServer() = JellyfinTestServer { request ->
        if ("IncludeItemTypes" in request.query) {
            FakeResponse(body = """{"Items":[],"TotalRecordCount":0}""")
        } else {
            val start = request.query.getValue("StartIndex").toInt()
            val rows = (start until minOf(start + 500, 1001)).joinToString(",") { """{"Id":"film-$it","Type":"Movie","Name":"Film $it"}""" }
            FakeResponse(body = """{"Items":[$rows],"TotalRecordCount":1001}""")
        }
    }

    private fun JellyfinTestServer.pagesAsked() = requests.filter { "ExcludeItemTypes" in it.query }.map { it.query["StartIndex"] }

    @Test
    fun `folder pages reach a held caller in order each before the next is asked for`() = runTest {
        val server = folderServer()
        val client = client(server)
        val caller = HeldCaller()
        val shown = mutableListOf<String>()
        val listing = backgroundScope.async(caller) {
            client.fetchFolderChildren(folder) { page -> shown += "${page.size} rows on the caller ${caller.running} after ${server.pagesAsked()}" }
        }

        caller.run()
        runCurrent()
        assertEquals(emptyList(), shown, "the first page waits for its caller")
        assertEquals(listOf("0"), server.pagesAsked(), "and the listing waits for the page to be shown")

        caller.run()
        runCurrent()
        assertEquals(listOf("500 rows on the caller true after [0]"), shown)
        assertEquals(listOf("0", "500"), server.pagesAsked())

        caller.run()
        runCurrent()
        assertEquals(listOf("500 rows on the caller true after [0]", "1000 rows on the caller true after [0, 500]"), shown)
        assertFalse(listing.isCompleted, "the whole listing waits for its caller too")

        caller.run()
        assertEquals(1001, listing.await().size)
        assertEquals(2, shown.size, "the last page is the answer, not progress")
    }

    @Test
    fun `an item is handed to a held caller before its on deck episode is asked for`() = runTest {
        val server = JellyfinTestServer { request ->
            if ("Resume" in request.path || "NextUp" in request.path) {
                FakeResponse(body = """{"Items":[]}""")
            } else {
                FakeResponse(body = """{"Id":"show-1","Type":"Series","Name":"Show"}""")
            }
        }
        val client = client(server)
        val caller = HeldCaller()
        val ready = mutableListOf<String>()
        fun onDeckAsked() = server.requests.any { "Resume" in it.path }
        val detail = backgroundScope.async(caller) {
            client.fetchItemWithOnDeck("show-1") { item -> ready += "${item.title} on the caller ${caller.running}, on deck asked ${onDeckAsked()}" }
        }

        caller.run()
        runCurrent()
        assertEquals(emptyList(), ready)
        assertFalse(onDeckAsked())

        caller.run()
        runCurrent()
        assertEquals(listOf("Show on the caller true, on deck asked false"), ready)
        assertTrue(onDeckAsked())

        caller.run()
        assertEquals("show-1", detail.await().item?.id)
    }

    @Test
    fun `a call of several requests comes back to its caller once`() = runTest {
        val server = folderServer()
        val client = client(server)
        val caller = HeldCaller()
        val listing = backgroundScope.async(caller) { client.fetchFolderChildren(folder) }

        caller.run()
        runCurrent()

        assertEquals(listOf("0", "500", "1000"), server.pagesAsked())
        assertEquals(1, caller.waiting)
        caller.run()
        assertEquals(1001, listing.await().size)
    }

    @Test
    fun `cancelling a held caller stops the request its client is making`() = runTest {
        var stopped = false
        val server = JellyfinTestServer {
            try {
                awaitCancellation()
            } finally {
                stopped = true
            }
        }
        val client = client(server)
        val caller = HeldCaller()
        val call = backgroundScope.launch(caller) { client.fetchLibraries() }
        caller.run()
        runCurrent()
        assertEquals(1, server.requests.size)

        call.cancel()
        runCurrent()

        assertTrue(stopped, "without waiting for the caller to run")
        caller.run()
        assertTrue(call.isCancelled)
    }

    @Test
    fun `every member leaves a held caller at once and asks nothing on it`() = runTest {
        with(HeldCalls(this)) {
            // One library to the views request and the body to everything else.
            fun answering(body: String = "{}") = JellyfinTestServer { request ->
                asked()
                FakeResponse(body = if (request.path.endsWith("Views")) """{"Items":[{"Id":"1","Name":"Movies","CollectionType":"movies"}]}""" else body)
            }
            val server = answering()
            val client = client(server)
            val film = MediaItem(id = "1", backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE)
            callBackend(client)
            call("setFavorite") { client.setFavorite(film, true) }
            call("stampLibrary") { client.stampLibrary(film) }
            call("fetchSeasonEpisodesPage") { client.fetchSeasonEpisodesPage("1", "2") }
            call("resolveTranscodedDownload") { client.resolveTranscodedDownload(film, 0, null, TranscodeQualityPreset.P720_2MBPS) }
            call("stopDownloadTranscode") { client.stopDownloadTranscode("https://jf.local/Videos/1/stream?PlaySessionId=session") }
            call("fetchPlayableFolderDescendants") { client.fetchPlayableFolderDescendants("1") }
            call("fetchRandomLibraryVideos") { client.fetchRandomLibraryVideos("1", 10) }
            call("fetchAccountPreferences") { client.fetchAccountPreferences() }
            call("updateAccountPreferences") { client.updateAccountPreferences(AccountPreferencesPatch.of(AccountPreferenceKey.AUTO_SELECT_AUDIO, true)) }
            call("fetchEditableMetadataItem") { client.fetchEditableMetadataItem("1") }
            call("updateMetadataItem") { client.updateMetadataItem("1", JsonObject(emptyMap())) }
            call("fetchTagFacetValues") { client.fetchTagFacetValues("Genres") }
            call("getRemoteImages") { client.getRemoteImages("1", "Primary") }
            call("downloadRemoteImage") { client.downloadRemoteImage("1", "Primary", "https://img.example/1.jpg") }
            call("uploadItemImage") { client.uploadItemImage("1", "Primary", ByteArray(1), "image/png") }
            call("fetchPlaybackBundle") { client.fetchPlaybackBundle("1") }
            val video = SubtitleSearchVideo(film, "1", emptySet(), { null })
            call("findSubtitles") { client.findSubtitles(video, "fr", null) }
            val found = JellyfinFoundSubtitle(SubtitleSearchHit("1", "Film.fr.srt", ""), "1", "fr", "srt", false)
            call("downloadFoundSubtitle") { client.downloadFoundSubtitle(video, found, { true }) { _, _ -> SourceSwitchOutcome.APPLIED } }
            callLiveTv(answering().liveTv(backgroundScope, requests = StandardTestDispatcher(testScheduler)))
            val tunes = answering("""{"MediaSources":[{"Id":"1","Container":"ts","LiveStreamId":"live-1","SupportsDirectPlay":true}]}""")
            callSession(tunes.liveTv(backgroundScope, requests = StandardTestDispatcher(testScheduler)).startPlayback("channel")!!)
            callCache(JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { emptyList() }, { emptyList() }), StandardTestDispatcher(testScheduler)))
        }
    }

    @Test
    fun `an answer is stored and mapped before its held caller sees it`() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = seasonRows) }
        val client = client(server)
        val caller = HeldCaller()
        val seasons = backgroundScope.async(caller) { client.fetchChildren("1") }
        caller.run()
        runCurrent()

        assertEquals(1, caller.waiting, "the answer is on its way to its caller")
        assertEquals(1, server.store.rows.size)
        caller.run()
        assertEquals(listOf("Season 1"), seasons.await().map { it.title })
    }

    @Test
    fun `a request goes out while the rows of another member are being mapped`() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = seasonRows) }
        val mapping = HeldCaller()
        val client = client(server, mapping)
        val children = async { client.fetchChildren("1") }
        runCurrent()
        assertEquals(1, mapping.waiting, "the rows wait to be mapped, off the client's own context")
        assertEquals(1, server.requests.size)

        client.fetchLibraries()

        assertTrue(server.requests.last().path.endsWith("Views"))
        assertFalse(children.isCompleted)
        mapping.run()
        assertEquals(listOf("Season 1"), children.await().map { it.title })
    }

    @Test
    fun `a cancelled caller stops a long row mapping at the next row`() = runTest {
        val server = JellyfinTestServer()
        val core = server.core()
        val liveTv = server.liveTv(this)

        val items = rowsReadByACancelledMapping(
            { number -> mapOf("Id" to JsonPrimitive("film-$number"), "Type" to JsonPrimitive("Movie"), "Name" to JsonPrimitive("Film $number")) },
            core::mapItems,
        )
        val programs = rowsReadByACancelledMapping(
            { number -> mapOf("Id" to JsonPrimitive("program-$number"), "Name" to JsonPrimitive("Program $number")) },
            liveTv::programsFromJson,
        )

        assertEquals(setOf(0, 1, 2), items)
        assertEquals(setOf(0, 1, 2), programs)
    }
}
