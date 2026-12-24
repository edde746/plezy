package com.edde746.plezy.ui.player

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyPress
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.input.Hotkeys
import com.edde746.plezy.input.InputEvent
import com.edde746.plezy.input.InputKey
import com.edde746.plezy.input.KeyModifiers
import com.edde746.plezy.input.ShortcutAction
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.settings.Hotkey
import com.edde746.plezy.settings.Hotkeys as StoredHotkeys
import kotlin.test.Test
import kotlin.test.assertEquals

/** The keys a desktop keyboard gives the player's store: on layouts where they sit on other keys, and on the keypad. */
@OptIn(ExperimentalTestApi::class, InternalComposeUiApi::class)
class PlayerKeysTest {
    /**
     * `[` typed with AltGr (AltGr 8 on a German or Nordic layout, which Windows reports as Ctrl and Alt both down) is
     * the `[` speed key with no modifier, not Ctrl+Alt+8; its release, AltGr let go first so it types nothing, lets go
     * of `[`.
     */
    @Test
    fun altGrEightIsTheLeftBracket() = runComposeUiTest {
        val keys = mutableListOf<InputEvent>()
        player(FormFactor.DESKTOP, onInput = { event ->
            if (event is InputEvent.KeyDown || event is InputEvent.KeyUp) keys += event
            true
        }) { testPlayerState() }
        onRoot().performKeyPress(KeyEvent(Key.Eight, KeyEventType.KeyDown, codePoint = '['.code, isCtrlPressed = true, isAltPressed = true))
        onRoot().performKeyPress(KeyEvent(Key.Eight, KeyEventType.KeyUp))
        runOnIdle { assertEquals(listOf(InputEvent.KeyDown(InputKey.BRACKET_LEFT), InputEvent.KeyUp(InputKey.BRACKET_LEFT)), keys) }
    }

    /**
     * A shortcut recorded on the numeric keypad by an earlier release (the keypad's own key) acts when that key is pressed
     * in the player, which reads the keypad's digits, plus and minus as the main keyboard's.
     */
    @Test
    fun aShortcutStoredForTheNumericKeypadActsOnThatKey() {
        val keypad = listOf(
            Key.NumPad0 to 0x00070062L, Key.NumPad1 to 0x00070059L, Key.NumPad2 to 0x0007005AL, Key.NumPad3 to 0x0007005BL,
            Key.NumPad4 to 0x0007005CL, Key.NumPad5 to 0x0007005DL, Key.NumPad6 to 0x0007005EL, Key.NumPad7 to 0x0007005FL,
            Key.NumPad8 to 0x00070060L, Key.NumPad9 to 0x00070061L, Key.NumPadAdd to 0x00070057L, Key.NumPadSubtract to 0x00070056L,
        )
        for ((key, usage) in keypad) {
            val hotkeys = Hotkeys.decode(StoredHotkeys.encode(mapOf(ShortcutAction.CHAPTER_NEXT.id to Hotkey(usage))))
            val pressed = KeyEvent(key, KeyEventType.KeyDown).toInputKey()!!
            assertEquals(ShortcutAction.CHAPTER_NEXT, hotkeys.actionFor(pressed, KeyModifiers.NONE), "$key")
        }
    }
}
