package com.edde746.plezy.ui.settings

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextRange
import kotlin.test.Test
import kotlin.test.assertEquals

/** A field over a store's text (mpv.conf, a theme colour's code): what is typed stays, the cursor where it types. */
@OptIn(ExperimentalTestApi::class)
class StoreTextTest {
    private val field = TextFieldState("ad")
    private var text by mutableStateOf("ad")

    private fun ComposeUiTest.show(input: InputTransformation? = null, onEdit: (String) -> Unit) = setContent {
        StoreText(field, text, onEdit)
        BasicTextField(field, Modifier.testTag("field"), inputTransformation = input)
    }

    /** The second key comes in the frame that draws the first one stored: the first coming back doesn't undo it. */
    @Test
    fun aCharacterTypedAsTheLastOneComesBackStays() = runComposeUiTest {
        var typed = false
        setContent {
            StoreText(field, text) { text = it }
            BasicTextField(field, Modifier.testTag("field"))
            val shown = text
            SideEffect {
                if (shown == "abd" && !typed) {
                    typed = true
                    field.edit { insert(2, "c") }
                }
            }
        }
        runOnIdle { field.edit { placeCursorBeforeCharAt(1) } }
        onNodeWithTag("field").performTextInput("b")
        waitForIdle()
        assertEquals("abcd", field.text.toString())
        assertEquals("abcd", text)
        assertEquals(TextRange(3), field.selection)
    }

    @Test
    fun theStoresOwnChangeReplacesTheFieldsText() = runComposeUiTest {
        show { text = it }
        runOnIdle { text = "profile=fast" }
        waitForIdle()
        assertEquals("profile=fast", field.text.toString())
    }

    @Test
    fun aLowerCaseDigitInsideAColourCodeKeepsTheCursorBehindIt() = runComposeUiTest {
        text = "#FF8800"
        field.edit { replace(0, length, "#FF8800") }
        // As the store does with the code it takes.
        show(HexInput) { text = it.uppercase().take(9) }
        runOnIdle { field.edit { placeCursorBeforeCharAt(1) } }
        onNodeWithTag("field").performTextInput("a")
        onNodeWithTag("field").performTextInput("z")
        onNodeWithTag("field").performTextInput("b")
        waitForIdle()
        assertEquals("#ABFF8800", field.text.toString())
        assertEquals(TextRange(3), field.selection)
        assertEquals("#ABFF8800", text)
    }
}
