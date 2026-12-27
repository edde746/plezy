package com.edde746.plezy.ui.music

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.music.MusicPlayback
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.music.MusicState
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.detail.DetailFixture
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.SERVER
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.musicScreens
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.proxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.time.Duration

/** Now Playing's transport on TV under the remote: a button turning off under the focus hands it to play/pause. */
@OptIn(ExperimentalTestApi::class)
class NowPlayingTransportFocusTest {
    private val tracks = (1..2).map { MediaItem(id = "t$it", backend = BackendKind.JELLYFIN, kind = MediaKind.TRACK, title = "Track $it", serverId = SERVER) }

    /** Next, focused as the last track starts and it turns off, hands focus to play/pause, not to the top's options. */
    @Test
    fun nextTurningOffAtTheLastTrackHandsFocusToPlayPause() = runComposeUiTest {
        val state = MutableStateFlow(MusicState(MusicPlaybackStatus.PAUSED, currentTrack = tracks[0], queue = tracks, currentIndex = 0, canGoNext = true))
        val playback = proxy<MusicPlayback> { name, _ ->
            when (name) {
                "getState" -> state
                "getPosition" -> MutableStateFlow(Duration.ZERO)
                "getErrors" -> emptyFlow<Throwable>()
                "getPlayheadJumps" -> emptyFlow<Duration?>()
                "getVolumePreview" -> MutableStateFlow(100.0)
                "getQueueSessionRevision" -> 0
                else -> null
            }
        }
        val store = musicScreens(playback = playback).nowPlaying()
        setContent { TvFrame { NowPlayingScreen(store, DetailFixture.movie(true).menu, onClose = {}) } }
        waitForIdle()
        onNode(hasContentDescription(T.music.nextTrack) and hasClickAction()).requestFocus().assertIsFocused()
        state.value = state.value.copy(currentTrack = tracks[1], currentIndex = 1, canGoNext = false)
        waitForIdle()
        onNode(hasContentDescription(T.common.play) and hasClickAction()).assertIsFocused()
    }
}
