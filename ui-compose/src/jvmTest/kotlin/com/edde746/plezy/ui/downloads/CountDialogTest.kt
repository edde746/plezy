package com.edde746.plezy.ui.downloads

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.downloads.DownloadDialog
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility
import kotlin.test.Test
import kotlin.test.assertEquals

/** The episode count field takes the digits 0 to 9 only: full-width and Arabic-Indic digits are refused. */
@OptIn(ExperimentalTestApi::class)
class CountDialogTest {
    @Test
    fun onlyAsciiDigitsAreACount() = runComposeUiTest {
        setContent {
            PlezyTheme {
                CompositionLocalProvider(LocalFocusVisibility provides remember { FocusVisibility(initial = false) }) {
                    OverlayHostBox {
                        DownloadDialogView(DownloadDialog.Count("How many", hint = "", allowZero = false), {}, {}, {}, {})
                    }
                }
            }
        }
        val field = onNode(hasSetTextAction())
        field.performTextInput("３")
        field.performTextInput("٣")
        field.performTextInput("12")
        assertEquals("12", field.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }
}
