package com.edde746.plezy.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.PlayerCommand
import com.edde746.plezy.input.TouchPhase
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.player.ScreenLockState
import com.edde746.plezy.presentation.player.UnlockButton
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The fingers on the video on a phone, the controls down, go to the store as they are (the store tells the gestures
 * apart): each finger's down, moves and lift, where it is over the player's size; a mouse's click stays a click.
 */
@OptIn(ExperimentalTestApi::class)
class PlayerTouchTest {
    private fun touches(gesture: TouchInjectionScope.() -> Unit): List<InputEvent> {
        val events = mutableListOf<InputEvent>()
        runComposeUiTest {
            player(FormFactor.HANDHELD, onInput = { events += it; true }) {
                testPlayerState().copy(controlsVisible = false)
            }
            onRoot().performTouchInput(gesture)
            waitForIdle()
        }
        return events
    }

    @Test
    fun aTapIsAFingerDownAndUpWhereItIs() {
        val events = touches { click(Offset(width * 0.8f, height * 0.5f)) }.filterIsInstance<InputEvent.Touch>()
        assertEquals(listOf(TouchPhase.DOWN, TouchPhase.UP), events.map { it.phase })
        assertEquals(1, events.map { it.pointer }.distinct().size, "one finger")
        for (touch in events) {
            assertEquals(0.8f, touch.x / touch.width, 0.01f)
            assertEquals(0.5f, touch.y / touch.height, 0.01f)
        }
    }

    @Test
    fun aDragSendsEveryMove() {
        val events = touches { swipeUp(startY = height * 0.8f, endY = height * 0.3f, durationMillis = 300) }
        val touches = events.filterIsInstance<InputEvent.Touch>()
        assertEquals(events.size, touches.size, "only touches: $events")
        assertEquals(TouchPhase.DOWN, touches.first().phase)
        assertEquals(TouchPhase.UP, touches.last().phase)
        val moves = touches.filter { it.phase == TouchPhase.MOVE }
        assertTrue(moves.size > 1, "the moves: $touches")
        assertTrue(moves.zipWithNext().all { (a, b) -> b.y <= a.y }, "up the player: $moves")
        assertEquals(0.3f, touches.last().y / touches.last().height, 0.02f)
    }

    /** A gesture the system takes (a swipe back or home) is no lift: the store drops it rather than act on it. */
    @Test
    fun aGestureTheSystemTakesCancelsItsFinger() {
        val events = touches {
            down(Offset(width * 0.5f, height * 0.5f))
            cancel()
        }.filterIsInstance<InputEvent.Touch>()
        assertEquals(listOf(TouchPhase.DOWN, TouchPhase.CANCEL), events.map { it.phase })
    }

    /** On the locked screen a mouse's or a pen's click is a tap, which brings the unlock button back; one on the button is the button's. */
    @Test
    fun aMouseClickOnTheLockedScreenIsAClickButOnItsButton() = runComposeUiTest {
        val events = mutableListOf<InputEvent>()
        val probe = PlayerProbe()
        player(FormFactor.HANDHELD, probe = probe, onInput = { events += it; true }) {
            testPlayerState().copy(controlsVisible = false, screenLock = ScreenLockState(UnlockButton("Hold to unlock", holding = false)))
        }
        waitForIdle()
        onRoot().performMouseInput { click(probe.bounds.getValue("player.unlock").center) }
        waitForIdle()
        assertEquals(emptyList(), events.filterIsInstance<InputEvent.Click>())
        onRoot().performMouseInput { click(Offset(width * 0.8f, height * 0.5f)) }
        waitForIdle()
        assertEquals(1, events.filterIsInstance<InputEvent.Click>().size)
    }

    @Test
    fun twoFingersAreTwoPointers() {
        val events = touches {
            down(0, Offset(width * 0.4f, height * 0.5f))
            down(1, Offset(width * 0.6f, height * 0.5f))
            up(0)
            up(1)
        }.filterIsInstance<InputEvent.Touch>()
        assertEquals(listOf(TouchPhase.DOWN, TouchPhase.DOWN, TouchPhase.UP, TouchPhase.UP), events.map { it.phase })
        assertEquals(2, events.map { it.pointer }.distinct().size)
    }

    @Test
    fun aMouseClickIsAClick() {
        val events = mutableListOf<InputEvent>()
        runComposeUiTest {
            player(FormFactor.HANDHELD, onInput = { events += it; true }) {
                testPlayerState().copy(controlsVisible = false)
            }
            onRoot().performMouseInput { click(Offset(width * 0.8f, height * 0.5f)) }
            waitForIdle()
        }
        assertEquals(listOf(0.8f), events.filterIsInstance<InputEvent.Click>().map { it.x })
        assertEquals(emptyList(), events.filterIsInstance<InputEvent.Touch>())
    }

    /**
     * A finger on Play/Pause holds the controls (`PointerDown`) from the moment it goes down, so their timer can't take
     * the button away under it, and lets them go as it lifts, the tap pausing.
     */
    @Test
    fun aFingerOnAControlHoldsTheControlsUntilItLiftsAndTheTapActs() {
        val events = mutableListOf<InputEvent>()
        val commands = mutableListOf<PlayerCommand>()
        val presses = { events.filter { it is InputEvent.PointerDown || it is InputEvent.PointerUp }.map { it::class } }
        runComposeUiTest {
            val probe = PlayerProbe()
            player(FormFactor.HANDHELD, probe = probe, onCommand = { commands += it }, onInput = { events += it; false }) {
                testPlayerState()
            }
            waitForIdle()
            val button = probe.bounds.getValue("player.playPause").center
            onRoot().performTouchInput { down(button) }
            waitForIdle()
            assertEquals(listOf(InputEvent.PointerDown::class), presses(), "held as the finger goes down")
            assertEquals(emptyList(), commands, "nothing acts before the finger lifts")
            onRoot().performTouchInput { up() }
            waitForIdle()
        }
        assertEquals(listOf(InputEvent.PointerDown::class, InputEvent.PointerUp::class), presses(), "let go as it lifts")
        assertEquals(listOf<PlayerCommand>(PlayerCommand.TogglePause), commands)
    }

    /** A press the system takes away (a back swipe from the edge) lets the controls go too, and does nothing. */
    @Test
    fun aFingerTakenAwayFromAControlLetsTheControlsGo() {
        val events = mutableListOf<InputEvent>()
        val commands = mutableListOf<PlayerCommand>()
        runComposeUiTest {
            val probe = PlayerProbe()
            player(FormFactor.HANDHELD, probe = probe, onCommand = { commands += it }, onInput = { events += it; false }) {
                testPlayerState()
            }
            waitForIdle()
            val button = probe.bounds.getValue("player.playPause").center
            onRoot().performTouchInput { down(button) }
            waitForIdle()
            onRoot().performTouchInput { cancel() }
            waitForIdle()
        }
        val presses = events.filter { it is InputEvent.PointerDown || it is InputEvent.PointerUp }.map { it::class }
        assertEquals(listOf(InputEvent.PointerDown::class, InputEvent.PointerUp::class), presses)
        assertEquals(emptyList(), commands)
    }
}
