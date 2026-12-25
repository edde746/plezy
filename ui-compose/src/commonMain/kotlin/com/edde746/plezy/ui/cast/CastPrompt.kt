package com.edde746.plezy.ui.cast

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import com.edde746.plezy.presentation.cast.CastPairingPrompt
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.components.ButtonStyle
import com.edde746.plezy.ui.components.ModalOverlay
import com.edde746.plezy.ui.components.OverlayActions
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.PlezyColors

/**
 * The receiver's question as a sender asks to cast here: "Allow <device> to cast?" over everything (the player too; the
 * app's dialog: a card, on TV the panel docked along the right edge), the code the sender shows as well, what to check,
 * then Don't Allow and Allow, focused first. A press on Allow that begins before the question is approvable
 * ([CastPairingPrompt.approvable]) allows nothing, also when released after ([swallowsEarlyPress]). Only its buttons
 * and Back (which refuses) close it. Harness names `cast.prompt`, `cast.prompt.code`, `cast.prompt.allow`,
 * `cast.prompt.deny`.
 */
@Composable
fun CastPairingPromptDialog(prompt: CastPairingPrompt, onAllow: () -> Unit, onDeny: () -> Unit) {
    val allow = remember { FocusRequester() }
    ModalOverlay(prompt.title, onDismiss = onDeny, modifier = Modifier.layoutProbe("cast.prompt", reportsFocus = false), initialFocus = allow, dismissOnScrim = false) {
        PairingCode(prompt.code, Modifier.fillMaxWidth().layoutProbe("cast.prompt.code", reportsFocus = false))
        Text(prompt.message, style = MaterialTheme.typography.bodyMedium, color = PlezyColors.TextMuted, textAlign = TextAlign.Start)
        OverlayActions(primary = allow) {
            // Each question its own buttons: a press begun on the one it replaced ends with them.
            key(prompt.senderName, prompt.code) {
                PlezyButton(T.cast.pairing.deny, onDeny, Modifier.layoutProbe("cast.prompt.deny"))
                PlezyButton(
                    T.cast.pairing.allow,
                    onAllow,
                    Modifier.swallowsEarlyPress(prompt).focusRequester(allow).layoutProbe("cast.prompt.allow"),
                    style = ButtonStyle.PRIMARY,
                )
            }
        }
    }
}

/**
 * Swallows a press, by key or pointer, from its start through its release when it starts before [prompt] is
 * approvable: a press meant for the screen under the question, or held as it came up, never reaches Allow. Each question
 * (another sender's or code) starts afresh.
 */
@Composable
private fun Modifier.swallowsEarlyPress(prompt: CastPairingPrompt): Modifier {
    val approvable by rememberUpdatedState(prompt.approvable)
    // The key press Allow is seeing, and whether it began too early.
    val press = remember(prompt.senderName, prompt.code) { booleanArrayOf(false, false) }
    return onPreviewKeyEvent { event ->
        if (event.key !in SelectKeys) return@onPreviewKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                if (!press[0]) {
                    press[0] = true
                    press[1] = !approvable
                }
                press[1]
            }
            KeyEventType.KeyUp -> {
                // An up without its down here: the press began on the screen under the question.
                val early = !press[0] || press[1]
                press[0] = false
                press[1] = false
                early
            }
            else -> false
        }
    }.pointerInput(prompt.senderName, prompt.code) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (approvable) return@awaitEachGesture
            down.consume()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
}

/** The keys that press a focused button. */
private val SelectKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.Spacebar)
