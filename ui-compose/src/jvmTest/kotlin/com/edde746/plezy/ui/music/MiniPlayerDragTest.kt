package com.edde746.plezy.ui.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.music.MusicPlayback
import com.edde746.plezy.music.MusicPlaybackStatus
import com.edde746.plezy.music.MusicState
import com.edde746.plezy.presentation.music.MusicScreens
import com.edde746.plezy.presentation.navigation.PlezyNavigator
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.cast.CastFrame
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.detail.DetailFixture
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.proxy
import com.edde746.plezy.ui.navigation.NavigationScaffold
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.focusGate
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

/**
 * A swipe sideways on the mini-player on a phone's dense screen: a short one leaves the music alone, a long one stops
 * it. By keys, its track and its buttons each take focus.
 */
@OptIn(ExperimentalTestApi::class)
class MiniPlayerDragTest {
    private val music = MutableStateFlow(MusicState(status = MusicPlaybackStatus.PLAYING, currentTrack = TRACK, canGoNext = true))
    private val playback = proxy<MusicPlayback> { name, _ ->
        when (name) {
            "getState" -> music
            "getPosition" -> MutableStateFlow(Duration.ZERO)
            "getErrors" -> emptyFlow<Throwable>()
            else -> null
        }
    }
    private val store = MusicScreens(
        playback,
        PlezyNavigator(Route.Home),
        clients = { null },
        serverChanges = emptyFlow(),
        serverOnline = { true },
        tv = false,
        offline = MutableStateFlow(false),
        sleepTimerMinutes = MutableStateFlow(30),
        parentScope = CoroutineScope(Dispatchers.Unconfined),
        downloads = null,
    ).miniPlayer()

    @Test
    fun aSwipeStopsTheMusicOnlyOnceItIsLong() = runComposeUiTest {
        setContent {
            CompositionLocalProvider(LocalDensity provides Density(3f)) {
                PlezyTheme {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        Box(Modifier.requiredSize(340.dp, 80.dp).testTag("player")) { MiniPlayer(store, DetailFixture.movie(true).menu) }
                    }
                }
            }
        }
        waitForIdle()
        swipe(80.dp)
        assertTrue(store.state.value.visible)
        swipe(200.dp)
        assertFalse(store.state.value.visible)
    }

    /** By keys, Down from the far end of the screen above always lands on the track, not on Stop below it, and Right goes on to the buttons. */
    @Test
    fun theArrowsEnterOnTheTrackAndWalkTheButtons() = runComposeUiTest {
        beside()
        press(Key.DirectionDown, "music.mini")
        press(Key.DirectionRight, "music.mini.playPause")
        press(Key.DirectionRight, "music.mini.next")
        press(Key.DirectionRight, "music.mini.close")
        press(Key.DirectionUp, "above")
        press(Key.DirectionDown, "music.mini")
    }

    @Test
    fun focusOnAButtonThatIsDisabledOrGoesMovesToTheTrack() = runComposeUiTest {
        beside()
        press(Key.DirectionDown, "music.mini")
        press(Key.DirectionRight, "music.mini.playPause")
        press(Key.DirectionRight, "music.mini.next")
        music.value = music.value.copy(canGoNext = false)
        waitForIdle()
        assertEquals("music.mini", probe.focused, "Next disabled")

        press(Key.DirectionRight, "music.mini.playPause")
        music.value = music.value.copy(status = MusicPlaybackStatus.LOADING)
        waitForIdle()
        assertEquals("music.mini", probe.focused, "Play turned into the spinner")
    }

    @Test
    fun stoppingTheMusicGivesFocusBackToTheScreen() = runComposeUiTest {
        beside()
        press(Key.DirectionDown, "music.mini")
        press(Key.DirectionRight, "music.mini.playPause")
        press(Key.DirectionRight, "music.mini.next")
        press(Key.DirectionRight, "music.mini.close")
        press(Key.Enter, "above")
    }

    private val probe = FocusedProbe()

    /** The app's frame on a desktop, a button at the far end of its screen focused, the mini-player under it. */
    private fun ComposeUiTest.beside() {
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                CastFrame(FormFactor.DESKTOP) {
                    NavigationScaffold(
                        destinations = TopLevelDestination.entries,
                        selected = TopLevelDestination.HOME,
                        onSelect = {},
                        showNavigation = true,
                        bottomAccessory = { MiniPlayer(store, DetailFixture.movie(true).menu) },
                    ) {
                        val screen = remember { ScreenFocus { true } }
                        Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { true }) {
                            CompositionLocalProvider(LocalScreenFocus provides screen) {
                                PlezyButton("Above", {}, Modifier.align(Alignment.TopEnd).rememberFocus(rememberFocusMemory(), "above").layoutProbe("above"))
                            }
                        }
                    }
                }
            }
        }
        onNodeWithText("Above").requestFocus()
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key, lands: String) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
        assertEquals(lands, probe.focused, "after $key")
    }

    /** Slowly, so only the distance counts. */
    private fun ComposeUiTest.swipe(distance: Dp) {
        onNodeWithTag("player").performTouchInput {
            down(Offset(60.dp.toPx(), centerY))
            repeat(10) { moveBy(Offset(distance.toPx() / 10, 0f), delayMillis = 200) }
            advanceEventTime(500)
            up()
        }
        waitForIdle()
    }

    private companion object {
        val TRACK = MediaItem(id = "t1", backend = BackendKind.JELLYFIN, kind = MediaKind.TRACK, title = "Track", serverId = "srv")
    }
}
