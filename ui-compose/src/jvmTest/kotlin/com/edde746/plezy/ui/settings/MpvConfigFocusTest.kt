package com.edde746.plezy.ui.settings

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.app.AppContent
import com.edde746.plezy.ui.appSession
import com.edde746.plezy.ui.focus.LocalKeyboardWaitsForSelect
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * mpv.conf on TV, opened with the remote from its row on Video Playback: focus is on line 1's field (the empty document
 * is one empty line), its keyboard waiting for Select; from the navigation column one Right comes back to the line; Back
 * returns to the mpv.conf row.
 */
@OptIn(ExperimentalTestApi::class)
class MpvConfigFocusTest {
    @Test
    fun openedWithTheRemoteFocusIsOnTheFirstLineAndOneRightFromTheColumnComesBack() = runComposeUiTest {
        session { app, focused ->
            runOnUiThread { app.navigator.navigate(Route.SettingsPage(SettingsPageId.VIDEO_PLAYBACK)) }
            waitUntil(timeoutMillis = 10_000) { focused()?.startsWith("settings.row.") == true }
            onNode(hasText(T.mpvConfig.title) and isFocusable()).requestFocus()
            waitForIdle()
            assertEquals(ROW, focused())
            press(Key.DirectionCenter)
            waitUntil(timeoutMillis = 10_000) { app.navigator.backStack.value.last() == Route.SettingsPage(SettingsPageId.MPV_CONFIG) }
            waitForIdle()
            assertEquals(LINE, focused(), "focus as mpv.conf opened")
            onNode(isFocused()).assert(SemanticsMatcher.expectValue(SemanticsProperties.IsEditable, false))

            // To the column straight from the line, as Left does on Android TV (a desktop's TV layout has a back button
            // between them).
            val settings = TopLevelDestination.SETTINGS.label
            onNode((hasText(settings) or hasContentDescription(settings)) and isFocusable()).requestFocus()
            waitForIdle()
            assertTrue(focused()?.startsWith("nav.") == true, "the column's Settings took no focus: ${focused()}")
            press(Key.DirectionRight)
            assertEquals(LINE, focused(), "one Right from the column")

            press(Key.Back)
            waitUntil(timeoutMillis = 10_000) { app.navigator.backStack.value.last() == Route.SettingsPage(SettingsPageId.VIDEO_PLAYBACK) }
            waitForIdle()
            assertEquals(ROW, focused(), "focus back on Video Playback")
        }
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /**
     * An app session on Settings laid out as a TV in a 1280 by 720 window, its fields' keyboards waiting for Select as an
     * Android TV's do, then [test] with the probe that has focus now.
     */
    private fun ComposeUiTest.session(test: ComposeUiTest.(AppSession, focused: () -> String?) -> Unit) = appSession(
        TopLevelDestination.SETTINGS,
        formFactor = FormFactor.TV,
        content = { CompositionLocalProvider(LocalKeyboardWaitsForSelect provides true) { AppContent(it) } },
    ) { app, placed ->
        waitUntil(timeoutMillis = 20_000) { placed.keys.any { it.startsWith("settings.row.") } }
        test(app) { placed.focused }
    }

    private companion object {
        const val ROW = "settings.row.mpv_config"
        const val LINE = "settings.mpv.line.0"
    }
}
