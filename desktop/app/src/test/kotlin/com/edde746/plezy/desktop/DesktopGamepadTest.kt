package com.edde746.plezy.desktop

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.utf16CodePoint
import com.edde746.plezy.input.GamepadAction
import com.edde746.plezy.input.InputKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class DesktopGamepadTest {
    private fun events(action: GamepadAction) = gamepadKeyEvents(action).map { Triple(it.type, it.key, it.utf16CodePoint) }

    @Test
    fun aIsEnterDownWhileHeld() {
        assertEquals(listOf(Triple(KeyEventType.KeyDown, Key.Enter, '\n'.code)), events(GamepadAction.KeyDown(InputKey.SELECT)))
        assertEquals(listOf(Triple(KeyEventType.KeyUp, Key.Enter, '\n'.code)), events(GamepadAction.KeyUp(InputKey.SELECT)))
    }

    @Test
    fun theDirectionsAreArrowsAndXIsTheContextMenuKey() {
        val down = listOf(InputKey.UP, InputKey.DOWN, InputKey.LEFT, InputKey.RIGHT, InputKey.MENU).map { events(GamepadAction.KeyDown(it, repeat = true)).single() }
        assertEquals(listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight, Key.Menu), down.map { it.second })
        assertEquals(setOf(KeyEventType.KeyDown), down.map { it.first }.toSet())
    }

    @Test
    fun bIsComposesBackKeyNotEscape() {
        val events = events(GamepadAction.Back)
        assertEquals(listOf(KeyEventType.KeyDown, KeyEventType.KeyUp), events.map { it.first })
        assertEquals(setOf(Key.Back), events.map { it.second }.toSet())
    }

    @Test
    fun theShouldersAreComposesL1AndR1() {
        assertEquals(setOf(Key.ButtonL1), events(GamepadAction.Tab(next = false)).map { it.second }.toSet())
        assertEquals(setOf(Key.ButtonR1), events(GamepadAction.Tab(next = true)).map { it.second }.toSet())
        assertEquals(2, events(GamepadAction.Tab(next = true)).size)
    }

    @Test
    fun showingFocusIsNoKey() {
        assertEquals(emptyList(), events(GamepadAction.NonPointerInput))
    }

    @Test
    fun theSystemsArrowsEnterEscapeAndMenuKeyGoToTheDuplicateGuard() {
        assertEquals(InputKey.UP, guardedKey(Key.DirectionUp))
        assertEquals(InputKey.RIGHT, guardedKey(Key.DirectionRight))
        assertEquals(InputKey.SELECT, guardedKey(Key.Enter))
        assertEquals(InputKey.SELECT, guardedKey(Key.NumPadEnter))
        assertEquals(InputKey.ESCAPE, guardedKey(Key.Escape))
        assertEquals(InputKey.MENU, guardedKey(Key.Menu))
        assertNull(guardedKey(Key.Spacebar))
    }
}
