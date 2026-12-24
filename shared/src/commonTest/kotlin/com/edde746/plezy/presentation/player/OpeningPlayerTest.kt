package com.edde746.plezy.presentation.player

import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.TranscodeQualityPreset
import com.edde746.plezy.data.TestClock
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaPart
import com.edde746.plezy.model.MediaPartTimeline
import com.edde746.plezy.model.MediaSourceInfo
import com.edde746.plezy.playback.session.SessionBackend
import com.edde746.plezy.playback.session.SessionRig
import com.edde746.plezy.playback.session.movie
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

/**
 * A file opening under the player on a phone, with the viewer pausing, playing, seeking and leaving meanwhile, over an
 * engine that says it paused or plays only as the file opens.
 */
class OpeningPlayerTest {
    private class Player(private val scope: TestScope, inFront: Boolean = true) {
        val rig = SessionRig(scope)
        private val foreground = MutableStateFlow(inFront)
        val store = PlayerStore(
            rig.session.engine, rig.session, FakeHost(), FakePreferences(PlayerChoices(), PictureChoices()),
            PlayerConfig.defaults(InputProfile.TOUCH, doubleClickIntervalMillis = 300), scope.backgroundScope, scope.testScheduler.timeSource,
            null, false, TestClock(0), null, false,
        )
        private val lifecycle = PlayerLifecycle(
            store, rig.session, null, null, BackgroundPolicy.of(FormFactor.HANDHELD, appleTv = false, automotive = false), { false }, {},
            foreground, scope.backgroundScope, TestClock(0),
        )
        val paused get() = rig.engine.state.paused

        init {
            rig.allows = { !lifecycle.holdsPlayback }
        }

        fun act(step: String) {
            when (step) {
                "pause" -> store.dispatch(PlayerCommand.Pause)
                "play" -> store.dispatch(PlayerCommand.Play)
                "seek" -> rig.session.engine.seek(200.0, exact = true)
                "leave" -> foreground.value = false
                "back" -> foreground.value = true
            }
            scope.runCurrent()
        }
    }

    private fun <T> orders(of: List<T>): List<List<T>> =
        if (of.isEmpty()) listOf(emptyList()) else of.flatMap { first -> orders(of - first).map { listOf(first) + it } }

    @Test
    fun whatTheViewerAskedForHoldsWhetherASwitchOpensFailsOrIsRefused() {
        val awayAndBack = orders(listOf("pause", "play", "seek", "leave")).map { it.flatMap { step -> if (step == "leave") listOf("leave", "back") else listOf(step) } }
        val awayMeanwhile = orders(listOf("pause", "play", "seek")).map { it + "leave" }
        for (steps in awayAndBack + awayMeanwhile) for (outcome in listOf("opens", "resolve fails", "refused")) for (loaded in listOf(false, true)) {
            if (loaded && outcome == "resolve fails") continue
            runTest {
                val case = "$steps, $outcome, ${if (loaded) "after" else "before"} the load"
                val player = Player(this)
                with(player.rig) {
                    play(movie())
                    open(600.0)
                    at(60.0)
                    val gate = CompletableDeferred<Unit>()
                    backend.initializationGate = gate
                    if (outcome == "resolve fails") backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
                    session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                    runCurrent()
                    engine.reportsPausesLater = true
                    if (loaded) {
                        gate.complete(Unit)
                        idle()
                    }
                    steps.forEach(player::act)
                    gate.complete(Unit)
                    idle()
                    when (outcome) {
                        "opens" -> open(600.0)
                        "refused" -> engine.refuse("loadfile failed")
                    }
                    engine.reportsPausesLater = false
                    engine.reportPause()
                    idle()
                    val plays = steps.last { it == "pause" || it == "play" } == "play"
                    if (steps.last() == "leave") {
                        assertTrue(player.paused, "$case: nothing plays while away")
                        player.act("back")
                    }
                    idle()
                    assertEquals(!plays, player.paused, case)
                    if (!loaded) assertEquals(200.0, session.engineState.value.positionSeconds, case)
                    val told = trackers.events.last { "playing=" in it }.substringAfter("playing=").substringBefore(" ")
                    assertEquals(plays.toString(), told, "$case: trackers")
                }
            }
        }
    }

    @Test
    fun aVideoLeftOnceItsLoadIsSentStaysPausedBeforeTheEngineSaysItPlays() = runTest {
        val player = Player(this)
        with(player.rig) {
            play(movie())
            open(600.0)
            at(60.0)
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
            runCurrent()
            assertTrue(player.paused, "the file before is paused")
            engine.reportsPausesLater = true
            gate.complete(Unit)
            idle()
            assertEquals(2, engine.loads.size)
            player.act("leave")
            open(600.0)
            assertTrue(player.paused)
            engine.reportsPausesLater = false
            player.act("back")
            assertFalse(player.paused)
        }
    }

    @Test
    fun aVideoPausedOnceItsLoadIsSentStaysPausedOnTheWayBack() = runTest {
        val player = Player(this)
        with(player.rig) {
            play(movie())
            runCurrent()
            engine.reportsPausesLater = true
            player.act("pause")
            player.act("leave")
            open(600.0)
            player.act("back")
            engine.reportPause()
            idle()
            assertTrue(player.paused)
        }
    }

    @Test
    fun aVideoOpenedWithTheAppAwayWaitsPausedUntilItIsBack() = runTest {
        val player = Player(this, inFront = false)
        with(player.rig) {
            val gate = CompletableDeferred<Unit>()
            backend.initializationGate = gate
            play(movie())
            player.act("leave")
            gate.complete(Unit)
            idle()
            open(600.0)
            idle()
            assertTrue(player.paused)
            player.act("back")
            assertFalse(player.paused)
        }
    }

    @Test
    fun aVideoGoneBackToIsLeftBeforeTheEngineSaysItPlaysAgain() {
        for (refused in listOf(false, true)) runTest {
            val case = if (refused) "refused" else "not resolved"
            val player = Player(this)
            with(player.rig) {
                play(movie())
                open(600.0)
                at(60.0)
                val gate = CompletableDeferred<Unit>()
                backend.initializationGate = gate
                if (!refused) backend.initialize = { throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "unreachable") }
                session.selectQuality(TranscodeQualityPreset.P720_2MBPS)
                runCurrent()
                if (!refused) engine.reportsPausesLater = true
                gate.complete(Unit)
                idle()
                engine.reportsPausesLater = true
                if (refused) engine.refuse("loadfile failed")
                idle()
                if (refused) engine.report { it.copy(paused = true) }
                player.act("leave")
                engine.reportPause()
                idle()
                assertTrue(player.paused, "$case: nothing plays while away")
                engine.reportsPausesLater = false
                player.act("back")
                assertFalse(player.paused, "$case: it played before")
            }
        }
    }

    @Test
    fun aPartThatEndsAsTheAppLeavesOpensTheNextPausedAndPlaysOnceBack() = runTest {
        val player = Player(this)
        with(player.rig) {
            val parts = listOf(MediaPart(id = "p1", durationMs = 300_000), MediaPart(id = "p2", durationMs = 300_000))
            backend.initialize = { options ->
                val index = if ((options.startPosition ?: 0.seconds) >= 300.seconds) 1 else 0
                val info = MediaSourceInfo("https://srv/m1/part$index", emptyList(), emptyList(), emptyList(), partId = index, partTimeline = MediaPartTimeline.fromParts(parts, index))
                SessionBackend.streamOf(options).copy(videoUrl = info.videoUrl, mediaInfo = info)
            }
            play(movie())
            open(300.0)
            at(299.0)
            engine.reportsPausesLater = true
            player.act("leave")
            engine.report { it.copy(positionSeconds = 300.0, eof = true) }
            idle()
            assertEquals("https://srv/m1/part1", engine.loads.last().url)
            open(300.0)
            idle()
            assertTrue(player.paused)
            engine.reportsPausesLater = false
            player.act("back")
            assertFalse(player.paused)
        }
    }
}
