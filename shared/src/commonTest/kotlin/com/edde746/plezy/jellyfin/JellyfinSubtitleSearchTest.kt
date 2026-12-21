package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.HealthStatus
import com.edde746.plezy.data.testData
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.playback.session.SubtitleDownloadOutcome
import com.edde746.plezy.playback.session.SubtitleSearchHit
import com.edde746.plezy.playback.tracks.SourceSwitchOutcome
import com.edde746.plezy.playback.tracks.SubtitleSearchVideo
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class JellyfinSubtitleSearchTest {
    private val data = testData()
    private val switched = mutableListOf<Int>()
    private val renumbered = mutableListOf<Map<Int, Int>>()

    @AfterTest
    fun closeData() = data.close()

    private fun TestScope.client(server: JellyfinTestServer, dialect: MediaBrowserDialect = MediaBrowserDialect.JELLYFIN, onRequestRefused: (() -> Unit)? = null): JellyfinClient {
        val connection = server.connection(dialect)
        return JellyfinClient(
            connection = connection,
            http = server.http,
            identity = JellyfinDeviceIdentity("Plezy Linux", "Test Box", "1.2.3", connection.deviceId),
            cache = JellyfinApiCache(server.store, JellyfinCacheResolver(server.store, { listOf(connection) }, { emptyList() })),
            scope = CoroutineScope(coroutineContext),
            favorites = data.liveTvFavorites,
            onRequestRefused = onRequestRefused,
            timeSource = testScheduler.timeSource,
        )
    }

    private suspend fun TestScope.searchAfterHealthCheck(client: JellyfinClient): Boolean {
        client.checkHealth()
        runCurrent()
        return client.capabilities.externalSubtitleSearch
    }

    @Test
    fun theSearchFollowsTheUsersPolicyAndTheLoadedSubtitleFetchers() = runTest {
        var policy = """{"IsAdministrator":true}"""
        var fetchers: String? = """[{"Name":"Podnapisi"}]"""
        val server = JellyfinTestServer { request ->
            when {
                request.path == "/Users/Me" -> FakeResponse(body = """{"Policy":$policy}""")
                fetchers == null -> FakeResponse(500)
                else -> FakeResponse(body = """{"SubtitleFetchers":$fetchers}""")
            }
        }
        val c = client(server)
        assertTrue(searchAfterHealthCheck(c), "an admin, whatever the flag says, with any subtitle fetcher")
        fetchers = null
        assertTrue(searchAfterHealthCheck(c), "a failed probe keeps the last answer")
        fetchers = "[]"
        assertFalse(searchAfterHealthCheck(c), "no fetcher, no search")
        policy = """{"EnableSubtitleManagement":true}"""
        fetchers = """[{"Name":"Open Subtitles"}]"""
        assertTrue(searchAfterHealthCheck(c), "a user allowed to manage subtitles")
        policy = """{"EnableSubtitleManagement":false}"""
        val asked = server.requests.size
        assertFalse(searchAfterHealthCheck(c), "and not once the permission goes")
        assertEquals(asked + 1, server.requests.size, "without asking for the fetchers")

        val emby = JellyfinTestServer { FakeResponse(body = """{"Policy":{"IsAdministrator":true}}""") }
        assertFalse(searchAfterHealthCheck(client(emby, MediaBrowserDialect.EMBY)), "never on Emby")
        assertEquals(1, emby.requests.size)
    }

    @Test
    fun theHealthCheckDoesNotWaitForTheFetcherProbeWhichGivesUpInTime() = runTest {
        var probeCut = false
        val server = JellyfinTestServer { request ->
            if (request.path == "/Users/Me") FakeResponse(body = """{"Policy":{"IsAdministrator":true}}""") else try { awaitCancellation() } finally { probeCut = true }
        }
        val c = client(server)
        assertEquals(HealthStatus.ONLINE, withTimeoutOrNull(1.seconds) { c.checkHealth() })
        advanceTimeBy(9.seconds)
        runCurrent()
        assertTrue(probeCut, "the probe's request is given up within its 8 s")
        assertFalse(c.capabilities.externalSubtitleSearch)
    }

    @Test
    fun aRefusedFetcherProbeStartsNoRefusalCheckSoTheProbesStop() = runTest {
        val server = JellyfinTestServer { request ->
            if (request.path == "/Users/Me") FakeResponse(body = """{"Policy":{"IsAdministrator":true}}""") else FakeResponse(403)
        }
        var checks = 0
        lateinit var c: JellyfinClient
        // As the server manager verifies a refusal, capped so that a loop ends.
        c = client(server) { if (++checks < 5) launch { c.checkHealth() } }
        searchAfterHealthCheck(c)
        assertEquals(0, checks, "the probe's 403 is not taken for a refused account")
        assertEquals(1, server.requests.count { it.path == "/Libraries/AvailableOptions" })
    }

    @Test
    fun aSlowerOlderProbeDoesNotOverwriteANewerDenial() = runTest {
        var policy = """{"IsAdministrator":true}"""
        val olderAnswer = CompletableDeferred<Unit>()
        val server = JellyfinTestServer { request ->
            if (request.path == "/Users/Me") {
                FakeResponse(body = """{"Policy":$policy}""")
            } else {
                olderAnswer.await()
                FakeResponse(body = """{"SubtitleFetchers":[{"Name":"Podnapisi"}]}""")
            }
        }
        val c = client(server)
        c.checkHealth()
        runCurrent()
        policy = """{"EnableSubtitleManagement":false}"""
        assertFalse(searchAfterHealthCheck(c))
        olderAnswer.complete(Unit)
        runCurrent()
        assertFalse(c.capabilities.externalSubtitleSearch, "the older probe's answer is dropped")
    }

    private val film = MediaItem(id = "film-1", backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = "Le Film", serverId = "machine-1")

    private fun video(item: MediaItem = film, mediaSourceId: String? = "film-1", part: Int = 0) = SubtitleSearchVideo(item, mediaSourceId, emptySet(), { null }, part)

    @Test
    fun aSearchAsksForThePlayingVersionOfAFilmOrEpisodeAndListsNameProviderFormatAndSDH() = runTest {
        val server = JellyfinTestServer {
            FakeResponse(
                body = """[
                {"Id":"os-1","Name":"Film.2024.1080p.GalaxyRG","ProviderName":"Open Subtitles","Format":"srt","HearingImpaired":true},
                {"Id":"os-2","Name":"Film.2024.720p.YIFY","ProviderName":"Open Subtitles","Format":"ass"},
                {"Name":"no id, not downloadable"},
                {"Id":"os-3","Name":"no format, its file unknown"}]""",
            )
        }
        val c = client(server)
        val found = c.findSubtitles(video(), "fr", null)
        c.findSubtitles(video(mediaSourceId = "alt-2"), "fr", null)
        assertEquals(listOf("/Items/film-1/RemoteSearch/Subtitles/fr", "/Items/alt-2/RemoteSearch/Subtitles/fr"), server.requests.map { it.path }, "a merged alternate version is its own item")
        assertEquals(
            listOf(SubtitleSearchHit("os-1", "Film.2024.1080p.GalaxyRG", "Open Subtitles · SRT · SDH"), SubtitleSearchHit("os-2", "Film.2024.720p.YIFY", "Open Subtitles · ASS")),
            found.map { it.hit },
        )
        assertTrue(c.searchesSubtitlesFor(video()) && c.searchesSubtitlesFor(video(film.copy(kind = MediaKind.EPISODE))))
        assertFalse(c.searchesSubtitlesFor(video(film.copy(kind = MediaKind.CLIP))))
        assertFalse(c.searchesSubtitlesFor(video(part = 1)), "a stacked film's later part is a plain video to the server")
    }

    private fun stream(index: Int, path: String, language: String?, codec: String = "srt", forced: Boolean = false) =
        """{"Index":$index,"Type":"Subtitle","IsExternal":true,"Path":"$path","Codec":"$codec","IsForced":$forced""" +
            (language?.let { ""","Language":"$it"""" } ?: "") + "}"

    /** [id]'s detail row: its one source lists the video, one audio row and [subtitles] after them. */
    private fun item(id: String, subtitles: List<String>) = FakeResponse(
        body = """{"Id":"$id","Type":"Movie","Name":"Film","MediaSources":[{"Id":"$id","Path":"/m/Film.mkv","MediaStreams":[
            {"Index":${subtitles.size},"Type":"Video","Codec":"h264"},
            {"Index":${subtitles.size + 1},"Type":"Audio","Codec":"aac","Language":"eng"}
            ${subtitles.joinToString("") { ",$it" }}]}]}""",
    )

    private val english = stream(0, "/m/Film.en.srt", "eng")
    private val french = stream(1, "/m/Film.fr.srt", "fre")

    /**
     * A server whose item [id] lists [before] until the download's POST, then each listing of [after] in turn (the last
     * one from then on; null fails it). Every other request answers 404.
     */
    private fun downloadServer(before: List<String>, vararg after: List<String>?, id: String = "film-1"): JellyfinTestServer {
        var posted = false
        var polls = 0
        return JellyfinTestServer { request ->
            when {
                request.method == "POST" && request.path == "/Items/$id/RemoteSearch/Subtitles/os-1" -> FakeResponse(204, body = "").also { posted = true }
                request.path == "/Items/$id" && !posted -> item(id, before)
                request.path == "/Items/$id" -> after[minOf(polls++, after.size - 1)]?.let { item(id, it) } ?: FakeResponse(500)
                else -> FakeResponse(404)
            }
        }
    }

    private fun found(language: String = "fr") =
        JellyfinFoundSubtitle(SubtitleSearchHit("os-1", "Film.$language.srt", "Open Subtitles"), "os-1", language, "srt", false)

    private suspend fun JellyfinClient.download(found: JellyfinFoundSubtitle = found(), video: SubtitleSearchVideo = video(), isCurrent: () -> Boolean = { true }) =
        downloadFoundSubtitle(video, found, isCurrent) { id, moved -> switched += id; renumbered += moved; SourceSwitchOutcome.APPLIED }

    private fun JellyfinTestServer.calls() = requests.map { "${it.method} ${it.path}" }

    @Test
    fun aDownloadFindsItsNewFileByPathAndSwitchesToItsIndexAfterTheRescanRenumberedEveryStream() = runTest {
        val server = downloadServer(listOf(english), listOf(english), null, listOf(stream(0, "/m/Film.fr.sdh.srt", "fre"), stream(1, "/m/Film.en.srt", "eng")))
        assertEquals(SubtitleDownloadOutcome.APPLIED, client(server).download())
        assertEquals(listOf(0), switched, "the new file's index, not the old English row's")
        assertEquals(listOf(mapOf(0 to 1)), renumbered, "the English file already there, by its path")
        assertEquals(6_000L, testScheduler.currentTime, "polled every 2 s, past a failed read")
        val read = "GET /Items/film-1"
        assertEquals(listOf(read, "POST /Items/film-1/RemoteSearch/Subtitles/os-1", read, read, read), server.calls())
        assertTrue("Film.fr.sdh.srt" in server.store.get("machine-1/user-1", "/Users/user-1/Items/film-1").toString(), "the row playback reloads from lists the new file")
    }

    @Test
    fun onlyOneNewFileInTheSearchedLanguageFormatAndForcedFlagIsTheDownload() = runTest {
        val others = listOf(english, french, stream(2, "/m/Film.de.srt", "ger"), stream(3, "/m/Film.fr.ass", "fre", codec = "ass"), stream(4, "/m/Film.fr.forced.srt", "fre", forced = true))
        assertEquals(SubtitleDownloadOutcome.TIMED_OUT, client(downloadServer(listOf(english, french), others)).download())
        assertEquals(30_000L, testScheduler.currentTime, "a file already there, or in another language, format or forced flag; the rescan gets 30 s")
        val twice = downloadServer(listOf(english), listOf(english, french, stream(2, "/m/Film.fr.0.srt", "fre")))
        assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, client(twice).download())
        assertEquals(3, twice.requests.size, "two candidates decline it at the first poll listing both: files only add up")
        assertEquals(emptyList(), switched)
        val greek = downloadServer(listOf(english), listOf(stream(0, "/m/Film.el.srt", "Greek, Modern (1453-)"), english))
        assertEquals(SubtitleDownloadOutcome.APPLIED, client(greek).download(found("el")), "a language Jellyfin keeps as its name, by the code in the file name")
    }

    @Test
    fun theWaitEndsThirtySecondsAfterTheDownloadHoweverLongEachReadTakes() = runTest {
        val row = Json.parseToJsonElement(item("film-1", listOf(english)).body).jsonObject
        val search = JellyfinSubtitleSearch(client(JellyfinTestServer { FakeResponse(204, body = "") }).core, testScheduler.timeSource) { delay(9.seconds); row }
        assertEquals(SubtitleDownloadOutcome.TIMED_OUT, search.download(video(), found(), { true }) { _, _ -> error("no new file") })
        assertEquals(42_000L, testScheduler.currentTime, "no read starts once 30 s have passed since the download, 9 s after the first")
    }

    @Test
    fun aRegionalVariantIsSearchedAsItsLanguage() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = """[{"Id":"os-1","Format":"srt"}]""") }
        val c = client(server)
        val found = listOf("pt-BR", "pt-PT", "zh-Hans", "zh-Hant", "es-419").map { (c.findSubtitles(video(), it, null).single() as JellyfinFoundSubtitle).language }
        val codes = listOf("pt", "pt", "zh", "zh", "es")
        assertEquals(codes.map { "/Items/film-1/RemoteSearch/Subtitles/$it" }, server.requests.map { it.path }, "the Open Subtitles plugin splits its ids on dashes")
        assertEquals(codes, found, "the code its file is saved under")
    }

    @Test
    fun anUnreadableListingOrARefusedDownloadFailsItWithoutPolling() = runTest {
        val unreadable = JellyfinTestServer { request -> if (request.method == "GET") FakeResponse(500) else FakeResponse(204, body = "") }
        assertTrue(runCatching { client(unreadable).download() }.isFailure)
        assertEquals(listOf("GET /Items/film-1"), unreadable.calls(), "no download asked")
        val refused = JellyfinTestServer { request -> if (request.method == "POST") FakeResponse(500) else item("film-1", listOf(english)) }
        assertTrue(runCatching { client(refused).download() }.isFailure)
        assertEquals(listOf("GET /Items/film-1", "POST /Items/film-1/RemoteSearch/Subtitles/os-1"), refused.calls())
    }

    @Test
    fun aListingWithoutThePlayingSourceOrAllItsSubtitleFilesIsNoSnapshotToCompareWith() = runTest {
        val elsewhere = """{"MediaSources":[{"Id":"alt-2","MediaStreams":[$english]}]}"""
        val incomplete = listOf(elsewhere, """{"MediaSources":[{"Id":"film-1"}]}""", """{"MediaSources":[{"Id":"film-1","MediaStreams":[$english,{"Index":1,"Type":"Subtitle","IsExternal":true}]}]}""")
        for (before in incomplete) {
            var posted = false
            // Had the provider failed, the next listing would be the files already there.
            val server = JellyfinTestServer { request ->
                when {
                    request.method == "POST" -> FakeResponse(204, body = "").also { posted = true }
                    posted -> item("film-1", listOf(english, french))
                    else -> FakeResponse(body = before)
                }
            }
            assertTrue(runCatching { client(server).download() }.isFailure, before)
            assertEquals(listOf("GET /Items/film-1"), server.calls(), "no download asked")
        }
        var polls = 0
        val server = JellyfinTestServer { request ->
            when {
                request.method == "POST" -> FakeResponse(204, body = "")
                request.method == "GET" && polls++ == 1 -> FakeResponse(body = elsewhere.replace(english, french))
                else -> item("film-1", if (polls == 1) listOf(english) else listOf(stream(0, "/m/Film.fr.sdh.srt", "fre"), english))
            }
        }
        assertEquals(SubtitleDownloadOutcome.APPLIED, client(server).download())
        assertEquals(listOf(0), switched, "a poll without the playing source is read again, never taken for another's")
    }

    @Test
    fun aMergedAlternateVersionGetsTheFileAndThePlayingItemRowIsReadAgainBeforeTheSwitch() = runTest {
        val alternate = stream(0, "/m/Film.alt.fr.srt", "fre")
        val server = downloadServer(listOf(english), listOf(alternate, english), id = "alt-2")
        val alt = server.handler
        var playingReads = 0
        // The playing item lists the alternate's source too, as the server lists merged versions.
        val playingRow = """{"Id":"film-1","Type":"Movie","MediaSources":[{"Id":"film-1","MediaStreams":[]},{"Id":"alt-2","MediaStreams":[$english,${stream(2, "/m/Film.alt.fr.srt", "fre")}]}]}"""
        server.handler = { request -> if (request.path == "/Items/film-1") (if (playingReads++ == 0) FakeResponse(500) else FakeResponse(body = playingRow)) else alt(request) }
        val atSwitch = mutableListOf<List<String>>()
        val outcome = client(server).downloadFoundSubtitle(video(mediaSourceId = "alt-2"), found(), { true }) { id, _ -> switched += id; atSwitch += server.calls(); SourceSwitchOutcome.APPLIED }
        assertEquals(SubtitleDownloadOutcome.APPLIED, outcome)
        assertEquals(listOf(2), switched, "the file's index in that row, found by its path, should a rescan have renumbered it")
        val (alt2, playing) = "GET /Items/alt-2" to "GET /Items/film-1"
        assertEquals(
            listOf(listOf(alt2, "POST /Items/alt-2/RemoteSearch/Subtitles/os-1", alt2, playing, alt2, playing)),
            atSwitch,
            "the row playback reloads from is read again before the switch, a failed read retried",
        )
        assertTrue("Film.alt.fr.srt" in server.store.get("machine-1/user-1", "/Users/user-1/Items/film-1").toString(), "and cached with the new file")
    }

    @Test
    fun playbackMovingOnEndsTheWaitUnapplied() = runTest {
        val server = downloadServer(listOf(english), listOf(stream(0, "/m/Film.fr.srt", "fre"), english))
        assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, client(server).download(isCurrent = { testScheduler.currentTime == 0L }))
        assertEquals(emptyList(), switched)
        assertTrue("POST /Items/film-1/RemoteSearch/Subtitles/os-1" in server.calls())
    }
}
