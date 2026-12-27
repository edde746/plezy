package com.edde746.plezy.desktop

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.edde746.plezy.presentation.player.MediaCommand
import com.edde746.plezy.presentation.player.MediaCommandHandler
import com.edde746.plezy.presentation.player.NowPlaying
import com.edde746.plezy.presentation.player.NowPlayingStatus
import dev.edde746.desktop.MediaSession
import dev.edde746.desktop.MediaState
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import dev.edde746.desktop.MediaCommand as KitCommand

/**
 * One play/pause press that Windows hands both to the window and to its media controls acts once: whichever comes
 * first, the other within a quarter second is dropped. A press nothing in the window took leaves the controls' command
 * standing, and every other key is the window's.
 */
@OptIn(InternalComposeUiApi::class)
class DesktopMediaControlsTest {
    private var clock = 0L
    private var send: (KitCommand) -> Unit = {}
    private val performed = mutableListOf<MediaCommand>()

    private val session = object : MediaSession {
        override fun show(state: MediaState, onCommand: (KitCommand) -> Unit) {
            send = onCommand
        }

        override fun hide() = Unit

        override fun close() = Unit
    }

    private fun controls(getsMediaKeys: Boolean = true) = DesktopMediaControls(session, getsMediaKeys, now = { clock }).apply {
        show(
            NowPlaying(
                title = "Alien", subtitle = null, artworkUrl = null, durationSeconds = 6000.0, positionSeconds = 10.0, rate = 1.0,
                status = NowPlayingStatus.PLAYING, canSeek = true, canSkipNext = false, canSkipPrevious = false, live = false,
            ),
            object : MediaCommandHandler {
                override fun perform(command: MediaCommand) {
                    performed += command
                }
            },
        )
    }

    private fun press(key: Key = Key.MediaPlayPause) = KeyEvent(key, KeyEventType.KeyDown)

    private fun ms(value: Long) {
        clock += value * 1_000_000
    }

    @Test
    fun theWindowFirstDropsTheControlsCommandOfThatPress() {
        val controls = controls()
        assertFalse(controls.leavesKey(press()))
        ms(20)
        send(KitCommand.Play)
        assertEquals(emptyList(), performed)
        // The next press, the controls first this time: the window leaves its key alone.
        ms(2000)
        send(KitCommand.Pause)
        ms(5)
        assertTrue(controls.leavesKey(press()))
        assertEquals(listOf<MediaCommand>(MediaCommand.Pause), performed)
    }

    @Test
    fun aPressNothingInTheWindowTookLeavesTheControlsCommand() {
        val controls = controls()
        val event = press()
        assertFalse(controls.leavesKey(event))
        controls.unhandled(event)
        ms(20)
        send(KitCommand.Pause)
        assertEquals(listOf<MediaCommand>(MediaCommand.Pause), performed)
    }

    @Test
    fun otherKeysAndCommandsAndOtherSystemsAreLeftAsTheyAre() {
        val controls = controls()
        assertFalse(controls.leavesKey(press()))
        send(KitCommand.Next)
        send(KitCommand.Stop)
        assertEquals(listOf<MediaCommand>(MediaCommand.Next, MediaCommand.Stop), performed)
        send(KitCommand.Play)
        assertFalse(controls.leavesKey(press(Key.MediaNext)))
        assertFalse(controls.leavesKey(press(Key.MediaPrevious)))
        val linux = controls(getsMediaKeys = false)
        performed.clear()
        assertFalse(linux.leavesKey(press()))
        send(KitCommand.Pause)
        assertEquals(listOf<MediaCommand>(MediaCommand.Pause), performed)
    }
}
