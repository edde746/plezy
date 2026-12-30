package com.edde746.plezy.presentation.player

import com.edde746.plezy.format.clockTime
import com.edde746.plezy.input.InputProfile
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.playback.session.NextEpisode
import dev.edde746.mpv.engine.Chapter
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds

/**
 * A film playing with the controls hidden, the engine reporting its position and what it read several times a second:
 * nothing is built for the screen, what goes by the position goes on, and the controls come up with everything right.
 */
class HiddenControlsTest {
    private val chapters = listOf(Chapter("One", 0.0), Chapter("Two", 200.0), Chapter("Three", 400.0))

    /** A remote's player, its controls hidden, playing at [position] of 600 s. */
    private fun PlayerHarness.playsHidden(position: Double = 100.0) {
        playing(position = position, duration = 600.0)
        if (state.controlsVisible) dispatch(PlayerCommand.HideControls)
        assertFalse(state.controlsVisible)
    }

    /** The film plays [seconds] on, a report each quarter second and the read end a minute ahead. */
    private fun PlayerHarness.playsOn(seconds: Int) = repeat(seconds * 4) {
        advance(250.milliseconds)
        clock.now += 250
        engineState { it.copy(positionSeconds = it.positionSeconds + 0.25) }
        engineState { it.copy(cacheEndSeconds = it.positionSeconds + 60, cacheStartSeconds = 0.0, inputBytes = (it.inputBytes ?: 0) + 1000) }
    }

    @Test
    fun `the reports of a playing film change nothing for the screen while the controls are hidden`() = playerTest(InputProfile.TV) {
        playsHidden()
        val shown = state
        val drawn = timeline
        playsOn(20)
        assertSame(shown, state)
        assertSame(drawn, timeline)
        assertEquals(Playhead(120.0, 600.0, 1.0), store.playhead.value)
    }

    @Test
    fun `the controls come up with the position the read end the end time and the chapter of now`() = playerTest(InputProfile.TV) {
        engineState { it.copy(chapters = chapters) }
        playsHidden(position = 190.0)
        playsOn(60)
        advance(100.milliseconds)
        clock.now += 100
        // Read as the command returns: before any collector could draw.
        store.dispatch(PlayerCommand.ShowControls)
        assertTrue(state.controlsVisible)
        assertEquals("4:10", timeline.position)
        assertEquals("−5:50", timeline.remaining)
        assertEquals(250.0, timeline.positionSeconds)
        assertEquals((250.1 / 600).toFloat(), timeline.progressNow(), 0.00001f, "moving on from the last report")
        assertEquals((310.0 / 600).toFloat(), timeline.buffered)
        assertEquals(clockTime((clock.now + 350_000) / 1000, use24HourClock = true), timeline.finishClock)
        assertEquals(1, state.chapters.indexOfFirst { it.current })
        assertEquals("Three", state.nextChapterTitle)
    }

    @Test
    fun `what the engine read on changes the timeline alone`() = playerTest(InputProfile.TV) {
        playsHidden()
        dispatch(PlayerCommand.ShowControls)
        val shown = state
        val before = timeline
        engineState { it.copy(cacheEndSeconds = 300.0, inputBytes = 5000) }
        assertSame(shown, state)
        assertEquals(before.copy(buffered = 0.5f), timeline)
    }

    @Test
    fun `the chapter moves on with the controls up`() = playerTest(InputProfile.TV) {
        engineState { it.copy(chapters = chapters) }
        playsHidden(position = 198.0)
        dispatch(PlayerCommand.ShowControls)
        assertEquals(0, state.chapters.indexOfFirst { it.current })
        playsOn(3)
        assertEquals(1, state.chapters.indexOfFirst { it.current })
    }

    @Test
    fun `a timeline someone collects follows the film with the controls hidden`() = runTest {
        val player = PlayerHarness(this, PlayerConfig.defaults(InputProfile.TV, doubleClickIntervalMillis = 500))
        runCurrent()
        val positions = mutableListOf<Double>()
        with(player) {
            playsHidden()
            backgroundScope.launch { store.timeline.collect { positions += it.positionSeconds } }
            runCurrent()
            playsOn(1)
        }
        assertEquals(listOf(100.0, 100.25, 100.5, 100.75, 101.0), positions.distinct())
    }

    @Test
    fun `up next comes at the report that reaches it with the controls hidden`() = playerTest(InputProfile.TV) {
        sessionInfo { it.copy(episode = true, nextEpisode = NextEpisode("Next", "S1E3", autoplay = true, countdownSeconds = 10)) }
        playsHidden(position = 585.0)
        playsOn(4)
        assertNull(state.prompt)
        playsOn(1)
        assertEquals(PromptKind.UP_NEXT, state.prompt?.kind)
        assertFalse(state.controlsVisible)
    }

    @Test
    fun `up next held by a seek comes with the report the seek lands with`() = playerTest {
        sessionInfo { it.copy(episode = true, nextEpisode = NextEpisode("Next", "S1E3", autoplay = true, countdownSeconds = 10)) }
        playing(position = 100.0, duration = 600.0)
        engineState { it.copy(paused = true) }
        engine.echo = false
        dispatch(PlayerCommand.SeekTo(595.0))
        assertNull(state.prompt)
        position(595.0)
        assertEquals(PromptKind.UP_NEXT, state.prompt?.kind)
    }
}
