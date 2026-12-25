package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.GamepadEvents
import com.edde746.plezy.input.GamepadButton
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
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

    /**
     * Gamepads by id, each with the state it reports, changed by a test under the lock the poller reads them under;
     * each open and close as an event, the updates counted apart.
     */
    private class FakeSdl : SdlApi {
        private val pads = HashMap<Int, XInputState>()
        private val calls = LinkedBlockingQueue<String>()
        private val updates = LinkedBlockingQueue<Unit>()

        fun set(id: Int, state: XInputState?) = synchronized(this) { if (state == null) pads.remove(id) else pads[id] = state }

        /** The next open or close. */
        fun next(): String? = calls.poll(10, TimeUnit.SECONDS)

        /** Waits for [count] updates from now on. */
        fun updated(count: Int) {
            updates.clear()
            repeat(count) { assertTrue(updates.poll(10, TimeUnit.SECONDS) != null, "polled") }
        }

        override fun update() {
            updates += Unit
        }

        override fun gamepads() = pads.keys.sorted()

        override fun open(id: Int): Long? {
            if (id !in pads) return null
            calls += "open $id"
            return id.toLong()
        }

        override fun state(pad: Long) = pads.getValue(pad.toInt())

        override fun close(pad: Long) {
            calls += "close $pad"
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
    fun padsXInputReadsAreLeftToIt() {
        val ps4 = 5
        val switchPro = 7
        // A fight stick or pad in XInput mode that SDL's list names a PlayStation or Switch one.
        assertTrue(readByXInput("XInput#0", ps4))
        assertTrue(readByXInput("XInput#3", switchPro))
        // An Xbox controller over Bluetooth, which SDL may reach as a HID device.
        assertTrue(readByXInput("\\\\?\\HID#VID_045E&PID_0B13", 3))
        assertFalse(readByXInput("\\\\?\\HID#VID_054C&PID_09CC", ps4))
        assertFalse(readByXInput(null, switchPro))
    }

    @Test
    fun aControllerIsReadFromWhatItHoldsAsItOpensUntilItGoesAway() {
        val sdl = FakeSdl()
        val recorder = Recorder()
        sdl.set(7, XInputState(0x1000, 0, 0))
        val pads = SdlGamepads(recorder) { sdl }
        pads.resume()
        try {
            // Opened holding A, then read again: no press.
            assertEquals("open 7", sdl.next())
            sdl.updated(2)
            assertNull(recorder.events.poll())
            sdl.set(7, XInputState(0x1000 or 0x0001, 0, 0))
            assertEquals("DPAD_UP down", recorder.next())
            sdl.set(7, null)
            assertEquals("disconnected", recorder.next())
            assertEquals("close 7", sdl.next())
            assertNull(recorder.events.poll())
        } finally {
            pads.pause()
        }
    }

    @Test
    fun pausingClosesTheControllers() {
        val sdl = FakeSdl()
        sdl.set(1, XInputState(0, 0, 0))
        val pads = SdlGamepads(Recorder()) { sdl }
        pads.resume()
        try {
            assertEquals("open 1", sdl.next())
        } finally {
            pads.pause()
        }
        assertEquals("close 1", sdl.next())
    }
}
