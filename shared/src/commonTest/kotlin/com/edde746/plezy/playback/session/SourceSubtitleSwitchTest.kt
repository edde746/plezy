package com.edde746.plezy.playback.session

import com.edde746.plezy.backend.PlaybackSubtitleSidecar
import com.edde746.plezy.backend.SubtitlePreference
import com.edde746.plezy.backend.SubtitleSidecar
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaSubtitleTrack
import dev.edde746.mpv.engine.TrackKind
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

private val english = MediaSubtitleTrack(id = 11, index = 2, codec = "subrip", language = "English", languageCode = "en", title = "English", selected = false, forced = false)
private val french = MediaSubtitleTrack(
    id = 12, codec = "srt", language = "Français", languageCode = "fr", title = "Français", selected = false, forced = false,
    key = "/library/streams/12", external = true,
)
private const val FRENCH_URL = "https://srv/library/streams/12.srt?encoding=utf-8"

/**
 * A Plex movie with an embedded English (stream 11) and an external French (12) subtitle, [burned] the English one
 * selected, on another server ([kind]) the same; the server serves the French file.
 */
internal fun TestScope.subtitleRig(transcoding: Boolean, burned: Boolean = false, kind: BackendKind = BackendKind.PLEX) =
    SessionRig(this, sessionBackend(kind)).apply {
        subtitleServer = { respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n") }
        backend.initialize = { options ->
            val stream = SessionBackend.streamOf(options)
            stream.copy(
                isTranscoding = transcoding,
                mediaInfo = stream.mediaInfo?.copy(subtitleTracks = listOf(english.copy(selected = burned), french)),
                subtitleSidecars = listOf(PlaybackSubtitleSidecar(12, SubtitleSidecar(FRENCH_URL, "Français", "fr", "srt"), preload = true)),
            )
        }
        engine.fileTracks = listOf(track(1, TrackKind.AUDIO, "en", "English", selected = true))
    }

/** The engine lists the French sidecar the open added (the last file it got), when not already listed. */
internal fun TestScope.listSidecar(rig: SessionRig) {
    val file = rig.engine.addedSubtitles.last().first
    if (rig.engine.state.tracks.any { it.kind == TrackKind.SUBTITLE && it.externalFilename == file }) return
    val id = (rig.engine.state.tracks.filter { it.kind == TrackKind.SUBTITLE }.maxOfOrNull { it.id } ?: 0) + 1
    val french = track(id, TrackKind.SUBTITLE, "fr", "Français", external = true, codec = "subrip").copy(externalFilename = file)
    rig.engine.report { s -> s.copy(tracks = s.tracks + french) }
    runCurrent()
}

/** The server subtitle shown, as [SessionInfo.sourceSubtitles] marks it. */
internal fun SessionRig.shownSourceSubtitle(): Int? = session.info.value.sourceSubtitles.singleOrNull { it.selected }?.id

/** A pick among the server's subtitles: selected in the engine where it can be, else reloaded with it. */
class SourceSubtitleSwitchTest {
    private fun TestScope.rig(transcoding: Boolean, burned: Boolean = false) = subtitleRig(transcoding, burned)

    @Test
    fun aTranscodeOffersWhatItCanShowOfTheServersSubtitles() = runTest {
        with(rig(transcoding = true)) {
            val bitmapFile = MediaSubtitleTrack(
                id = 13, codec = "pgs", language = "Deutsch", languageCode = "de", selected = false, forced = false,
                key = "/library/streams/13", external = true,
            )
            val textFileWithoutSidecar = MediaSubtitleTrack(
                id = 14, codec = "srt", language = "Español", languageCode = "es", selected = false, forced = false,
                key = "/library/streams/14", external = true,
            )
            val initialize = backend.initialize
            backend.initialize = { options ->
                val stream = initialize(options)
                stream.copy(mediaInfo = stream.mediaInfo?.let { it.copy(subtitleTracks = it.subtitleTracks + bitmapFile + textFileWithoutSidecar) })
            }
            play(movie())
            open(600.0)
            assertEquals(
                listOf(11, 12, 13),
                session.info.value.sourceSubtitles.map { it.id },
                "the embedded and the sidecarred text, the burned bitmap; not a text file with no sidecar to show it",
            )
        }
    }

    @Test
    fun aListedSidecarIsSelectedInPlaceAndOffToo() = runTest {
        with(rig(transcoding = true)) {
            play(movie())
            open(600.0)
            idle()

            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last())
            assertEquals(12, shownSourceSubtitle())
            assertEquals(1, backend.initializations.size, "a sidecar the engine has needs no reload")

            session.selectSourceTrack(TrackKind.SUBTITLE, null)
            idle()
            assertEquals(TrackKind.SUBTITLE to null, engine.selections.last())
            assertNull(shownSourceSubtitle())
            assertEquals(1, backend.initializations.size)
        }
    }

    @Test
    fun aPauseWhileASubtitlePickIsStoredPausesTheVideo() = runTest {
        with(subtitleRig(transcoding = true, kind = BackendKind.JELLYFIN)) {
            play(movie(backend = BackendKind.JELLYFIN))
            open(600.0)
            idle()
            val stored = CompletableDeferred<Unit>()
            memoryGate = stored
            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            runCurrent()
            session.engine.setPaused(true)
            idle()
            assertTrue(engine.state.paused, "no file opens: the video playing pauses at once")
            stored.complete(Unit)
            idle()
            assertTrue(engine.state.paused)
            assertEquals(1, engine.loads.size)
        }
    }

    @Test
    fun `a stream that dies while a subtitle pick is stored opens again where it was`() = runTest {
        with(subtitleRig(transcoding = true, kind = BackendKind.JELLYFIN)) {
            play(movie(backend = BackendKind.JELLYFIN))
            open(600.0)
            at(300.0)
            val stored = CompletableDeferred<Unit>()
            memoryGate = stored
            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            runCurrent()
            engine.report { it.copy(eof = true, paused = true) }
            idle()
            engine.report { it.copy(buffering = false) }
            idle()
            assertFalse(session.engineState.value.eof, "nothing ended yet")
            assertEquals(1, engine.loads.size)
            stored.complete(Unit)
            idle()
            assertEquals(2, engine.loads.size)
            assertEquals(300.0, engine.loads.last().startSeconds)
            assertTrue(backend.reports.none { it.positionMs == 600_000L }, "it never reached its end")
        }
    }

    @Test
    fun theTickFollowsTheSessionsPickNotTheServersSelectedFlag() = runTest {
        with(rig(transcoding = true, burned = true)) {
            play(movie())
            open(600.0)
            listSidecar(this)
            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()
            assertEquals(12, shownSourceSubtitle(), "the server still says English")
            session.selectSourceTrack(TrackKind.SUBTITLE, null)
            idle()
            assertEquals(emptyList(), session.info.value.sourceSubtitles.filter { it.selected })
        }
        with(rig(transcoding = false, burned = true)) {
            play(movie())
            open(600.0)
            assertEquals(emptyList(), session.info.value.sourceSubtitles, "the engine's own tracks are the choice")
        }
    }

    @Test
    fun theSameChoiceAgainReloadsNothing() = runTest {
        with(rig(transcoding = true)) {
            play(movie())
            open(600.0)
            idle()
            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()

            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()
            assertEquals(1, backend.initializations.size)
            assertEquals(1, engine.loads.size)
            assertEquals(12, shownSourceSubtitle())
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last())
        }
    }

    @Test
    fun anEmbeddedTargetOnATranscodeReloadsToBurnItIn() = runTest {
        with(rig(transcoding = true)) {
            play(movie())
            open(600.0)
            at(42.0)

            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            idle()
            assertEquals(2, backend.initializations.size)
            assertEquals(2, engine.loads.size)
            assertEquals(42.0, engine.loads.last().startSeconds)
            open(600.0)
            assertEquals(11, shownSourceSubtitle())
        }
    }

    @Test
    fun aPickWhileAQualitySwitchResolvesJoinsIt() = runTest {
        with(rig(transcoding = true)) {
            play(movie())
            open(600.0)
            at(42.0)
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            runCurrent()
            assertEquals(11, shownSourceSubtitle(), "the pick shows while the switch resolves")
            gate.complete(Unit)
            idle()
            assertEquals(2, backend.initializations.size, "the first open and one switch with both picks")
            assertEquals(TranscodeQualityPreset.P720_2MBPS, backend.initializations.last().qualityPreset)
            assertIs<SubtitlePreference.Track>(backend.initializations.last().preferredSubtitleTrack)
            assertEquals(42.0, engine.loads.last().startSeconds)
            open(600.0)
            assertEquals(11, shownSourceSubtitle())
        }
    }

    @Test
    fun aBurnedSubtitleReloadsForAnyOtherChoiceButNotForItself() = runTest {
        with(rig(transcoding = true, burned = true)) {
            play(movie())
            open(600.0)
            listSidecar(this)
            assertEquals(11, shownSourceSubtitle())

            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            idle()
            assertEquals(1, backend.initializations.size, "the burned subtitle again is unchanged")

            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()
            assertEquals(2, backend.initializations.size, "burned pixels can't be swapped for a sidecar in place")
        }
    }

    @Test
    fun aDirectPlaySelectsTheFilesOwnTrackInPlace() = runTest {
        with(rig(transcoding = false)) {
            engine.fileTracks = engine.fileTracks + track(1, TrackKind.SUBTITLE, "en", "English", codec = "subrip")
            play(movie())
            open(600.0)

            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            idle()
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last())
            assertEquals(1, backend.initializations.size)
        }
    }

    @Test
    fun aSidecarNotListedYetIsSelectedOnceTheEngineListsIt() = runTest {
        with(rig(transcoding = true)) {
            val gate = CompletableDeferred<Unit>()
            subtitleServer = {
                gate.await()
                respond("1\n00:00:01,000 --> 00:00:02,000\nBonjour\n")
            }
            play(movie())
            open(600.0)

            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            runCurrent()
            assertEquals(1, backend.initializations.size)
            assertEquals(12, shownSourceSubtitle())
            assertFalse(TrackKind.SUBTITLE to 1L in engine.selections)

            gate.complete(Unit)
            idle()
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last())
            assertEquals(1, backend.initializations.size)
        }
    }

    @Test
    fun aJellyfinSubtitleTheServerFailsToExtractStaysOffUntilAnotherPickFetchesIt() = runTest {
        val extractedEnglish = english.copy(index = 11, key = "/Videos/m1/src/Subtitles/11/0/Stream.srt", usesExternalDelivery = true)
        val externalFrench = french.copy(index = 12, selected = true, key = "/Videos/m1/src/Subtitles/12/0/Stream.srt", usesExternalDelivery = true)
        with(SessionRig(this, SessionBackend(backend = BackendKind.JELLYFIN))) {
            val extractionFails = CompletableDeferred<Unit>()
            var extractions = 0
            subtitleServer = { req ->
                if (req.url.encodedPath.contains("/Subtitles/11/") && extractions++ == 0) {
                    extractionFails.await()
                    respond("", HttpStatusCode.InternalServerError)
                } else {
                    respond("1\n00:00:01,000 --> 00:00:02,000\nHello\n")
                }
            }
            backend.initialize = { options ->
                val stream = SessionBackend.streamOf(options)
                stream.copy(
                    isTranscoding = true,
                    mediaInfo = stream.mediaInfo?.copy(subtitleTracks = listOf(extractedEnglish, externalFrench), defaultSubtitleStreamIndex = 12),
                    subtitleSidecars = listOf(
                        PlaybackSubtitleSidecar(
                            11,
                            SubtitleSidecar("https://srv/Videos/m1/src/Subtitles/11/0/Stream.srt?api_key=tok", "English", "en", "subrip"),
                            preload = false,
                        ),
                        PlaybackSubtitleSidecar(
                            12,
                            SubtitleSidecar("https://srv/Videos/m1/src/Subtitles/12/0/Stream.srt?api_key=tok", "Français", "fr", "srt", isDefault = true),
                            preload = true,
                        ),
                    ),
                )
            }
            engine.fileTracks = listOf(track(1, TrackKind.AUDIO, "en", "English", selected = true))
            play(movie(backend = BackendKind.JELLYFIN))
            open(600.0)
            idle()
            assertEquals(12, shownSourceSubtitle())
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last { it.first == TrackKind.SUBTITLE })
            assertEquals(1, subtitleRequests.size, "only the preloaded external file fetched at open")

            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            runCurrent()
            assertEquals(1, backend.initializations.size, "switching to an extracted text sidecar keeps the running transcode")
            assertEquals(1, engine.loads.size)
            assertEquals(11, shownSourceSubtitle())
            assertEquals(TrackKind.SUBTITLE to null, engine.selections.last(), "hides previous subtitle while extracting")
            assertEquals(2, subtitleRequests.size, "lazy embedded subtitle fetch started on demand")

            elapse(40.seconds)
            assertEquals(
                TrackKind.SUBTITLE to null,
                engine.selections.last { it.first == TrackKind.SUBTITLE },
                "the French one stays hidden while the server extracts",
            )

            extractionFails.complete(Unit)
            idle()
            assertEquals(TrackKind.SUBTITLE to null, engine.selections.last { it.first == TrackKind.SUBTITLE }, "no French posing as English")
            assertEquals(11, shownSourceSubtitle())
            assertEquals(emptyList(), engine.addedSubtitles.drop(1))

            session.selectSourceTrack(TrackKind.SUBTITLE, 11)
            idle()
            assertEquals(3, subtitleRequests.size, "picking English again fetches it again")
            assertEquals(TrackKind.SUBTITLE to 2L, engine.selections.last())
            assertEquals(1, backend.initializations.size)
        }
    }

    @Test
    fun `a sidecar the engine rejected lends its stream to no later track`() = runTest {
        val german = french.copy(id = 13, language = "Deutsch", languageCode = "de", title = "Deutsch", key = "/library/streams/13")
        with(rig(transcoding = true)) {
            backend.initialize = { options ->
                val stream = SessionBackend.streamOf(options)
                stream.copy(
                    isTranscoding = true,
                    mediaInfo = stream.mediaInfo?.copy(subtitleTracks = listOf(english, french, german)),
                    subtitleSidecars = listOf(
                        PlaybackSubtitleSidecar(12, SubtitleSidecar("/subs/12.srt", "Français", "fr", "srt"), preload = true),
                        PlaybackSubtitleSidecar(13, SubtitleSidecar("/subs/13.srt", "Deutsch", "de", "srt"), preload = true),
                    ),
                )
            }
            engine.deadSubtitles = setOf("/subs/12.srt")
            play(movie())
            open(600.0)
            idle()

            session.selectSourceTrack(TrackKind.SUBTITLE, 12)
            idle()
            assertFalse(TrackKind.SUBTITLE to 1L in engine.selections, "the German track doesn't show for French")

            session.selectSourceTrack(TrackKind.SUBTITLE, 13)
            idle()
            assertEquals(TrackKind.SUBTITLE to 1L, engine.selections.last())
            assertEquals(13, shownSourceSubtitle())
        }
    }
}
