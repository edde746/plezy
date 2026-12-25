package com.edde746.plezy.desktop

import androidx.compose.ui.input.key.Key
import com.edde746.plezy.presentation.player.MediaCommandHandler
import com.edde746.plezy.presentation.player.NowPlaying
import com.edde746.plezy.presentation.player.NowPlayingStatus
import dev.edde746.desktop.MediaCommand
import dev.edde746.desktop.MediaSession
import dev.edde746.desktop.MediaState
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * A media key the OS's controls get too (Windows' SMTC, which gets it even with the window in front) is theirs alone
 * while a playback shows: acting on it in the window as well toggled pause twice.
 */
class DesktopMediaControlsTest {
    private object Session : MediaSession {
        override fun show(state: MediaState, onCommand: (MediaCommand) -> Unit) = Unit

        override fun hide() = Unit

        override fun close() = Unit
    }

    private val playing = NowPlaying(
        title = "Alien",
        subtitle = null,
        artworkUrl = null,
        durationSeconds = 6000.0,
        positionSeconds = 10.0,
        rate = 1.0,
        status = NowPlayingStatus.PLAYING,
        canSeek = true,
        canSkipNext = false,
        canSkipPrevious = false,
        live = false,
    )
    private val handler = object : MediaCommandHandler {
        override fun perform(command: com.edde746.plezy.presentation.player.MediaCommand) = Unit
    }

    @Test
    fun theWindowLeavesMediaKeysToTheControlsWhilePlaybackShows() {
        val controls = DesktopMediaControls(Session, getsMediaKeys = true)
        assertFalse(controls.leavesKey(Key.MediaPlayPause), "no playback")
        controls.show(playing, handler)
        for (key in listOf(Key.MediaPlayPause, Key.MediaPlay, Key.MediaPause, Key.MediaStop, Key.MediaNext, Key.MediaPrevious)) {
            assertTrue(controls.leavesKey(key), "$key")
        }
        assertFalse(controls.leavesKey(Key.Spacebar))
        controls.hide()
        assertFalse(controls.leavesKey(Key.MediaPlayPause), "playback ended")
    }

    @Test
    fun whereTheControlsDontGetTheKeysTheWindowActsOnThem() {
        val controls = DesktopMediaControls(Session, getsMediaKeys = false)
        controls.show(playing, handler)
        assertFalse(controls.leavesKey(Key.MediaPlayPause))
    }
}
