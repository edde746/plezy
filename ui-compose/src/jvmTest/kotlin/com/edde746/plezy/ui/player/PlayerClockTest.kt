package com.edde746.plezy.ui.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.edde746.plezy.format.clockTime
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.player.PlaybackMode
import com.edde746.plezy.presentation.player.PlayerUiState
import com.edde746.plezy.presentation.player.TimelineState
import com.edde746.plezy.strings.InterfaceLocale
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.LocalDesktopClock24
import com.edde746.plezy.ui.watch.testPlayerWatch
import com.edde746.plezy.ui.watch.testRoom
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

/**
 * The TV's clock in the top bar: the time of day on the device's own clock over when the video ends, turning with the
 * minute, whole however crowded the bar is.
 */
@OptIn(ExperimentalTestApi::class)
class PlayerClockTest {
    private val zone = TimeZone.getDefault()
    private val probe = PlayerProbe()

    /** 20:58:30 in Stockholm. */
    private val evening = Instant.parse("2026-12-29T19:58:30Z")
    private val ending = testTimeline.copy(endsAt = "Ends at 21:43", finishClock = "21:43")

    /** The wall clock: [start] as the test begins, moving with the test's own time and by [slept]; it counts its reads. */
    private inner class WallClock(private val test: ComposeUiTest, private val start: Instant = evening) : Clock {
        var slept = 0.hours
        var reads = 0

        override fun now(): Instant {
            reads++
            return start + test.mainClock.currentTime.milliseconds + slept
        }
    }

    @BeforeTest
    fun inStockholm() = TimeZone.setDefault(TimeZone.getTimeZone("Europe/Stockholm"))

    @AfterTest
    fun reset() {
        TimeZone.setDefault(zone)
        T.locale = "en"
    }

    @Test
    fun theTimeOfDayFollowsTheDevicesTwelveOrTwentyFourHourClockAndZone() {
        fun shows(time: String, clock24: Boolean) = runComposeUiTest {
            player(FormFactor.TV, timeline = MutableStateFlow(ending), provides = listOf(LocalWallClock provides WallClock(this), LocalDesktopClock24 provides clock24)) { testPlayerState() }
            onNodeWithText(time).assertExists()
            onNodeWithText("Ends at 21:43").assertExists()
        }
        shows("20:58", clock24 = true)
        shows("8:58\u202FPM", clock24 = false)
        TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"))
        shows("14:58", clock24 = true)
    }

    /**
     * The clock turns as the minute does and is read once a minute, not polled; with the controls down not at all. Each
     * minute is cut short by moving the wall clock on, as the test's own time passes frame by frame.
     */
    @Test
    fun theClockTurnsWithTheMinuteAndRestsWithTheControlsDown() = runComposeUiTest {
        val wall = WallClock(this, start = Instant.parse("2026-12-29T19:58:56Z"))
        var state by mutableStateOf(testPlayerState())
        mainClock.autoAdvance = false
        player(FormFactor.TV, provides = listOf(LocalWallClock provides wall, LocalDesktopClock24 provides true)) { state }
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("20:58").assertExists()

        // Three seconds before each turn the wall clock moves on 56, so the next turn is four seconds after it.
        wall.reads = 0
        for (time in listOf("20:59", "21:00")) {
            wall.slept += 56.seconds
            mainClock.advanceTimeBy(4_000)
            onNodeWithText(time).assertExists()
        }
        assertEquals(2, wall.reads, "reads over two turns")

        // The controls are down as the next minute turns.
        state = state.copy(controlsVisible = false)
        mainClock.advanceTimeBy(1_000)
        wall.reads = 0
        mainClock.advanceTimeBy(4_000)
        assertEquals(0, wall.reads, "reads with the controls down")

        state = state.copy(controlsVisible = true)
        mainClock.advanceTimeBy(1_000)
        onNodeWithText("21:01").assertExists()
    }

    /**
     * A device that slept with the controls up shows the time it is as the app comes back in view, not the time it slept
     * at, also when no frame came between the app's stop and its start.
     */
    @Test
    fun theClockIsRightAsTheAppComesBackInView() = runComposeUiTest {
        val wall = WallClock(this)
        val owner = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        }
        player(FormFactor.TV, provides = listOf(LocalWallClock provides wall, LocalDesktopClock24 provides true, LocalLifecycleOwner provides owner)) { testPlayerState() }
        onNodeWithText("20:58").assertExists()
        runOnIdle {
            owner.lifecycle.currentState = Lifecycle.State.CREATED
            wall.slept = 10.hours
            owner.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        onNodeWithText("06:58").assertExists()
    }

    /** Live has no end of its own: the time of day alone, with a rewind window too. */
    @Test
    fun liveShowsTheTimeOfDayAlone() {
        for (mode in listOf(PlaybackMode.LIVE, PlaybackMode.LIVE_WINDOW)) runComposeUiTest {
            player(FormFactor.TV, probe = probe, provides = listOf(LocalWallClock provides WallClock(this), LocalDesktopClock24 provides true)) { testPlayerState().copy(mode = mode) }
            waitForIdle()
            onNodeWithText("20:58").assertExists()
            assertTrue("player.endsAt" !in probe.bounds, "$mode: an end time")
        }
    }

    /** While a video has no end time (it opens, its length is unknown, nothing remains) the time of day keeps its place. */
    @Test
    fun theTimeOfDayStaysInPlaceWithoutAnEndTime() = runComposeUiTest {
        val timeline = MutableStateFlow(testTimeline)
        player(FormFactor.TV, probe = probe, timeline = timeline, provides = listOf(LocalWallClock provides WallClock(this), LocalDesktopClock24 provides true)) { testPlayerState() }
        waitForIdle()
        val without = probe.bounds.getValue("player.clock")
        timeline.value = ending
        waitForIdle()
        onNodeWithText("Ends at 21:43").assertExists()
        assertEquals(without, probe.bounds.getValue("player.clock"))
    }

    /**
     * In every language, on a 12-hour clock, with a long title and a reconnecting watch-together room, left to right and
     * right to left: both lines whole on one line inside the player's edge and clear of the room pill, the title with
     * what is left.
     */
    @Test
    fun aCrowdedBarShortensTheTitleNeverTheClock() {
        val crowded = testPlayerState().copy(
            title = "The Complete and Unabridged History of the World's Great Railway Journeys, Remastered",
            subtitle = "S3 · E14 · From the Shores of the Caspian Sea to the Foothills of the Hindu Kush, Part Two · 1h 52m",
            watch = testPlayerWatch(testRoom(host = true), reconnecting = true),
        )
        for (direction in LayoutDirection.entries) runComposeUiTest {
            var state by mutableStateOf(crowded)
            val timeline = MutableStateFlow(testTimeline)
            player(
                FormFactor.TV, probe = probe, timeline = timeline,
                provides = listOf(LocalWallClock provides WallClock(this), LocalDesktopClock24 provides false, LocalLayoutDirection provides direction),
            ) { state }
            for (language in InterfaceLocale.available) {
                state = crowded.copy(controlsVisible = false)
                waitForIdle()
                T.locale = language
                val end = clockTime((evening + 3.hours).epochSeconds, use24HourClock = false)
                timeline.value = testTimeline.copy(endsAt = T.videoControls.endsAt(end), finishClock = end)
                state = crowded
                waitForIdle()
                val what = "$language $direction"
                assertWhole(clockTime(evening.epochSeconds, use24HourClock = false), what)
                assertWhole(timeline.value.endsAt, what)
                val clock = union("player.clock", "player.endsAt")
                val pill = probe.bounds.getValue("player.watch")
                val title = probe.bounds.getValue("player.title")
                val edge = 48f * density.density
                val width = 960f * density.density
                if (direction == LayoutDirection.Ltr) {
                    assertEquals(width - edge, clock.right, 1f, what)
                    assertTrue(title.right < pill.left && pill.right < clock.left, "$what: title $title, room $pill, clock $clock")
                } else {
                    assertEquals(edge, clock.left, 1f, what)
                    assertTrue(title.left > pill.right && pill.left > clock.right, "$what: title $title, room $pill, clock $clock")
                }
                assertTrue(title.width > width / 4, "$what: the title has ${title.width} of $width")
            }
        }
    }

    private fun union(vararg names: String): Rect = names.map { probe.bounds.getValue(it) }.reduce { a, b ->
        Rect(minOf(a.left, b.left), minOf(a.top, b.top), maxOf(a.right, b.right), maxOf(a.bottom, b.bottom))
    }

    private fun ComposeUiTest.assertWhole(text: String, what: String) {
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(text).fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        val layout = layouts.single()
        assertEquals(1, layout.lineCount, "$what: lines of $text")
        val needs = layout.multiParagraph.intrinsics.maxIntrinsicWidth
        assertTrue(needs <= layout.size.width + 1f, "$what: $text is cut: it needs $needs and has ${layout.size.width}")
    }
}
