package com.edde746.plezy.ui.books

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.components.HeaderAction
import com.edde746.plezy.ui.components.ScreenHeader
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.settings.PlezySlider
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class BookReaderFocusTest {
    @Test
    fun remoteCanReachBothOverlaysAndReturnToThePage() = runComposeUiTest {
        val focus = ReaderFocus()
        setContent {
            TvFrame {
                Box(Modifier.fillMaxSize()) {
                    Box(focus.pager(controls = true, multiplePages = true).fillMaxSize().testTag("page").focusable())
                    ScreenHeader("Book", focus.header) {
                        HeaderAction(PlezyIcons.Apps, "Pages", {}, "pages", focus.pages)
                        HeaderAction(PlezyIcons.Tune, "Settings", {}, "settings")
                    }
                    Row(focus.footer.align(Alignment.BottomCenter)) {
                        PlezySlider(0f, {}, 0f..3f, 0, "Progress", focus.progress)
                    }
                }
            }
        }
        fun press(key: Key) {
            onRoot().performKeyInput { pressKey(key) }
            waitForIdle()
        }
        runOnIdle { focus.page.requestFocus() }
        press(Key.DirectionUp)
        onNodeWithContentDescription("Pages").assertIsFocused()
        press(Key.DirectionRight)
        onNodeWithContentDescription("Settings").assertIsFocused()
        press(Key.DirectionDown)
        onNodeWithTag("page").assertIsFocused()
        press(Key.DirectionDown)
        onNodeWithContentDescription("Progress").assertIsFocused()
        press(Key.DirectionUp)
        onNodeWithTag("page").assertIsFocused()
    }
}
