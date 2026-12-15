package com.edde746.plezy.ui.onboarding

import androidx.compose.foundation.layout.Column
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.onboarding.PlexPinFlow
import com.edde746.plezy.presentation.onboarding.PlexPinUiState
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlin.test.AfterTest
import kotlin.test.Test

/**
 * The first sign-in's buttons on a TV: focus starts on Plex, Right reaches the small Use browser button beside it and
 * Left comes back, and Down from Plex reaches Jellyfin.
 */
@OptIn(ExperimentalTestApi::class)
class WelcomeButtonsTest {
    private val scope = CoroutineScope(Job())
    private val flow = PlexPinFlow({ awaitCancellation() }, NoHost, {}, scope)

    @AfterTest
    fun stop() = scope.coroutineContext[Job]!!.cancel()

    @Test
    fun onTvRightFromPlexReachesUseBrowserAndDownReachesJellyfin() = runComposeUiTest {
        setContent { TvFrame { Column { WelcomeButtons(PlexPinUiState(ready = true), flow, tv = true, opened = null, connect = {}) } } }
        button(hasText("Plex")).assertIsFocused()
        press(Key.DirectionRight)
        button(hasContentDescription(T.auth.useBrowser)).assertIsFocused()
        press(Key.DirectionLeft)
        button(hasText("Plex")).assertIsFocused()
        press(Key.DirectionDown)
        button(hasText("Jellyfin")).assertIsFocused()
    }

    private fun ComposeUiTest.button(matcher: SemanticsMatcher) = onNode(matcher and hasClickAction())

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }
}
