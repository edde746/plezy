package com.edde746.plezy.playback.session

import com.edde746.plezy.backend.PlaybackInitializationOptions
import com.edde746.plezy.backend.PlaybackSubtitleSidecar
import com.edde746.plezy.backend.SubtitlePreference
import com.edde746.plezy.backend.SubtitleSidecar
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaAudioTrack
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPart
import com.edde746.plezy.model.MediaPartTimeline
import com.edde746.plezy.model.MediaSubtitleTrack
import com.edde746.plezy.model.findSourceAudioTrackForIntent
import com.edde746.plezy.playback.source.FakeDownloads
import com.edde746.plezy.playback.tracks.FoundSubtitle
import com.edde746.plezy.playback.tracks.SourceSwitchOutcome
import com.edde746.plezy.playback.tracks.SubtitleSearchBackend
import com.edde746.plezy.playback.tracks.SubtitleSearchVideo
import com.edde746.plezy.playback.tracks.subtitleDownloadOutcomeFor
import dev.edde746.mpv.engine.TrackKind
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.SystemFileSystem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private val english = MediaSubtitleTrack(id = 11, codec = "subrip", languageCode = "en", selected = false, forced = false)

/** An external subtitle row [id] in [language], served as a sidecar at `/sub/[id]`. */
private fun sidecarRow(id: Int, language: String) =
    MediaSubtitleTrack(id = id, codec = "srt", languageCode = language, title = language, selected = false, forced = false, key = "/sub/$id", external = true)

/**
 * A server whose providers search movies: each call lands in [searches]; a download, once [answer] completes, makes
 * the file list [rows] (true) and switches to [foundId]. [keepsIds] false: its rescan renumbers every stream, the files
 * already there as [renumbered] says. [timeline]: a stacked item's. A row with a key is served as a sidecar there.
 * [audio]: the file's audio rows.
 */
private class SearchingBackend(
    private val keepsIds: Boolean = true,
    private val answer: CompletableDeferred<Unit>? = null,
    var timeline: MediaPartTimeline? = null,
    private val foundId: Int = 12,
    private val renumbered: Map<Int, Int> = emptyMap(),
    private val rows: (downloaded: Boolean) -> List<MediaSubtitleTrack> = { listOfNotNull(english, sidecarRow(12, "fr").takeIf { _ -> it }) },
    private val audio: List<MediaAudioTrack> = listOf(MediaAudioTrack(id = 1, codec = "aac", languageCode = "en", selected = false), MediaAudioTrack(id = 2, codec = "aac", languageCode = "ja", selected = true)),
) : SessionBackend(), SubtitleSearchBackend {
    val searches = mutableListOf<String>()
    private var downloaded = false

    init {
        initialize = { options ->
            val stream = streamOf(options)
            val subtitles = rows(downloaded)
            stream.copy(
                mediaInfo = stream.mediaInfo?.copy(audioTracks = audio, subtitleTracks = subtitles, partTimeline = timeline),
                subtitleSidecars = subtitles.mapNotNull { row -> row.key?.let { PlaybackSubtitleSidecar(row.id, SubtitleSidecar("https://srv$it", row.title, row.languageCode, "srt"), preload = true) } },
            )
        }
    }

    override val subtitleDownloadKeepsStreamIds: Boolean get() = keepsIds

    override fun searchesSubtitlesFor(video: SubtitleSearchVideo): Boolean = video.item.kind == MediaKind.MOVIE || video.item.kind == MediaKind.EPISODE

    override suspend fun findSubtitles(video: SubtitleSearchVideo, language: String, title: String?): List<FoundSubtitle> {
        searches += "find ${video.item.id} ${video.mediaSourceId} part ${video.part} ${video.existingSourceIds} $language $title"
        return listOf(object : FoundSubtitle { override val hit = SubtitleSearchHit("k1", "Movie.fr.srt", "Providers") })
    }

    override suspend fun downloadFoundSubtitle(
        video: SubtitleSearchVideo,
        found: FoundSubtitle,
        isCurrent: () -> Boolean,
        switchToSource: suspend (sourceStreamId: Int, renumbered: Map<Int, Int>) -> SourceSwitchOutcome,
    ): SubtitleDownloadOutcome {
        answer?.await()
        searches += "download ${found.hit.key} ${isCurrent()}"
        if (!isCurrent()) return SubtitleDownloadOutcome.NOT_APPLIED
        downloaded = true
        return subtitleDownloadOutcomeFor(switchToSource(foundId, renumbered))
    }
}

/** The subtitle search goes through the server's [SubtitleSearchBackend], for the file playing. */
class SubtitleSearchSessionTest {
    private fun TestScope.offered(backend: SessionBackend, item: MediaItem = movie()) = rig(backend) {
        play(item)
        open(600.0)
        session.info.value.subtitleSearch
    }

    /** Searches and downloads k1 on [rig]'s video: [during] runs while the server looks for the file, [after] once found. */
    private suspend fun TestScope.download(rig: SessionRig, answer: CompletableDeferred<Unit>? = null, during: () -> Unit = {}, after: () -> Unit = {}) =
        with(rig) {
            session.searchSubtitles("fr", null)
            val outcome = backgroundScope.async { session.downloadSubtitle("k1") }
            idle()
            during()
            answer?.complete(Unit)
            idle()
            after()
            open(600.0)
            idle()
            outcome.await()
        }

    /** [block] on a [SessionRig] over [backend], whose sidecar files go once it ends. */
    private inline fun <T> TestScope.rig(backend: SessionBackend, block: SessionRig.() -> T): T = with(SessionRig(this, backend)) {
        try {
            block()
        } finally {
            if (SystemFileSystem.exists(subtitleDirectory)) {
                SystemFileSystem.list(subtitleDirectory).forEach { SystemFileSystem.delete(it) }
                SystemFileSystem.delete(subtitleDirectory)
            }
        }
    }

    private fun PlaybackInitializationOptions.subtitleRow() = (preferredSubtitleTrack as? SubtitlePreference.Track)?.sourceStreamId

    @Test
    fun theSearchIsOfferedWhereTheServerSearchesThatKindOfItem() = runTest {
        assertTrue(offered(SearchingBackend()))
        assertFalse(offered(SearchingBackend(), movie().copy(kind = MediaKind.CLIP)), "a kind its providers don't search")
        assertFalse(offered(SearchingBackend().apply { capabilities = capabilities.copy(externalSubtitleSearch = false) }), "a server whose search is off for this user")
        assertFalse(offered(SessionBackend()), "a server that can't search, whatever its capabilities say")
    }

    @Test
    fun aSearchAndItsDownloadAskTheServerForThePlayingVersionThenReloadWithTheRowItFound() = runTest {
        val backend = SearchingBackend()
        rig(backend) {
            subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n") }
            play(movie())
            open(600.0)
            assertEquals(SubtitleDownloadOutcome.APPLIED, download(this))
            assertEquals(listOf("find m1 v1080 part 0 [11] fr null", "download k1 true"), backend.searches)
            assertEquals(2, backend.initializations.size)
            assertEquals(12, backend.initializations.last().subtitleRow(), "the row the server found")
        }
        val stacked = SearchingBackend(timeline = MediaPartTimeline.fromParts(listOf(MediaPart("part-1", durationMs = 300_000), MediaPart("part-2", durationMs = 300_000)), currentIndex = 1))
        rig(stacked) {
            play(movie())
            open(300.0)
            assertEquals(listOf(SubtitleSearchHit("k1", "Movie.fr.srt", "Providers")), session.searchSubtitles("fr", null))
            assertEquals(listOf("find m1 v1080 part 1 [11] fr null"), stacked.searches, "a stacked item's part playing")
        }
    }

    @Test
    fun aDownloadThatNeverShowsIsNotAppliedAndTheSubtitleShownBeforeComesBack() = runTest {
        for (keepsIds in listOf(true, false)) {
            // Two English rows alike, the second shown; a server that renumbers lists the new file first.
            val rows = { downloaded: Boolean ->
                when {
                    keepsIds -> listOfNotNull(english, english.copy(id = 12), sidecarRow(13, "fr").takeIf { downloaded })
                    downloaded -> listOf(sidecarRow(11, "fr"), english.copy(id = 12), english.copy(id = 13))
                    else -> listOf(english, english.copy(id = 12))
                }
            }
            val backend = SearchingBackend(keepsIds = keepsIds, foundId = if (keepsIds) 13 else 11, rows = rows)
            rig(backend) {
                subtitleServer = { respond("", HttpStatusCode.NotFound) }
                engine.fileTracks = listOf(track(1, TrackKind.SUBTITLE, "en", codec = "subrip"), track(2, TrackKind.SUBTITLE, "en", codec = "subrip"))
                play(movie())
                open(600.0)
                session.selectSourceTrack(TrackKind.SUBTITLE, 12)
                idle()
                val case = "ids kept: $keepsIds"
                assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, download(this), "$case: its sidecar never loaded")
                assertEquals(2L, engine.state.tracks.singleOrNull { it.selected }?.id, "$case: the second English shown before")
                elapse(40.seconds)
                assertEquals(2L, engine.state.tracks.singleOrNull { it.selected }?.id, "$case: and no later pass for the file undoes it")
            }
        }
    }

    @Test
    fun aDownloadDroppedDuringItsWaitStillBringsBackTheSubtitleShownBefore() = runTest {
        rig(SearchingBackend()) {
            subtitleServer = { respond("", HttpStatusCode.NotFound) }
            engine.fileTracks = listOf(track(1, TrackKind.SUBTITLE, "en", codec = "subrip"))
            play(movie())
            open(600.0)
            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            idle()
            session.searchSubtitles("fr", null)
            val outcome = backgroundScope.async { session.downloadSubtitle("k1") }
            idle()
            open(600.0)
            idle()
            outcome.cancel()
            elapse(40.seconds)
            assertEquals(1L, engine.state.tracks.singleOrNull { it.selected }?.id, "the sheet closed while the file failed to show")
        }
    }

    @Test
    fun aTranscodeTakesADownloadedFileOnlyOnceItsSidecarLoads() = runTest {
        rig(SearchingBackend()) {
            subtitleServer = { respond("", HttpStatusCode.NotFound) }
            play(movie()) { it.copy(qualityPreset = TranscodeQualityPreset.P720_2MBPS) }
            open(600.0)
            assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, download(this), "a file is a sidecar on a transcode, not burned in")
        }
    }

    @Test
    fun anotherFileDuringTheWaitLeavesADownloadWhoseNumbersDontSurviveItUnapplied() = runTest {
        val parts = listOf(MediaPart("part-1", durationMs = 300_000), MediaPart("part-2", durationMs = 300_000))
        for (case in listOf("a version opened", "a version opening", "the next part")) {
            val answer = CompletableDeferred<Unit>()
            val backend = SearchingBackend(keepsIds = false, answer = answer, timeline = if (case == "the next part") MediaPartTimeline.fromParts(parts) else null)
            rig(backend) {
                play(movie())
                open(600.0)
                val during = {
                    if (case == "a version opening") backend.initializationGate = CompletableDeferred()
                    if (case == "the next part") {
                        backend.timeline = MediaPartTimeline.fromParts(parts, currentIndex = 1)
                        session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                    } else {
                        session.selectVersion(1)
                    }
                    idle()
                    if (case != "a version opening") open(600.0)
                }
                val outcome = download(this, answer, during, after = {
                    backend.initializationGate?.complete(Unit)
                    idle()
                })
                assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, outcome, case)
                assertEquals(2, backend.initializations.size, "$case: no subtitle reload")
                assertNotEquals(12, backend.initializations.last().subtitleRow(), case)
            }
        }
    }

    @Test
    fun theReloadForADownloadWhoseNumbersDontSurviveItOpensOnlyTheFilePlaying() = runTest {
        val parts = listOf(MediaPart("part-1", durationMs = 300_000), MediaPart("part-2", durationMs = 300_000))
        for (case in listOf("4K listed first", "a download just finished", "the next part")) {
            val backend = SearchingBackend(keepsIds = false, timeline = if (case == "the next part") MediaPartTimeline.fromParts(parts) else null)
            rig(backend) {
                subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n") }
                play(movie())
                open(600.0)
                val listed = backend.initialize
                when (case) {
                    // The rescan reordered the versions: only a request naming the 1080p one still gets it.
                    "4K listed first" -> backend.initialize = { options ->
                        listed(options).let { if (options.selectedMediaSourceId == "v1080") it else it.copy(videoUrl = "https://srv/m1/v4k", selectedMediaSourceId = "v4k") }
                    }
                    "a download just finished" -> downloads.add(FakeDownloads.Copy("srv", "m1", listOf("/dl/m1.mkv"), mediaSourceId = "v1080"))
                    else -> backend.timeline = MediaPartTimeline.fromParts(parts, currentIndex = 1)
                }
                val outcome = download(this)
                assertEquals(if (case == "4K listed first") SubtitleDownloadOutcome.APPLIED else SubtitleDownloadOutcome.NOT_APPLIED, outcome, case)
                assertEquals("https://srv/m1/v1080", engine.loads.last().url, case)
            }
        }
    }

    @Test
    fun aQualitySwitchDuringTheWaitKeepsTheFileAndTakesTheDownload() = runTest {
        val answer = CompletableDeferred<Unit>()
        val backend = SearchingBackend(keepsIds = false, answer = answer)
        rig(backend) {
            subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n") }
            play(movie())
            open(600.0)
            val outcome = download(this, answer, during = {
                session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                idle()
                open(600.0)
            })
            assertEquals(SubtitleDownloadOutcome.APPLIED, outcome)
            assertEquals(listOf(TranscodeQualityPreset.ORIGINAL, TranscodeQualityPreset.P720_2MBPS, TranscodeQualityPreset.P720_2MBPS), backend.initializations.map { it.qualityPreset })
            assertEquals(12, backend.initializations.last().subtitleRow())
        }
    }

    @Test
    fun aDownloadThatLandsWhileTheNextEpisodeLoadsLeavesItAlone() = runTest {
        val answer = CompletableDeferred<Unit>()
        val backend = SearchingBackend(answer = answer)
        rig(backend) {
            backend.episodes = listOf(episode("e1", 1, BackendKind.PLEX), episode("e2", 2, BackendKind.PLEX))
            play(backend.episodes!!.first())
            open(600.0)
            val outcome = download(this, answer, during = {
                backend.initializationGate = CompletableDeferred()
                session.playNextEpisode()
                idle()
            }, after = {
                backend.initializationGate?.complete(Unit)
                idle()
            })
            assertEquals(SubtitleDownloadOutcome.NOT_APPLIED, outcome)
            assertEquals(listOf("e1", "e2"), backend.initializations.map { it.metadata.id }, "the next episode opened, with no subtitle reload")
            assertNotEquals(12, backend.initializations.last().subtitleRow(), "the next episode isn't given the last one's subtitle")
        }
    }

    @Test
    fun afterADownloadThatRenumberedEveryStreamTheAudioAndSecondSubtitleAreAskedForByWhatTheyAre() = runTest {
        for (keepsIds in listOf(false, true)) {
            val renumbered = { downloaded: Boolean ->
                if (downloaded) listOf(sidecarRow(11, "de"), sidecarRow(12, "en"), sidecarRow(13, "fr")) else listOf(sidecarRow(11, "en"), sidecarRow(12, "fr"))
            }
            val backend = SearchingBackend(keepsIds = keepsIds, foundId = 11, rows = renumbered)
            rig(backend) {
                subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nHi\n") }
                play(movie()) { it.copy(audioStreamId = 2, qualityPreset = TranscodeQualityPreset.P720_2MBPS) }
                open(600.0)
                // The engine lists the sidecars it was given, as it does once the file is loaded.
                val sidecars = engine.addedSubtitles.mapIndexed { i, (local, title, language) ->
                    track(100L + i, TrackKind.SUBTITLE, language, title, external = true, codec = "subrip").copy(externalFilename = local)
                }
                engine.report { s -> s.copy(tracks = s.tracks + sidecars) }
                runCurrent()
                session.onSecondSubtitleSelected(sidecars.single { it.title == "fr" }.id)
                session.searchSubtitles("de", null)
                val outcome = backgroundScope.async { session.downloadSubtitle("k1") }
                idle()
                // The reload's sidecars, as the engine lists them before the file reports loaded.
                val second = engine.secondSelections.lastOrNull()?.let { id -> engine.state.tracks.singleOrNull { it.id == id }?.title }
                open(600.0)
                idle()
                assertEquals(SubtitleDownloadOutcome.APPLIED, outcome.await())
                val reload = backend.initializations.last()
                val case = "ids kept: $keepsIds"
                assertEquals(if (keepsIds) 2 else null, reload.selectedAudioStreamId, case)
                assertEquals(if (keepsIds) null else "ja", reload.preferredAudioTrack?.language, case)
                assertEquals(if (keepsIds) "en" else "fr", second, "$case (a server that keeps them never moves French)")
            }
        }
    }

    @Test
    fun afterADownloadThatRenumberedEveryStreamTheAudioPlayingKeepsItsPlaceAmongIdenticalRows() = runTest {
        val dub = MediaAudioTrack(id = 1, codec = "aac", languageCode = "en", channels = 2, selected = false, isDefault = true)
        val backend = SearchingBackend(keepsIds = false, audio = listOf(dub, dub.copy(id = 2, selected = true, isDefault = false)))
        rig(backend) {
            subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n") }
            backend.episodes = listOf(episode("e1", 1, BackendKind.PLEX), episode("e2", 2, BackendKind.PLEX))
            play(backend.episodes!!.first())
            open(600.0)
            assertEquals(SubtitleDownloadOutcome.APPLIED, download(this))
            // The downloaded subtitle took index 0: every row moved up one, in the same order.
            val renumbered = listOf(dub.copy(id = 2), dub.copy(id = 3, isDefault = false))
            assertEquals(3, findSourceAudioTrackForIntent(backend.initializations.last().preferredAudioTrack!!, renumbered)?.id, "the second, not the default")
            // Another file lists its own rows: the place stays behind.
            for (other in listOf({ session.selectVersion(1) }, { session.playNextEpisode() })) {
                other()
                idle()
                open(600.0)
                assertNull(backend.initializations.last().preferredAudioTrack?.position)
            }
        }
    }

    @Test
    fun aSecondSubtitleStaysItsFileThroughTheRenumberingBesideALookalikeDownloadThatArrivesFirst() = runTest {
        for (late in listOf(false, true)) {
            // The new French file looks like the old one to every matcher: only the server's paths tell them apart.
            val rows = { downloaded: Boolean ->
                if (downloaded) listOf(sidecarRow(11, "fr").copy(title = "fr new"), sidecarRow(12, "en"), sidecarRow(13, "fr")) else listOf(sidecarRow(11, "en"), sidecarRow(12, "fr"))
            }
            val backend = SearchingBackend(keepsIds = false, foundId = 11, renumbered = mapOf(11 to 12, 12 to 13), rows = rows)
            rig(backend) {
                val oldFrench = CompletableDeferred<Unit>()
                subtitleServer = { request ->
                    if (late && request.url.encodedPath == "/sub/13") oldFrench.await()
                    respond("1\n00:00:01,000 --> 00:00:02,000\nHi\n")
                }
                play(movie())
                open(600.0)
                val sidecars = engine.addedSubtitles.mapIndexed { i, (local, title, language) ->
                    track(100L + i, TrackKind.SUBTITLE, language, title, external = true, codec = "subrip").copy(externalFilename = local)
                }
                engine.report { s -> s.copy(tracks = s.tracks + sidecars) }
                runCurrent()
                session.onSecondSubtitleSelected(sidecars.single { it.title == "fr" }.id)
                session.searchSubtitles("fr", null)
                val outcome = backgroundScope.async { session.downloadSubtitle("k1") }
                idle()
                oldFrench.complete(Unit)
                idle()
                val second = engine.secondSelections.lastOrNull()?.let { id -> engine.state.tracks.singleOrNull { it.id == id }?.title }
                assertEquals("fr", second, if (late) "the old file, fetched after the new one" else "the old file, not the new one")
                open(600.0)
                idle()
                assertEquals(SubtitleDownloadOutcome.APPLIED, outcome.await())
            }
        }
    }

    @Test
    fun aSecondSubtitleCarriedFromTheItemBeforeStaysItsFileThroughTheRenumbering() = runTest {
        // Carried over, the second subtitle is only "a French file", and the download is one too: the rescan moves both.
        val rows = { downloaded: Boolean ->
            if (downloaded) listOf(sidecarRow(11, "fr").copy(title = "fr new"), sidecarRow(12, "en"), sidecarRow(13, "fr")) else listOf(sidecarRow(11, "en"), sidecarRow(12, "fr"))
        }
        val backend = SearchingBackend(keepsIds = false, foundId = 11, renumbered = mapOf(11 to 12, 12 to 13), rows = rows)
        rig(backend) {
            subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nHi\n") }
            play(movie()) { it.copy(secondarySubtitleTrack = SubtitlePreference.Track(language = "fr", isExternal = true)) }
            open(600.0)
            // The file opens with the tracks its sidecars were added as, and the second subtitle picked among them.
            val sidecars = engine.addedSubtitles.mapIndexed { i, (local, title, language) ->
                track(1L + i, TrackKind.SUBTITLE, language, title, external = true, codec = "subrip").copy(externalFilename = local, secondary = 1L + i == engine.secondSelections.lastOrNull())
            }
            engine.report { s -> s.copy(tracks = s.tracks + sidecars) }
            idle()
            fun second() = engine.state.tracks.singleOrNull { it.secondary }?.title
            assertEquals("fr", second(), "carried onto the French file")
            session.searchSubtitles("fr", null)
            val outcome = backgroundScope.async { session.downloadSubtitle("k1") }
            idle()
            elapse(6.seconds)
            assertEquals("fr", second(), "the old file, not the new one")
            open(600.0)
            idle()
            assertEquals(SubtitleDownloadOutcome.APPLIED, outcome.await())
        }
    }

    @Test
    fun aSecondSubtitleKeptThroughADownloadStillCarriesToTheNextEpisode() = runTest {
        for (pickedHere in listOf(false, true)) {
            var nextEpisode = false
            val rows = { downloaded: Boolean ->
                when {
                    nextEpisode -> listOf(sidecarRow(21, "en"), sidecarRow(22, "fr"))
                    downloaded -> listOf(sidecarRow(11, "fr").copy(title = "fr new"), sidecarRow(12, "en"), sidecarRow(13, "fr"))
                    else -> listOf(sidecarRow(11, "en"), sidecarRow(12, "fr"))
                }
            }
            val backend = SearchingBackend(keepsIds = false, foundId = 11, renumbered = mapOf(11 to 12, 12 to 13), rows = rows)
            rig(backend) {
                subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nHi\n") }
                backend.episodes = listOf(episode("e1", 1, BackendKind.PLEX), episode("e2", 2, BackendKind.PLEX))
                play(backend.episodes!!.first()) { if (pickedHere) it else it.copy(secondarySubtitleTrack = SubtitlePreference.Track(language = "fr", isExternal = true)) }
                open(600.0)
                // The file opens with the tracks its sidecars were added as, and the second subtitle picked among them.
                val sidecars = engine.addedSubtitles.mapIndexed { i, (local, title, language) ->
                    track(1L + i, TrackKind.SUBTITLE, language, title, external = true, codec = "subrip").copy(externalFilename = local, secondary = 1L + i == engine.secondSelections.lastOrNull())
                }
                engine.report { s -> s.copy(tracks = s.tracks + sidecars) }
                idle()
                if (pickedHere) {
                    val french = sidecars.single { it.title == "fr" }.id
                    session.onSecondSubtitleSelected(french)
                    engine.selectSecondSubtitle(french)
                }
                val case = if (pickedHere) "picked here" else "carried"
                assertEquals(SubtitleDownloadOutcome.APPLIED, download(this), case)
                nextEpisode = true
                session.playNextEpisode()
                elapse(6.seconds)
                assertEquals("fr", engine.state.tracks.singleOrNull { it.secondary }?.title, "$case: on the next episode too")
            }
        }
    }
}
