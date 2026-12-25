package com.edde746.plezy.ui.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.crash.StartupFailureRecord
import com.edde746.plezy.crash.StartupPhase
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The start can go on without the earlier releases' data, once confirmed, when bringing it over is what failed. */
@OptIn(ExperimentalTestApi::class)
class StartupFailureScreenTest {
    private var skips = 0

    private fun failure(phase: StartupPhase) = StartupFailureRecord.of(IllegalStateException("broken"), "3.0.0", "linux", phase)

    @Test
    fun aFailedImportIsLeftBehindOnlyOnceConfirmed() = runComposeUiTest {
        setContent { PlezyTheme { StartupFailureScreen(failure(StartupPhase.EARLIER_RELEASE_IMPORT), {}, onSkipImport = { skips++ }) } }
        onNodeWithText(T.startup.skipImport).performClick()
        onNodeWithText(T.startup.skipImportExplanation).assertExists()
        onNodeWithText(T.common.cancel).performClick()
        onNodeWithText(T.startup.skipImportExplanation).assertDoesNotExist()
        assertEquals(0, skips)

        onNodeWithText(T.startup.skipImport).performClick()
        onAllNodesWithText(T.startup.skipImport).onLast().performClick()
        assertEquals(1, skips)
    }

    @Test
    fun anyOtherFailureOffersNoStartWithoutTheData() = runComposeUiTest {
        setContent { PlezyTheme { StartupFailureScreen(failure(StartupPhase.LOCALE), {}, onSkipImport = { skips++ }) } }
        onNodeWithText(T.startup.skipImport).assertDoesNotExist()
    }
}
