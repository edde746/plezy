package com.edde746.plezy.ui.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.DirectNavigationEventInput
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LyricLine
import com.edde746.plezy.model.Lyrics
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.music.MusicPlayback
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.music.MusicState
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.components.SystemBackHandler
import com.edde746.plezy.ui.detail.DetailFixture
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.SERVER
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.musicScreens
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.proxy
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration

/** Now Playing's lyrics pane on TV under the remote: focus on it shows, also for lyrics without times. */
@OptIn(ExperimentalTestApi::class)
class LyricsFocusTest {
    private val track = MediaItem(id = "t1", backend = BackendKind.JELLYFIN, kind = MediaKind.TRACK, title = "Track 1", serverId = SERVER)

    /**
     * Focus on a pane of untimed lyrics, which highlight no line, still shows: a ring at the pane's edge. The lines stay
     * as they are: the pane neither grows nor moves them.
     */
    @Test
    fun focusOnUntimedLyricsShows() = runComposeUiTest {
        val bounds = HashMap<String, Rect>()
        page(Lyrics(synced = false, lines = (1..6).map { LyricLine("Line $it") }), LayoutProbe { name, rect -> if (rect != null) bounds[name] = rect else bounds.remove(name) })
        val toggle = onNode(hasContentDescription(T.music.lyrics) and hasClickAction())
        toggle.requestFocus()
        key(Key.Enter)
        val pane = bounds.getValue("music.np.lyricsPane")
        val focused = onRoot().captureToImage().toPixelMap()
        // Back leaves the pane for Play.
        key(Key.Escape)
        onNode(hasContentDescription(T.common.play) and hasClickAction()).assertIsFocused()
        val rest = onRoot().captureToImage().toPixelMap()
        val reach = with(density) { 12.dp.toPx() }
        var edge = 0
        var inside = 0
        for (x in (pane.left - reach).roundToInt().coerceAtLeast(0) until (pane.right + reach).roundToInt().coerceAtMost(rest.width)) {
            for (y in (pane.top - reach).roundToInt().coerceAtLeast(0) until (pane.bottom + reach).roundToInt().coerceAtMost(rest.height)) {
                if (focused[x, y] == rest[x, y]) continue
                if (x > pane.left + reach && x < pane.right - reach && y > pane.top + reach && y < pane.bottom - reach) inside++ else edge++
            }
        }
        assertTrue(edge > 200, "$edge pixels at the pane's edge changed with focus")
        assertEquals(0, inside, "pixels of the lines that changed with focus")
    }

    /** The system's Back (a remote's from Android 13) in a pane of timed lines gives focus to Play; Now Playing stays. */
    @Test
    fun systemBackLeavesTimedLyricsForPlay() = systemBackLeavesThePane(synced = true)

    /** The same for lines without times. */
    @Test
    fun systemBackLeavesUntimedLyricsForPlay() = systemBackLeavesThePane(synced = false)

    private fun systemBackLeavesThePane(synced: Boolean) = runComposeUiTest {
        val back = DirectNavigationEventInput()
        var closed = 0
        page(Lyrics(synced, (1..6).map { LyricLine("Line $it", if (synced) it * 1000L else null) }), LayoutProbe { _, _ -> }, back) { closed++ }
        onNode(hasContentDescription(T.music.lyrics) and hasClickAction()).requestFocus()
        key(Key.Enter)
        runOnIdle { back.backCompleted() }
        waitForIdle()
        assertEquals(0, closed, "Now Playing closed")
        onNode(hasContentDescription(T.common.play) and hasClickAction()).assertIsFocused()
    }

    /** Now Playing over [lyrics]; the system's Back from [back] reaches the pane, else the screen's [onScreenBack]. */
    private fun ComposeUiTest.page(lyrics: Lyrics, probe: LayoutProbe, back: DirectNavigationEventInput? = null, onScreenBack: () -> Unit = {}) {
        val playback = proxy<MusicPlayback> { name, _ ->
            when (name) {
                "getState" -> MutableStateFlow(MusicState(MusicPlaybackStatus.PAUSED, currentTrack = track, queue = listOf(track), currentIndex = 0))
                "getPosition" -> MutableStateFlow(Duration.ZERO)
                "getErrors" -> emptyFlow<Throwable>()
                "getPlayheadJumps" -> emptyFlow<Duration?>()
                "getVolumePreview" -> MutableStateFlow(100.0)
                "getQueueSessionRevision" -> 0
                "fetchLyrics" -> lyrics
                else -> null
            }
        }
        val store = musicScreens(playback = playback).nowPlaying()
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame(back) {
                    // The navigation's Back, which closes Now Playing, as the app has it under every screen.
                    SystemBackHandler(onBack = onScreenBack)
                    NowPlayingScreen(store, DetailFixture.movie(true).menu, onClose = {})
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }
}
