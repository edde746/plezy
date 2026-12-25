package com.edde746.plezy.ui.cast

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigationevent.DirectNavigationEventInput
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.cast.CastPairingPrompt
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * The receiver's pairing question: the sender's name, the code and what to check; on TV Allow has focus first, so
 * Select allows, once a moment has passed; Don't Allow and Back refuse.
 */
@OptIn(ExperimentalTestApi::class)
class CastPairingPromptTest {
    private val answers = mutableListOf<String>()
    private val back = DirectNavigationEventInput()
    private val asked = CastPairingPrompt("Pixel 8", "4821", T.cast.pairing.receiverTitle(name = "Pixel 8"), T.cast.pairing.receiverMessage(name = "Pixel 8"))
    private val prompt = asked.copy(approvable = true)

    private fun answer(it: String) {
        answers += it
    }

    @Test
    fun `the prompt names the sender and shows the code with Allow focused first on TV`() = runComposeUiTest {
        setContent { CastFrame(FormFactor.TV) { CastPairingPromptDialog(prompt, onAllow = { answer("allow") }, onDeny = { answer("deny") }) } }
        onNodeWithText("Allow Pixel 8 to cast?").assertExists()
        onNodeWithText("4821").assertExists()
        onNodeWithText(T.cast.pairing.receiverMessage(name = "Pixel 8")).assertExists()
        onNodeWithText(T.cast.pairing.allow).assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(listOf("allow"), answers) }
    }

    /** Select held from before the question can be answered to after allows nothing; the next press allows. */
    @Test
    fun `Select pressed before Allow can answer and released after allows nothing`() = runComposeUiTest {
        var shown by mutableStateOf(asked)
        setContent { CastFrame(FormFactor.TV) { CastPairingPromptDialog(shown, onAllow = { answer("allow") }, onDeny = { answer("deny") }) } }
        onNodeWithText(T.cast.pairing.allow).assertIsFocused()
        onRoot().performKeyInput { keyDown(Key.Enter) }
        shown = asked.copy(approvable = true)
        waitForIdle()
        onRoot().performKeyInput { keyUp(Key.Enter) }
        runOnIdle { assertEquals(emptyList<String>(), answers) }
        onRoot().performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(listOf("allow"), answers) }
    }

    /** A click pressed before Allow can answer and released after allows nothing. */
    @Test
    fun `a click pressed before Allow can answer and released after allows nothing`() = runComposeUiTest {
        var shown by mutableStateOf(asked)
        setContent { CastFrame(FormFactor.DESKTOP) { CastPairingPromptDialog(shown, onAllow = { answer("allow") }, onDeny = { answer("deny") }) } }
        val allow = onNodeWithText(T.cast.pairing.allow)
        allow.performTouchInput { down(center) }
        shown = asked.copy(approvable = true)
        waitForIdle()
        allow.performTouchInput { up() }
        runOnIdle { assertEquals(emptyList<String>(), answers) }
        allow.performClick()
        runOnIdle { assertEquals(listOf("allow"), answers) }
    }

    /**
     * Another sender's question replacing an answerable one starts afresh: Select pressed on the first and released on
     * the second, not yet answerable, allows nothing.
     */
    @Test
    fun `a question replacing another starts afresh`() = runComposeUiTest {
        var shown by mutableStateOf(prompt)
        setContent { CastFrame(FormFactor.TV) { CastPairingPromptDialog(shown, onAllow = { answer("allow ${shown.code}") }, onDeny = { answer("deny") }) } }
        onNodeWithText(T.cast.pairing.allow).assertIsFocused()
        onRoot().performKeyInput { keyDown(Key.Enter) }
        shown = asked.copy(senderName = "iPad", code = "1234")
        waitForIdle()
        onRoot().performKeyInput { keyUp(Key.Enter) }
        runOnIdle { assertEquals(emptyList<String>(), answers) }
        shown = shown.copy(approvable = true)
        waitForIdle()
        onRoot().performKeyInput { pressKey(Key.Enter) }
        runOnIdle { assertEquals(listOf("allow 1234"), answers) }
    }

    /** A click pressed on an answerable question and released on the one that replaced it, answerable too, allows nothing. */
    @Test
    fun `a click begun on a replaced question allows nothing`() = runComposeUiTest {
        var shown by mutableStateOf(prompt)
        setContent { CastFrame(FormFactor.DESKTOP) { CastPairingPromptDialog(shown, onAllow = { answer("allow ${shown.code}") }, onDeny = { answer("deny") }) } }
        onNodeWithText(T.cast.pairing.allow).performTouchInput { down(center) }
        shown = asked.copy(senderName = "iPad", code = "1234", approvable = true)
        waitForIdle()
        onNodeWithText(T.cast.pairing.allow).performTouchInput { up() }
        runOnIdle { assertEquals(emptyList<String>(), answers) }
    }

    @Test
    fun `Dont Allow refuses`() = runComposeUiTest {
        setContent { CastFrame(FormFactor.DESKTOP) { CastPairingPromptDialog(prompt, onAllow = { answer("allow") }, onDeny = { answer("deny") }) } }
        onNodeWithText(T.cast.pairing.deny).performClick()
        runOnIdle { assertEquals(listOf("deny"), answers) }
    }

    @Test
    fun `Back refuses`() = runComposeUiTest {
        setContent { CastFrame(FormFactor.TV, back) { CastPairingPromptDialog(prompt, onAllow = { answer("allow") }, onDeny = { answer("deny") }) } }
        onNodeWithText(T.cast.pairing.allow).assertIsFocused()
        runOnIdle { back.backCompleted() }
        runOnIdle { assertEquals(listOf("deny"), answers) }
    }
}
