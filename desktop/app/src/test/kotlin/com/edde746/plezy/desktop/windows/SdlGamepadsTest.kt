package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.GamepadEvents
import com.edde746.plezy.input.GamepadButton
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SdlGamepadsTest {
    private class Recorder : GamepadEvents {
        val events = LinkedBlockingQueue<String>()

        override fun button(button: GamepadButton, down: Boolean) {
            events += "$button ${if (down) "down" else "up"}"
        }

        override fun stick(x: Float, y: Float) {
            events += "stick $x $y"
        }

        override fun disconnected() {
            events += "disconnected"
        }

        fun next(): String? = events.poll(10, TimeUnit.SECONDS)
    }

    /** Gamepads by id, each with the state it reports; [opened] counts each id's open handles. */
    private class FakeSdl : SdlApi {
        val pads = ConcurrentHashMap<Int, XInputState>()
        val opened = ConcurrentHashMap<Int, Int>()
        val updates = LinkedBlockingQueue<Unit>()

        override fun update() {
            updates += Unit
        }

        override fun gamepads() = pads.keys.sorted()

        override fun open(id: Int): Long? {
            if (!pads.containsKey(id)) return null
            opened.merge(id, 1, Int::plus)
            return id.toLong()
        }

        override fun state(pad: Long) = pads[pad.toInt()] ?: XInputState(0, 0, 0)

        override fun close(pad: Long) {
            opened.merge(pad.toInt(), -1, Int::plus)
        }
    }

    @Test
    fun theFaceButtonsGoByTheirPlaceAndTheStickIsUpPositive() {
        // SOUTH, EAST, WEST, LEFT_SHOULDER, DPAD_RIGHT; NORTH and START mean nothing to the app.
        val pressed = setOf(0, 1, 2, 3, 6, 9, 14)
        val state = sdlState(pressed::contains, x = 32767, y = -32768)
        assertEquals(XInputState(0x1000 or 0x2000 or 0x4000 or 0x0100 or 0x0008, 32767, 32767), state)
        assertEquals(XInputState(0, -32768, -32767), sdlState({ false }, x = -32768, y = 32767))
        assertEquals(XInputState(0, 0, 0), sdlState({ false }, x = 0, y = 0))
    }

    @Test
    fun aControllerIsReadFromWhatItHoldsAsItOpensUntilItGoesAway() {
        val sdl = FakeSdl()
        val recorder = Recorder()
        sdl.pads[7] = XInputState(0x1000, 0, 0)
        val pads = SdlGamepads(recorder) { sdl }
        pads.resume()
        try {
            // Opened holding A: no press. Then the D-pad's up goes down, the pad goes away.
            assertTrue(sdl.updates.poll(10, TimeUnit.SECONDS) != null && sdl.updates.poll(10, TimeUnit.SECONDS) != null)
            assertNull(recorder.events.poll())
            sdl.pads[7] = XInputState(0x1000 or 0x0001, 0, 0)
            assertEquals("DPAD_UP down", recorder.next())
            sdl.pads.remove(7)
            assertEquals("disconnected", recorder.next())
            assertEquals(0, sdl.opened[7])
        } finally {
            pads.pause()
        }
    }

    @Test
    fun pausingClosesTheControllers() {
        val sdl = FakeSdl()
        sdl.pads[1] = XInputState(0, 0, 0)
        val pads = SdlGamepads(Recorder()) { sdl }
        pads.resume()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (sdl.opened[1] != 1 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(1, sdl.opened[1])
        pads.pause()
        while (sdl.opened[1] != 0 && System.nanoTime() < deadline) Thread.sleep(5)
        assertEquals(0, sdl.opened[1])
    }
}
