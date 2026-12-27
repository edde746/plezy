package com.edde746.plezy.playback.session

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.PlaybackFailureReason
import com.edde746.plezy.backend.TranscodeFallbackReason
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.PlaybackFailure
import com.edde746.plezy.playback.report.ReportKind
import com.edde746.plezy.playback.source.FakeDownloads
import com.edde746.plezy.playback.source.FakePlaybackServers
import com.edde746.plezy.plex.TEST_SERVER_ID
import com.edde746.plezy.plex.jsonResponse
import com.edde746.plezy.plex.testPlexClient
import com.edde746.plezy.settings.AppSettings
import dev.edde746.mpv.engine.EngineErrorKind
import dev.edde746.mpv.engine.TrackKind
import io.ktor.http.HttpMethod
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/** How a play starts and how an in-place reload runs: one at a time, the newest play winning. */
class PlaybackSessionReloadTest {
    private fun TestScope.rig(backend: BackendKind = BackendKind.PLEX) = SessionRig(this, sessionBackend(backend))

    @Test
    fun aPlayOnAServerWithoutAClientFailsAsUnavailableAndLoadsNothing() = runTest {
        with(rig()) {
            session.start(PlayRequest.Item(ServerId("gone"), "m1", item = movie()))
            runCurrent()
            val failure = assertIs<PlaybackFailure.Server>(session.info.value.failure)
            assertEquals(PlaybackFailureReason.SERVER_UNAVAILABLE, failure.reason)
            assertEquals(emptyList(), backend.initializations)
            assertEquals(emptyList(), engine.loads)
        }
    }

    /** Plex's subtitle results are the item's: one found before or during a switch to another version still downloads. */
    @Test
    fun aSubtitleFoundWhileTheItemReloadsDownloads() = runTest {
        val answer = CompletableDeferred<Unit>()
        val puts = mutableListOf<String>()
        fun media(id: Int) = """{"id":$id,"container":"mkv","Part":[{"id":$id,"key":"/library/parts/$id/file.mkv","Stream":[]}]}"""
        val plex = testPlexClient(
            { request ->
                val path = request.url.encodedPath
                when {
                    request.method == HttpMethod.Put -> jsonResponse("").also { puts += path }
                    path == "/library/metadata/42/subtitles" -> {
                        answer.await()
                        jsonResponse("""{"MediaContainer":{"Stream":[{"id":"7","key":"/sub/7","codec":"srt","languageCode":"en"}]}}""")
                    }
                    path == "/library/metadata/42" ->
                        jsonResponse("""{"MediaContainer":{"Metadata":[{"ratingKey":"42","type":"movie","title":"Movie","Media":[${media(1)},${media(2)}]}]}}""")
                    else -> jsonResponse("{}")
                }
            },
            scope = backgroundScope,
        )
        with(SessionRig(this, servers = FakePlaybackServers(plex))) {
            session.start(PlayRequest.Item(ServerId(TEST_SERVER_ID), "42", item = movie("42").copy(serverId = TEST_SERVER_ID)))
            runCurrent()
            open(600.0)
            val search = async { session.searchSubtitles("en", null) }
            runCurrent()
            session.selectVersion(1)
            idle()
            assertEquals(2, engine.loads.size, "the other version loaded")
            answer.complete(Unit)
            val hit = search.await().single()
            // It then waits for the server to list the subtitle, by the real clock.
            backgroundScope.launch { session.downloadSubtitle(hit.key) }
            runCurrent()
            assertEquals(listOf("/library/metadata/42/subtitles"), puts.filter { it.endsWith("subtitles") })
        }
    }

    @Test
    fun aNewerPlayWinsOverOneStillResolving() = runTest {
        with(rig()) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.start(PlayRequest.Item(ServerId("srv"), "m1", item = movie("m1")))
            runCurrent()
            session.start(PlayRequest.Item(ServerId("srv"), "m2", item = movie("m2")))
            runCurrent()
            gate.complete(Unit)
            idle()
            assertEquals(listOf("https://srv/m2/v1080"), engine.loads.map { it.url }, "the first play's late resolve opens nothing")
            assertEquals("srv:m2", session.playingKey.value)
        }
    }

    @Test
    fun aPickWhileASwitchResolvesReplacesItAndTheLastPickOpens() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            assertTrue(session.info.value.resolving, "the switch shows the player loading")
            session.selectQuality(TranscodeQualityPreset.P480_1_5MBPS)
            session.selectVersion(1)
            runCurrent()
            with(session.info.value) {
                assertTrue(resolving)
                assertEquals(1, versionIndex, "the version picked last shows")
                assertEquals(TranscodeQualityPreset.P480_1_5MBPS, quality?.selected, "the quality picked last shows")
            }
            gate.complete(Unit)
            idle()
            assertEquals(2, backend.initializations.size, "the first open and the last switch alone")
            assertEquals(TranscodeQualityPreset.P480_1_5MBPS, backend.initializations.last().qualityPreset)
            assertEquals(1, backend.initializations.last().selectedMediaIndex)
            assertEquals(listOf("https://srv/m1/v1080", "https://srv/m1/transcode/P480_1_5MBPS"), engine.loads.map { it.url })
            assertEquals(60.0, engine.loads.last().startSeconds)
            assertEquals(false, engine.pauses.last(), "playing before, playing after")
            assertFalse(session.info.value.resolving)
        }
    }

    @Test
    fun `a pick before the last picks file shows a picture opens at the same position`() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(200.0)
            session.selectVersion(1)
            idle()
            assertEquals(200.0, engine.loads.last().startSeconds)
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            assertEquals("https://srv/m1/transcode/P720_2MBPS", engine.loads.last().url)
            assertEquals(200.0, engine.loads.last().startSeconds)
            assertEquals(200.seconds, backend.initializations.last().startPosition)
        }
    }

    @Test
    fun aSwitchThatReplacedAnotherAndFailsGoesBackToTheFileBeforeBoth() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            val shown = session.info.value.quality
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            backend.initialize = { options ->
                if (options.qualityPreset == TranscodeQualityPreset.P480_1_5MBPS) throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable")
                SessionBackend.streamOf(options)
            }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            session.selectQuality(TranscodeQualityPreset.P480_1_5MBPS)
            runCurrent()
            gate.complete(Unit)
            idle()
            assertEquals(listOf("https://srv/m1/v1080"), engine.loads.map { it.url }, "neither switch opened")
            with(session.info.value) {
                assertFalse(resolving)
                assertEquals(shown, quality, "the quality playing shows again")
                assertNotNull(notice, "the failure says so")
            }
            assertEquals(false, engine.pauses.last(), "the file before plays on")
        }
    }

    @Test
    fun aQualitySwitchThatFailsLeavesTheNextEpisodeAtTheQualityBefore() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            backend.episodes = listOf(first, episode("e2", 2))
            play(first)
            open(1200.0)
            at(600.0)
            idle()
            val before = backend.initializations.single().qualityPreset
            backend.initialize = { options ->
                if (options.qualityPreset == TranscodeQualityPreset.P720_2MBPS) throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable")
                SessionBackend.streamOf(options)
            }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            session.playNextEpisode()
            idle()
            assertEquals("e2", backend.initializations.last().metadata.id)
            assertEquals(before, backend.initializations.last().qualityPreset)
        }
    }

    @Test
    fun aSwitchTheServerAnswersWithAnotherStrictVersionGoesBackToTheFileBefore() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            backend.initialize = { options ->
                val stream = SessionBackend.streamOf(options)
                if (options.qualityPreset == TranscodeQualityPreset.P720_2MBPS) stream.copy(selectedMediaIndex = 0, selectedMediaSourceId = "v1080") else stream
            }
            play(movie(backend = BackendKind.JELLYFIN)) { it.copy(mediaIndex = 1, mediaSourceId = "v4k", strictMediaSelection = true) }
            open(600.0)
            at(60.0)
            val loads = engine.loads.map { it.url }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            assertEquals(loads, engine.loads.map { it.url }, "the switch opened nothing")
            with(session.info.value) {
                assertNull(failure, "the file before plays on")
                assertNotNull(notice, "the failure says so")
            }
            assertEquals(false, engine.pauses.last(), "the file before plays on")
        }
    }

    @Test
    fun aPlexVersionSwitchOfAStrictPlayOpensTheVersionTheServerChoseByIndex() = runTest {
        with(rig()) {
            backend.initialize = { SessionBackend.streamOf(it).copy(selectedMediaSourceId = null) }
            play(movie()) { it.copy(mediaIndex = 0, mediaSourceId = "v1080", strictMediaSelection = true) }
            open(600.0)
            at(60.0)
            session.selectVersion(1)
            idle()
            assertEquals(listOf("https://srv/m1/v1080", "https://srv/m1/v4k"), engine.loads.map { it.url })
            assertNull(session.info.value.failure)
        }
    }

    @Test
    fun aSwitchToASourceWithoutAFileGoesBackToTheFileBefore() = runTest {
        with(rig()) {
            backend.initialize = { options ->
                val stream = SessionBackend.streamOf(options)
                if (options.qualityPreset == TranscodeQualityPreset.P720_2MBPS) stream.copy(videoUrl = null) else stream
            }
            play(movie())
            open(600.0)
            at(60.0)
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            assertEquals(listOf("https://srv/m1/v1080"), engine.loads.map { it.url }, "the switch opened nothing")
            with(session.info.value) {
                assertNull(failure, "the file before plays on")
                assertNotNull(notice, "the failure says so")
            }
            assertEquals(false, engine.pauses.last(), "the file before plays on")
        }
    }

    @Test
    fun aNextEpisodeShowsItsTitleAtOnceAndEndsTheOldSessionBeforeItResolves() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            backend.episodes = listOf(first, episode("e2", 2))
            play(first)
            open(1200.0)
            at(600.0)
            idle()
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.playNextEpisode()
            runCurrent()
            with(session.info.value) {
                assertEquals("S1 E2 · Episode 2", subtitle, "the new episode shows before it resolves")
                assertNull(nextEpisode, "up next goes with the episode it stood for")
                assertTrue(resolving)
            }
            assertEquals("srv:e2", session.playingKey.value)
            assertEquals(true, engine.pauses.last(), "the old file pauses")
            assertEquals("stopped", backend.states.last(), "the old server session ends before the new one resolves")
            assertEquals(1, backend.initializations.size)

            gate.complete(Unit)
            idle()
            assertEquals("https://srv/e2/v1080", engine.loads.last().url)
        }
    }

    @Test
    fun aReloadPlaysOnOnlyWhenTheFileWasPlaying() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            assertEquals(false, engine.pauses.last(), "playing before, playing after")

            open(600.0)
            session.engine.setPaused(true)
            idle()
            session.selectQuality(TranscodeQualityPreset.P480_1_5MBPS)
            idle()
            assertEquals("https://srv/m1/transcode/P480_1_5MBPS", engine.loads.last().url)
            val ids = backend.initializations.map { it.sessionIdentifier to it.transcodeSessionId }.distinct()
            assertEquals(1, ids.size, "every in-place switch keeps the session's ids: $ids")
            assertTrue(ids.single().first != null && ids.single().second != null)
            assertEquals(true, engine.pauses.last(), "paused before, paused after")
        }
    }

    @Test
    fun aPauseOrPlayWhileAReloadRunsIsHowTheNewFileOpens() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            backend.episodes = listOf(first, episode("e2", 2))
            play(first)
            open(1200.0)
            at(600.0)
            idle()
            val next = CompletableDeferred<Unit>()
            backend.initializationGate = next
            session.playNextEpisode()
            runCurrent()
            session.engine.setPaused(true)
            next.complete(Unit)
            idle()
            assertEquals("https://srv/e2/v1080", engine.loads.last().url)
            assertEquals(true, engine.pauses.last(), "paused before its first frame, the next episode opens paused")

            open(1200.0)
            idle()
            val switch = CompletableDeferred<Unit>()
            backend.initializationGate = switch
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            session.engine.setPaused(false)
            switch.complete(Unit)
            idle()
            assertEquals("https://srv/e2/transcode/P720_2MBPS", engine.loads.last().url)
            assertEquals(false, engine.pauses.last(), "played while it reloaded, the paused file opens playing")
        }
    }

    @Test
    fun aPauseWhileTheFirstFileResolvesIsHowItOpens() = runTest {
        with(rig()) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            play(movie())
            session.engine.setPaused(true)
            gate.complete(Unit)
            idle()
            open(600.0)
            assertTrue(engine.state.paused)

            session.engine.setPaused(false)
            assertFalse(engine.state.paused)
        }
    }

    @Test
    fun aFilePausedAndPlayedAgainWhileItResolvesOpensPlaying() = runTest {
        with(rig()) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            play(movie())
            session.engine.setPaused(true)
            session.engine.setPaused(false)
            gate.complete(Unit)
            idle()
            open(600.0)
            assertFalse(engine.state.paused)
        }
    }

    @Test
    fun aPlayWhileAFileOpensStartsNothingWhereVideoMayNotPlay() = runTest {
        with(rig()) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            allowed = false
            play(movie())
            session.engine.setPaused(false)
            gate.complete(Unit)
            idle()
            open(600.0)
            assertTrue(engine.state.paused)
        }
    }

    @Test
    fun aPauseOrPlayWhileTheRoomStartsTheFileIsLeftToTheRoom() = runTest {
        with(rig()) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            play(movie()) { it.copy(roomStart = true) }
            session.engine.setPaused(false)
            gate.complete(Unit)
            idle()
            open(600.0)
            assertTrue(engine.state.paused, "a room's launch opens paused")

            session.roomOwnsStart = { true }
            session.engine.setPaused(false)
            runCurrent()
            val switch = CompletableDeferred<Unit>()
            backend.initializationGate = switch
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            session.engine.setPaused(false)
            switch.complete(Unit)
            idle()
            open(600.0)
            assertTrue(engine.state.paused, "so does a reload in a room")
        }
    }

    @Test
    fun `a retry in a room opens paused for the room to start`() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            session.roomOwnsStart = { true }
            engine.fail("demuxer died")
            idle()
            session.retry()
            idle()
            open(600.0)
            assertEquals(2, engine.loads.size)
            assertTrue(engine.state.paused)
        }
    }

    @Test
    fun `a stream a room started recovers playing once the viewer left the room`() = runTest {
        with(rig()) {
            play(movie()) { it.copy(roomStart = true, qualityPreset = TranscodeQualityPreset.P720_2MBPS) }
            open(600.0)
            session.roomOwnsStart = { true }
            session.engine.setPaused(false)
            idle()
            session.roomOwnsStart = { false }
            at(300.0)
            engine.report { it.copy(eof = true) }
            idle()
            assertEquals(2, engine.loads.size)
            open(600.0)
            assertFalse(engine.state.paused)
        }
    }

    @Test
    fun `a dying stream whose engine pauses before it ends plays on unless the viewer paused it`() = runTest {
        for (viewerPauses in listOf(false, true)) {
            with(rig()) {
                play(movie()) { it.copy(qualityPreset = TranscodeQualityPreset.P720_2MBPS) }
                open(600.0)
                at(300.0)
                if (viewerPauses) session.engine.setPaused(true)
                engine.report { it.copy(paused = true) }
                engine.report { it.copy(eof = true) }
                idle()
                assertEquals(2, engine.loads.size)
                open(600.0)
                assertEquals(viewerPauses, engine.state.paused)
            }
        }
    }

    @Test
    fun `a file that reaches its end while a failed switch resolved has ended`() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(599.0)
            idle()
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectVersion(1)
            runCurrent()
            engine.report { it.copy(positionSeconds = 600.0, eof = true, paused = true) }
            idle()
            assertFalse(session.info.value.ended, "the switch may still open")
            backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "busy", statusCode = 503) }
            engine.reportsPausesLater = true
            gate.complete(Unit)
            idle()
            assertTrue(session.info.value.ended)
        }
    }

    @Test
    fun `a file that fails while a switch resolves shows its error once the switch fails too`() = runTest {
        with(rig()) {
            play(movie())
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectVersion(1)
            runCurrent()
            engine.fail("Failed to open stream", kind = EngineErrorKind.OPEN)
            idle()
            backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "busy", statusCode = 503) }
            gate.complete(Unit)
            idle()
            assertIs<PlaybackFailure.Engine>(session.info.value.failure)
            assertTrue(engine.pauses.last(), "nothing plays behind the error")
        }
    }

    @Test
    fun aPauseWhileTheDisplaySwitchesForAReloadIsHowItOpens() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            val settled = CompletableDeferred<Unit>()
            session.beforeOpen = { settled.await() }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            assertEquals(1, engine.loads.size, "the display still switches")
            session.engine.setPaused(true)
            settled.complete(Unit)
            idle()
            open(600.0)
            assertEquals(2, engine.loads.size)
            assertTrue(engine.state.paused)
        }
    }

    @Test
    fun aPauseBeforeTheFirstFrameOutlastsALoadTheEngineRefuses() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            session.engine.setPaused(true)
            engine.refuse("loadfile failed")
            idle()
            assertNotNull(session.info.value.notice)
            assertTrue(engine.state.paused, "the file before stays paused")
        }
    }

    @Test
    fun aFileOpensPlayingUntilItsFirstFrameUnlessPausedOrTheRooms() = runTest {
        with(rig()) {
            val first = CompletableDeferred<Unit>()
            backend.initializationGate = first
            play(movie())
            assertTrue(session.opensPlaying(), "resolving")
            session.engine.setPaused(true)
            assertFalse(session.opensPlaying(), "paused meanwhile")
            session.engine.setPaused(false)
            first.complete(Unit)
            idle()
            assertTrue(session.opensPlaying(), "loading")
            open(600.0)
            assertFalse(session.opensPlaying(), "it plays")

            val switch = CompletableDeferred<Unit>()
            backend.initializationGate = switch
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            assertTrue(session.opensPlaying(), "a switch of a playing file")
            session.roomOwnsStart = { true }
            assertFalse(session.opensPlaying(), "the room starts it")
        }
        with(rig()) {
            play(movie())
            open(600.0)
            session.engine.setPaused(true)
            idle()
            backend.initializationGate = CompletableDeferred()
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            assertFalse(session.opensPlaying(), "a switch of a paused file")
        }
    }

    @Test
    fun aSeekWhileASwitchResolvesIsWhereTheNewFileOpens() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            session.engine.seek(200.0, exact = true)
            runCurrent()
            // A second pick replaces the switch, not the seek.
            session.selectQuality(TranscodeQualityPreset.P480_1_5MBPS)
            gate.complete(Unit)
            idle()
            assertEquals("https://srv/m1/transcode/P480_1_5MBPS", engine.loads.last().url)
            assertEquals(200.0, engine.loads.last().startSeconds)
            assertEquals(200_000, session.opened.value?.startMs)

            engine.fail("Failed to open stream", kind = EngineErrorKind.OPEN)
            idle()
            session.retry()
            idle()
            assertEquals(200.0, engine.loads.last().startSeconds, "a retry goes there too")
        }
    }

    @Test
    fun aSeekWhileTheNextItemResolvesIsNotThatItems() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            backend.episodes = listOf(first, episode("e2", 2))
            play(first)
            open(1200.0)
            at(600.0)
            idle()
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.playNextEpisode()
            runCurrent()
            session.engine.seek(700.0, exact = true)
            gate.complete(Unit)
            idle()
            assertEquals("https://srv/e2/v1080", engine.loads.last().url)
            assertEquals(0.0, engine.loads.last().startSeconds)
        }
    }

    @Test
    fun aSeekAndAPauseDuringASwitchHoldInEitherOrderWhetherItOpensOrFails() {
        for (seekFirst in listOf(true, false)) for (fails in listOf("no", "resolve", "load")) runTest {
            val case = "seek first $seekFirst, fails $fails"
            with(rig()) {
                play(movie())
                open(600.0)
                at(60.0)
                val gate = CompletableDeferred<Unit>()
                backend.initializationGate = gate
                if (fails == "resolve") backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
                session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                runCurrent()
                if (seekFirst) session.engine.seek(200.0, exact = true)
                session.engine.setPaused(true)
                if (!seekFirst) session.engine.seek(200.0, exact = true)
                runCurrent()
                gate.complete(Unit)
                idle()
                when (fails) {
                    "no" -> open(600.0)
                    "load" -> engine.refuse("loadfile failed")
                }
                idle()
                assertEquals(if (fails == "resolve") 1 else 2, engine.loads.size, case)
                assertEquals(200.0, session.engineState.value.positionSeconds, case)
                assertTrue(engine.state.paused, case)

                session.engine.setPaused(false)
                session.engine.seek(250.0, exact = true)
                idle()
                assertFalse(engine.state.paused, case)
                assertEquals(250.0, session.engineState.value.positionSeconds, "$case: later ones reach the file")
            }
        }
    }

    @Test
    fun aSwitchThatFailsKeepsTheNextEpisodeFoundMeanwhile() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            backend.episodes = listOf(first, episode("e2", 2))
            val series = CompletableDeferred<Unit>()
            backend.episodeQueueGate = series
            play(first)
            open(1200.0)
            at(600.0)
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            series.complete(Unit)
            idle()
            gate.complete(Unit)
            idle()
            assertFalse(session.info.value.resolving)
            assertEquals("Episode 2", session.info.value.nextEpisode?.title)

            backend.initialize = { SessionBackend.streamOf(it) }
            session.playNextEpisode()
            idle()
            assertEquals("https://srv/e2/v1080", engine.loads.last().url)
        }
    }

    @Test
    fun aRefusedSwitchThatFellBackToOriginalFirstShowsBothMessages() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            backend.initialize = { options -> SessionBackend.streamOf(options).copy(fallbackReason = TranscodeFallbackReason.DECISION_FAILED) }
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            val fellBack = assertNotNull(session.info.value.notice)
            engine.refuse("loadfile failed")
            idle()
            val failed = assertNotNull(session.info.value.notice)
            assertTrue(failed.serial > fellBack.serial, "a new message, not the one shown before")
        }
    }

    @Test
    fun theNextEpisodeAfterADownloadDoesntWaitForAServerThatIsGone() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val first = episode("e1", 1)
            val second = episode("e2", 2)
            backend.episodes = listOf(first, second)
            for (e in listOf(first, second)) downloads.add(FakeDownloads.Copy("srv", e.id, listOf("file:///dl/${e.id}.mkv")))
            play(first)
            open(1200.0)
            at(600.0)
            idle()
            val gone = CompletableDeferred<Unit>()
            backend.stoppedGate = gone
            session.playNextEpisode()
            idle()
            assertEquals("file:///dl/e2.mkv", engine.loads.last().url)
            gone.complete(Unit)
            idle()
            val stopped = backend.reports.last { it.kind == ReportKind.STOPPED }
            assertEquals("e1", stopped.itemId)
            assertEquals(600_000, stopped.positionMs, "the old episode's position still reaches the server")
        }
    }

    @Test
    fun aFileThatNeverShowedAPictureDoesntFailTheOneAfterIt() = runTest {
        with(rig()) {
            play(movie())
            open(600.0)
            at(60.0)
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            idle()
            session.selectQuality(TranscodeQualityPreset.P480_1_5MBPS)
            idle()
            assertEquals(3, engine.loads.size)
            open(600.0)
            elapse(OpenOutcome.DEADLINE * 2)
            assertNull(session.info.value.failure)
            assertFalse(engine.state.paused)
        }
    }

    @Test
    fun aFailedNextEpisodeKeepsTheTracksSpeedAndSettingsOfTheOnePlaying() {
        for (refused in listOf(false, true)) runTest {
            val case = if (refused) "refused by the engine" else "not resolved"
            with(rig(BackendKind.JELLYFIN)) {
                settings.set(AppSettings.followServerTrackSelections, true)
                val first = episode("e1", 1)
                backend.episodes = listOf(first, episode("e2", 2))
                engine.fileTracks = EPISODE_1_TRACKS
                play(first)
                open(1200.0)
                at(600.0)
                idle()
                session.onTrackSelected(TrackKind.AUDIO, 2)
                session.engine.setSpeed(1.5)
                idle()

                val gate = CompletableDeferred<Unit>()
                backend.initializationGate = gate
                if (!refused) backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
                session.playNextEpisode()
                runCurrent()
                settings.set(AppSettings.rewindOnResume, 7)
                settings.set(AppSettings.autoPlayNextEpisode, false)
                runCurrent()
                gate.complete(Unit)
                idle()
                if (refused) engine.refuse("loadfile failed")
                idle()
                assertEquals("srv:e1", session.playingKey.value, case)
                assertEquals(1.5, engine.state.speed, case)
                assertEquals(7, session.info.value.rewindOnResumeSeconds, case)
                assertEquals(false, session.info.value.nextEpisode?.autoplay, case)

                backend.initialize = { SessionBackend.streamOf(it) }
                session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                idle()
                assertEquals("e1", backend.initializations.last().metadata.id, case)
                assertEquals("de", backend.initializations.last().preferredAudioTrack?.language, case)
            }
        }
    }

    /** Episodes 1 to 3, the first two downloaded; the first plays at 600 s and the server holds each stopped report. */
    private fun TestScope.downloadsWithAStopHeld(rig: SessionRig): CompletableDeferred<Unit> = with(rig) {
        val episodes = listOf(episode("e1", 1), episode("e2", 2), episode("e3", 3))
        backend.episodes = episodes
        for (e in episodes.take(2)) downloads.add(FakeDownloads.Copy("srv", e.id, listOf("file:///dl/${e.id}.mkv")))
        play(episodes.first())
        open(1200.0)
        at(600.0)
        idle()
        CompletableDeferred<Unit>().also { backend.stoppedGate = it }
    }

    @Test
    fun aDownloadGoneBackToReportsAfterItsStopStillOnItsWay() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val gone = downloadsWithAStopHeld(this)
            downloads.copies.removeAll { it.itemId == "e2" }
            backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
            session.playNextEpisode()
            idle()
            assertNotNull(session.info.value.notice, "the next episode failed")
            session.engine.seek(200.0, exact = true)
            idle()
            session.close()
            idle()
            gone.complete(Unit)
            idle()
            val ends = backend.reports.filter { it.itemId == "e1" }.dropWhile { it.kind != ReportKind.STOPPED }
            assertEquals(listOf(ReportKind.STOPPED, ReportKind.STARTED, ReportKind.STOPPED), ends.map { it.kind }.filter { it != ReportKind.PROGRESS })
            assertEquals(600_000, ends.first().positionMs)
            assertEquals(200_000, ends.last().positionMs)
        }
    }

    @Test
    fun aDownloadOpenedAgainReportsAfterItsStopStillOnItsWay() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val gone = downloadsWithAStopHeld(this)
            session.playNextEpisode()
            idle()
            open(1200.0)
            idle()
            session.playPreviousEpisode()
            idle()
            assertEquals("file:///dl/e1.mkv", engine.loads.last().url, "nothing waits for the stop")
            open(1200.0)
            at(30.0)
            elapse(25.seconds)
            gone.complete(Unit)
            idle()
            val again = backend.reports.filter { it.itemId == "e1" }.dropWhile { it.kind != ReportKind.STOPPED }.map { it.kind }
            assertEquals(listOf(ReportKind.STOPPED, ReportKind.STARTED), again.take(2))
        }
    }

    @Test
    fun aClosedPlayerIsRetiredOnlyOnceEveryStopWasSent() = runTest {
        with(rig(BackendKind.JELLYFIN)) {
            val gone = downloadsWithAStopHeld(this)
            session.playNextEpisode()
            idle()
            open(1200.0)
            idle()
            backend.stoppedGate = null
            session.close()
            idle()
            val retired = backgroundScope.launch { videoSessions.awaitRetirements() }
            idle()
            assertFalse(retired.isCompleted)
            gone.complete(Unit)
            idle()
            assertTrue(retired.isCompleted)
        }
    }
}
