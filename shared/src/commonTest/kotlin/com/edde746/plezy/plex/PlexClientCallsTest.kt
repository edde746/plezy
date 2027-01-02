package com.edde746.plezy.plex

import com.edde746.plezy.servers.PlexTvUser
import com.edde746.plezy.backend.AudioQualityPreset
import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.backend.HeldCaller
import com.edde746.plezy.backend.HeldCalls
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.model.MediaSubtitleTrack
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.coroutines.CoroutineContext
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What a caller sees of a Plex client that runs its calls somewhere else. */
class PlexClientCallsTest {
    private val seasonRows = """{"MediaContainer":{"Metadata":[{"ratingKey":"2","type":"season","title":"Season 1"}]}}"""

    /**
     * A client answering [body] to everything and telling [asked] of each request; its calls and its row mappings each
     * have a dispatcher on the test scheduler.
     */
    private fun TestScope.client(
        asked: () -> Unit = {},
        body: String = """{"MediaContainer":{}}""",
        store: MemoryApiCacheStore = MemoryApiCacheStore(),
        mapping: CoroutineContext = StandardTestDispatcher(testScheduler),
    ) = testPlexClient(
        { asked().let { jsonResponse(body) } },
        store = store,
        scope = backgroundScope,
        requests = StandardTestDispatcher(testScheduler),
        mapping = mapping,
        providers = PlexMediaProviders(epg = listOf(PlexEpgProvider("provider-a", "/provider-a/grid", "2"))),
    ).also { it.bindPlexTvUser(PlexTvUser("plex.account-1", "account-token")) }

    @Test
    fun `every member leaves a held caller at once and asks nothing on it`() = runTest {
        with(HeldCalls(this)) {
            val client = client(::asked)
            callBackend(client)
            call("applyToken") { client.applyToken("token-2") }
            call("forProfile") { client.forProfile("token-2", testProfileScope, RecordingPlexClientEvents()) }
            call("fetchSortOptions") { client.fetchSortOptions("1") }
            call("serverSupportsVideoTranscoding") { client.serverSupportsVideoTranscoding() }
            call("createPlaylistFromUri") { client.createPlaylistFromUri("List", uri = "server://machine-1/x") }
            call("addItemsToPlaylistByUri") { client.addItemsToPlaylistByUri("1", "server://machine-1/x") }
            call("createCollectionFromUri") { client.createCollectionFromUri("1", "Set", "server://machine-1/x") }
            call("addItemsToCollectionByUri") { client.addItemsToCollectionByUri("1", "server://machine-1/x") }
            call("getLibrarySectionPrefs") { client.getLibrarySectionPrefs("1") }
            call("analyzeLibrary") { client.analyzeLibrary("1") }
            call("emptyLibraryTrash") { client.emptyLibraryTrash("1") }
            call("fetchFilterValues") { client.fetchFilterValues("/library/sections/1/genre") }
            call("getLibraryFilters") { client.getLibraryFilters("1") }
            call("fetchFirstCharacters") { client.fetchFirstCharacters("1") }
            call("getVideoPlaybackData") { client.getVideoPlaybackData("1") }
            call("buildTranscodeStartPath") {
                client.buildTranscodeStartPath("1", 0, preset = TranscodeQualityPreset.P720_2MBPS, sessionIdentifier = "s", transcodeSessionId = "t")
            }
            call("selectSubtitleStreamForBurn") { client.selectSubtitleStreamForBurn(7, MediaSubtitleTrack(id = 3, codec = "pgs", selected = false, forced = false)) }
            call("buildMusicTranscodeStartPath") {
                client.buildMusicTranscodeStartPath("1", 0, preset = AudioQualityPreset.entries.last(), sessionIdentifier = "s", transcodeSessionId = "t")
            }
            call("pingTranscodeSession") { client.pingTranscodeSession("t") }
            call("resolveTranscodedDownload") {
                client.resolveTranscodedDownload(
                    com.edde746.plezy.model.MediaItem(id = "1", backend = com.edde746.plezy.model.BackendKind.PLEX, kind = com.edde746.plezy.model.MediaKind.MOVIE),
                    0,
                    null,
                    TranscodeQualityPreset.P720_2MBPS,
                )
            }
            call("stopDownloadTranscode") { client.stopDownloadTranscode("$TEST_BASE_URL/video/:/transcode/universal/start.ts?session=t") }
            call("selectStreams") { client.selectStreams(7, audioStreamId = 2) }
            call("searchSubtitles") { client.searchSubtitles("1", "eng") }
            call("downloadSubtitle") { client.downloadSubtitle("1", "key", "srt", "eng", hearingImpaired = false, forced = false, providerTitle = "provider") }
            call("downloadBifFile") { client.downloadBifFile(7, 1024) }
            call("createPlayQueue") { client.createPlayQueue(uri = "server://machine-1/x", type = "video") }
            call("getPlayQueue") { client.getPlayQueue(1) }
            call("createShowPlayQueue") { client.createShowPlayQueue("1", startingEpisodeKey = "2") }
            call("fetchEditableItem") { client.fetchEditableItem("1") }
            call("updateMetadata") { client.updateMetadata(1, "1", 1, title = "Title") }
            call("findMatches") { client.findMatches("1") }
            call("applyMatch") { client.applyMatch("1", "guid") }
            call("unmatchItem") { client.unmatchItem("1") }
            call("getAvailableArtwork") { client.getAvailableArtwork("1", "posters") }
            call("setArtworkFromUrl") { client.setArtworkFromUrl("1", "posters", "https://img.example/1.jpg") }
            call("uploadArtwork") { client.uploadArtwork("1", "posters", ByteArray(1)) }
            call("getMetadataPrefs") { client.getMetadataPrefs("1") }
            call("updateMetadataPrefs") { client.updateMetadataPrefs("1", mapOf("a" to "b")) }
            call("getActivities") { client.getActivities() }
            call("cancelActivity") { client.cancelActivity("uuid") }
            call("updateEndpointPreferences") { client.updateEndpointPreferences(listOf("https://other.test"), switchToFirst = true) }
            call("applyLanguage") { client.applyLanguage("fr") }
            call("initMediaProviders") { client.initMediaProviders() }
            callLiveTv(client.liveTv)
            call("fetchDvrs") { client.liveTv.dvr!!.fetchDvrs() }
            call("reloadGuide") { client.liveTv.dvr!!.reloadGuide("1") }
            call("processRecordingRules") { client.liveTv.dvr!!.processRecordingRules() }
            call("fetchSubscriptionMapping") { client.liveTv.dvr!!.fetchSubscriptionMapping("provider-a", listOf("1")) }
            call("fetchHubs") { client.liveTv.whatsOn!!.fetchHubs() }
            val tuned = client(::asked, """{"MediaContainer":{"Metadata":[{"ratingKey":"1","key":"/livetv/sessions/1"}]}}""").liveTv.startPlayback("channel", "dvr")!!
            call("streamUrlAt") { tuned.streamUrlAt() }
            callSession(tuned)
            val cache = PlexApiCache(MemoryApiCacheStore(), requests = StandardTestDispatcher(testScheduler))
            callCache(cache)
            call("copyPinnedMetadata") { cache.copyPinnedMetadata("scope", "other", "1") }
        }
    }

    @Test
    fun `an answer is mapped and stored before its held caller sees it`() = runTest {
        val store = MemoryApiCacheStore()
        val client = client(body = seasonRows, store = store)
        val caller = HeldCaller()
        val seasons = backgroundScope.async(caller) { client.fetchChildren("1") }
        caller.run()
        runCurrent()

        assertEquals(1, caller.waiting, "the answer is on its way to its caller")
        assertEquals(1, store.rows.size, "stored, which follows the mapping")
        caller.run()
        assertEquals(listOf("Season 1"), seasons.await().map { it.title })
    }

    @Test
    fun `a request goes out while the rows of another member are being mapped`() = runTest {
        val mapping = HeldCaller()
        var asked = 0
        val client = client(asked = { asked++ }, body = seasonRows, mapping = mapping)
        val page = async { client.fetchChildrenPage("1") }
        runCurrent()
        assertEquals(1, mapping.waiting, "the rows wait to be mapped, off the client's own context")
        assertEquals(1, asked)

        assertEquals(HealthStatus.ONLINE, client.checkHealth())

        assertEquals(2, asked)
        assertFalse(page.isCompleted)
        mapping.run()
        assertEquals(listOf("Season 1"), page.await().items.map { it.title })
    }

    @Test
    fun `answers of one stored listing are stored in the order they came`() = runTest {
        // A mapping context that is slow for the first answer alone: it holds that one and maps later ones at once.
        val slow = HeldCaller()
        var mappings = 0
        val mapping = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = if (mappings++ == 0) slow.dispatch(context, block) else block.run()
        }
        val store = MemoryApiCacheStore()
        var answers = 0
        val client = testPlexClient(
            { jsonResponse("""{"MediaContainer":{"Metadata":[{"ratingKey":"2","type":"season","title":"Answer ${++answers}"}]}}""") },
            store = store,
            scope = backgroundScope,
            requests = StandardTestDispatcher(testScheduler),
            mapping = mapping,
        )
        val first = async { client.fetchChildren("1") }
        runCurrent()
        val second = async { client.fetchChildren("1") }
        runCurrent()
        slow.run()

        assertEquals(listOf("Answer 1"), first.await().map { it.title })
        assertEquals(listOf("Answer 2"), second.await().map { it.title })
        assertTrue("Answer 2" in store.rows.values.single().data, "the later answer is the one kept")
    }
}
