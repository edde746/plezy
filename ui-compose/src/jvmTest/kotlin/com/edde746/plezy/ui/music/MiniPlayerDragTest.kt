package com.edde746.plezy.ui.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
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
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.detail.DetailFixture
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.proxy
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration

/** A swipe sideways on the mini-player on a phone's dense screen: a short one leaves the music alone, a long one stops it. */
@OptIn(ExperimentalTestApi::class)
class MiniPlayerDragTest {
    private val playback = proxy<MusicPlayback> { name, _ ->
        when (name) {
            "getState" -> MutableStateFlow(MusicState(status = MusicPlaybackStatus.PLAYING, currentTrack = TRACK))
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
