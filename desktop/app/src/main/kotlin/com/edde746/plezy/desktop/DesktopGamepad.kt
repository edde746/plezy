package com.edde746.plezy.desktop

import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import com.edde746.plezy.input.GamepadAction
import com.edde746.plezy.input.GamepadButton
import com.edde746.plezy.input.GamepadNavigator
import com.edde746.plezy.input.InputKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch

/** A system's game controllers, read on a thread of their own between [resume] and [pause]. */
internal interface GamepadSource : AutoCloseable {
    /** Starts reading the controllers (and those connected later); nothing while already reading. */
    fun resume()

    /** Stops reading and lets go of the devices, so other apps have them; nothing while not reading. */
    fun pause()

    override fun close() = pause()
}

/** [sources] read as one. */
internal class GamepadSources(private vararg val sources: GamepadSource) : GamepadSource {
    override fun resume() = sources.forEach { it.resume() }

    override fun pause() = sources.forEach { it.pause() }
}

/** What a [GamepadSource] reads, called on its thread. */
internal interface GamepadEvents {
    fun button(button: GamepadButton, down: Boolean)

    /** The left stick, each axis from -1 to 1; [y] -1 is up. */
    fun stick(x: Float, y: Float)

    /** A controller went away. */
    fun disconnected()
}

/**
 * The desktop's game controllers moving through the app ([GamepadNavigator]): their actions become key events sent
 * into the window's Compose scene ([dev.composedcomp.DirectCompositionWindowScope.sendKeyEvent]) for the element that
 * has focus, so every key handling of the app applies. The D-pad and the stick are the arrows; A is Enter and X the
 * context-menu key, each down while held (holding A long-presses); B is Compose's Back key, which the app takes as its
 * Back (not Escape, the keyboard's, which on the desktop also leaves fullscreen); LB and RB are Compose's L1 and R1,
 * which change the visible screen's tab. A press or a stick past its dead zone shows focus ([nonPointerInput]), as a key
 * does.
 *
 * The controllers are read only while the window has focus: losing it lets go of everything held and closes the
 * devices ([GamepadSource.pause]), so another app in front has them; getting it back reads them again. The window's
 * own arrows, Enter, Escape and context-menu key ([systemKey]; Steam Input types a controller's buttons as those keys)
 * go to the navigator's duplicate guard, so a button Steam also typed acts once.
 */
internal class DesktopGamepad(private val window: AppWindow, source: (GamepadEvents) -> GamepadSource) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val navigator = GamepadNavigator(scope, now = { System.nanoTime() / 1_000_000 }, emit = ::act)
    private val nonPointer = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** A key event of this class's own is going into the scene ([act]): not the system's. The UI thread's. */
    private var sending = false

    /** Each controller input that shows focus (PlezyPlatform.nonPointerInput). */
    val nonPointerInput: Flow<Unit> = nonPointer

    // The source's events, handed to the navigator on the UI thread.
    private val source = source(object : GamepadEvents {
        override fun button(button: GamepadButton, down: Boolean) = uiThread.execute { navigator.button(button, down) }

        override fun stick(x: Float, y: Float) = uiThread.execute { navigator.stick(x, y) }

        override fun disconnected() = uiThread.execute { navigator.disconnected() }
    })

    /** Reads the controllers while the window has focus. On the UI thread, once the window shows the app. */
    fun start() {
        scope.launch {
            snapshotFlow { window.state.isFocused }.collect { focused ->
                navigator.windowFocused = focused
                if (focused) source.resume() else source.pause()
            }
        }
    }

    /** A key event of the window's own, before anything takes it (the app's root). On the UI thread. */
    fun systemKey(event: KeyEvent) {
        if (sending) return
        val down = event.type == KeyEventType.KeyDown
        if (down || event.type == KeyEventType.KeyUp) guardedKey(event.key)?.let { navigator.nativeKey(it, down) }
    }

    override fun close() {
        source.close()
        scope.cancel()
    }

    private fun act(action: GamepadAction) {
        if (action == GamepadAction.NonPointerInput) {
            nonPointer.tryEmit(Unit)
            return
        }
        val scene = window.scope
        for (event in gamepadKeyEvents(action)) {
            sending = true
            try {
                scene.sendKeyEvent(event)
            } finally {
                sending = false
            }
        }
    }
}

/**
 * The key events for [action]: an arrow, Enter (typing a line feed, as a keyboard's) or the context-menu key down or up
 * as the action is; Back, L1 or R1 (Compose's keys, which no keyboard has) pressed and released at once; nothing for
 * the others.
 */
internal fun gamepadKeyEvents(action: GamepadAction): List<KeyEvent> = when (action) {
    is GamepadAction.KeyDown -> listOfNotNull(keyEvent(KeyEventType.KeyDown, action.key))
    is GamepadAction.KeyUp -> listOfNotNull(keyEvent(KeyEventType.KeyUp, action.key))
    GamepadAction.Back -> pressAndRelease(Key.Back)
    is GamepadAction.Tab -> pressAndRelease(if (action.next) Key.ButtonR1 else Key.ButtonL1)
    GamepadAction.NonPointerInput -> emptyList()
}

// The scene's key events are made as compose-dcomp makes its own (Compose's KeyEvent factory, of this exact version).
@OptIn(InternalComposeUiApi::class)
private fun keyEvent(type: KeyEventType, key: InputKey): KeyEvent? = when (key) {
    InputKey.UP -> KeyEvent(Key.DirectionUp, type)
    InputKey.DOWN -> KeyEvent(Key.DirectionDown, type)
    InputKey.LEFT -> KeyEvent(Key.DirectionLeft, type)
    InputKey.RIGHT -> KeyEvent(Key.DirectionRight, type)
    InputKey.SELECT -> KeyEvent(Key.Enter, type, codePoint = '\n'.code)
    InputKey.MENU -> KeyEvent(Key.Menu, type)
    else -> null
}

@OptIn(InternalComposeUiApi::class)
private fun pressAndRelease(key: Key) = listOf(KeyEvent(key, KeyEventType.KeyDown), KeyEvent(key, KeyEventType.KeyUp))

/** The navigator's key for a key of the window's own that a controller's button may duplicate; null for any other. */
internal fun guardedKey(key: Key): InputKey? = when (key) {
    Key.DirectionUp -> InputKey.UP
    Key.DirectionDown -> InputKey.DOWN
    Key.DirectionLeft -> InputKey.LEFT
    Key.DirectionRight -> InputKey.RIGHT
    Key.Enter, Key.NumPadEnter -> InputKey.SELECT
    Key.Escape -> InputKey.ESCAPE
    Key.Menu -> InputKey.MENU
    else -> null
}
