package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.GamepadEvents
import com.edde746.plezy.desktop.GamepadSource
import com.edde746.plezy.desktop.bind
import com.edde746.plezy.desktop.int
import com.edde746.plezy.log.Log
import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.MemorySegment
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout.ADDRESS
import java.lang.foreign.ValueLayout.JAVA_BOOLEAN
import java.lang.foreign.ValueLayout.JAVA_INT
import java.lang.foreign.ValueLayout.JAVA_SHORT
import java.lang.invoke.MethodHandle
import java.nio.file.Path

/** The calls of SDL's gamepad API [SdlGamepads] makes ([SdlLibrary], or a test's stand-in); one caller at a time. */
internal interface SdlApi {
    /** Reads the controllers' input, and finds those connected or gone since the last call. */
    fun update()

    /** The ids of the connected gamepads XInput doesn't read: Xbox controllers and pads SDL reads through XInput. */
    fun gamepads(): List<Int>

    /** Opens gamepad [id] and returns its handle; null when it is gone. */
    fun open(id: Int): Long?

    /** Gamepad [pad]'s buttons and left stick, as XInput reports them. */
    fun state(pad: Long): XInputState

    fun close(pad: Long)
}

/**
 * The game controllers XInput doesn't reach (PlayStation and Switch controllers, other HID gamepads), read through SDL
 * and polled about 60 times a second on a thread of their own while resumed, beside [XInputGamepads], which reads the
 * Xbox ones: each controller's change of buttons and left stick goes to [events] as XInput's does
 * ([XInputState.changesFrom]; SDL names the face buttons by their place, so the bottom one is A on every controller),
 * a controller's going away as [GamepadEvents.disconnected]. What a controller holds as it is opened or reading resumes
 * is where it starts from, not a press. Pausing stops the polling and closes the controllers. [api] is SDL3.dll's
 * ([SdlLibrary]), loaded on the first resume; while it can't be, only XInput's controllers are read.
 */
internal class SdlGamepads(private val events: GamepadEvents, private val api: () -> SdlApi?) : GamepadSource {
    @Volatile private var thread: Thread? = null

    @Synchronized
    override fun resume() {
        if (thread != null) return
        // Set before it starts: it polls only while it is the one set, and would stop at once if it looked first.
        val poller = Thread(::poll, "sdl-gamepads").apply { isDaemon = true }
        thread = poller
        poller.start()
    }

    @Synchronized
    override fun pause() {
        val running = thread ?: return
        thread = null
        running.interrupt()
    }

    private class Pad(val handle: Long, var last: XInputState)

    private fun poll() {
        val me = Thread.currentThread()
        val sdl = api() ?: return
        val open = LinkedHashMap<Int, Pad>()
        try {
            // One poller at a time: one paused can still be in a read as the next starts.
            while (thread === me) {
                synchronized(sdl) {
                    sdl.update()
                    val connected = sdl.gamepads()
                    for (id in open.keys - connected.toSet()) {
                        sdl.close(open.remove(id)!!.handle)
                        events.disconnected()
                    }
                    for (id in connected) {
                        if (id in open) continue
                        val handle = sdl.open(id) ?: continue
                        open[id] = Pad(handle, sdl.state(handle))
                    }
                    for (pad in open.values) {
                        val now = sdl.state(pad.handle)
                        if (thread !== me) return
                        now.changesFrom(pad.last, events)
                        pad.last = now
                    }
                }
                try {
                    Thread.sleep(POLL_MILLIS)
                } catch (_: InterruptedException) {
                    return
                }
            }
        } finally {
            synchronized(sdl) { for (pad in open.values) sdl.close(pad.handle) }
        }
    }

    private companion object {
        const val POLL_MILLIS = 16L
    }
}

/** An SDL gamepad's buttons ([pressed], by `SDL_GamepadButton`) and left stick (SDL's: down positive) as XInput's. */
internal fun sdlState(pressed: (Int) -> Boolean, x: Short, y: Short): XInputState {
    var buttons = 0
    for ((button, mask) in SDL_BUTTONS) if (pressed(button)) buttons = buttons or mask
    return XInputState(buttons, x, (-y).coerceAtMost(Short.MAX_VALUE.toInt()).toShort())
}

/**
 * Whether XInput reads the SDL gamepad at [path] of type [realType] (`SDL_GetRealGamepadTypeForID`): one SDL reads
 * through its XInput driver (`XInput#<slot>`, whatever type its name gives it: a PlayStation-style pad in XInput mode,
 * Steam Input's virtual pad), or an Xbox controller SDL reaches another way.
 */
internal fun readByXInput(path: String?, realType: Int): Boolean =
    path?.startsWith("XInput#") == true || realType == SDL_TYPE_XBOX360 || realType == SDL_TYPE_XBOXONE

private const val SDL_TYPE_XBOX360 = 2
private const val SDL_TYPE_XBOXONE = 3

/** `SDL_GAMEPAD_BUTTON_*` to the `XINPUT_GAMEPAD_*` button at the same place. */
private val SDL_BUTTONS = listOf(
    0 to 0x1000, // SOUTH: A
    1 to 0x2000, // EAST: B
    2 to 0x4000, // WEST: X
    9 to 0x0100, // LEFT_SHOULDER
    10 to 0x0200, // RIGHT_SHOULDER
    11 to 0x0001, // DPAD_UP
    12 to 0x0002, // DPAD_DOWN
    13 to 0x0004, // DPAD_LEFT
    14 to 0x0008, // DPAD_RIGHT
)

/**
 * SDL3.dll at [path] (the app's resources' `sdl/`), started for gamepads only ([load]). A PlayStation or Switch
 * controller stays in the report mode other apps read (no enhanced reports, which only rumble and motion need), the
 * system's timer resolution stays as it is, and GameInput is left out (its raw driver, on by default in an SDL built
 * with GameInput 3, reads Xbox devices XInput reads).
 */
internal class SdlLibrary private constructor(path: Path) : SdlApi {
    private val lookup = SymbolLookup.libraryLookup(path, Arena.global())
    private val getError = lookup.bind("SDL_GetError", FunctionDescriptor.of(ADDRESS))
    private val updateGamepads = lookup.bind("SDL_UpdateGamepads", FunctionDescriptor.ofVoid())
    private val getGamepads = lookup.bind("SDL_GetGamepads", FunctionDescriptor.of(ADDRESS, ADDRESS))
    private val getRealType = lookup.bind("SDL_GetRealGamepadTypeForID", FunctionDescriptor.of(JAVA_INT, JAVA_INT))
    private val getPath = lookup.bind("SDL_GetGamepadPathForID", FunctionDescriptor.of(ADDRESS, JAVA_INT))
    private val openGamepad = lookup.bind("SDL_OpenGamepad", FunctionDescriptor.of(ADDRESS, JAVA_INT))
    private val getButton = lookup.bind("SDL_GetGamepadButton", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, JAVA_INT))
    private val getAxis = lookup.bind("SDL_GetGamepadAxis", FunctionDescriptor.of(JAVA_SHORT, ADDRESS, JAVA_INT))
    private val closeGamepad = lookup.bind("SDL_CloseGamepad", FunctionDescriptor.ofVoid(ADDRESS))
    private val free = lookup.bind("SDL_free", FunctionDescriptor.ofVoid(ADDRESS))
    private val count: MemorySegment = Arena.global().allocate(JAVA_INT)

    init {
        Arena.ofConfined().use { a ->
            val setHint = lookup.bind("SDL_SetHint", FunctionDescriptor.of(JAVA_BOOLEAN, ADDRESS, ADDRESS))
            val hints = listOf("SDL_JOYSTICK_ENHANCED_REPORTS", "SDL_TIMER_RESOLUTION", "SDL_JOYSTICK_GAMEINPUT", "SDL_JOYSTICK_GAMEINPUT_RAW")
            for (name in hints) {
                check(setHint.bool(a.allocateFrom(name), a.allocateFrom("0"))) { "SDL_SetHint($name) failed: ${error()}" }
            }
        }
        check(lookup.bind("SDL_Init", FunctionDescriptor.of(JAVA_BOOLEAN, JAVA_INT)).bool(INIT_GAMEPAD)) { "SDL_Init failed: ${error()}" }
        // No event queue, which nothing would read: the state is read after SDL_UpdateGamepads instead.
        for (name in listOf("SDL_SetGamepadEventsEnabled", "SDL_SetJoystickEventsEnabled")) {
            lookup.bind(name, FunctionDescriptor.ofVoid(JAVA_BOOLEAN)).invokeWithArguments(false)
        }
    }

    override fun update() {
        updateGamepads.invokeWithArguments()
    }

    override fun gamepads(): List<Int> {
        val ids = getGamepads.invokeWithArguments(count) as MemorySegment
        check(ids != MemorySegment.NULL) { "SDL_GetGamepads failed: ${error()}" }
        try {
            val n = count.get(JAVA_INT, 0)
            val all = ids.reinterpret(n * JAVA_INT.byteSize())
            return (0 until n).map { all.getAtIndex(JAVA_INT, it.toLong()) }.filterNot { readByXInput(path(it), getRealType.int(it)) }
        } finally {
            free.invokeWithArguments(ids)
        }
    }

    override fun open(id: Int): Long? {
        val pad = openGamepad.invokeWithArguments(id) as MemorySegment
        if (pad == MemorySegment.NULL) {
            Log.w(TAG) { "SDL_OpenGamepad($id) failed: ${error()}" }
            return null
        }
        return pad.address()
    }

    override fun state(pad: Long): XInputState {
        val handle = MemorySegment.ofAddress(pad)
        return sdlState(
            pressed = { getButton.bool(handle, it) },
            x = getAxis.invokeWithArguments(handle, AXIS_LEFTX) as Short,
            y = getAxis.invokeWithArguments(handle, AXIS_LEFTY) as Short,
        )
    }

    override fun close(pad: Long) {
        closeGamepad.invokeWithArguments(MemorySegment.ofAddress(pad))
    }

    private fun path(id: Int): String? =
        (getPath.invokeWithArguments(id) as MemorySegment).takeIf { it != MemorySegment.NULL }?.reinterpret(Long.MAX_VALUE)?.getString(0)

    private fun error(): String = (getError.invokeWithArguments() as MemorySegment).reinterpret(Long.MAX_VALUE).getString(0)

    private fun MethodHandle.bool(vararg args: Any?): Boolean = invokeWithArguments(*args) as Boolean

    companion object {
        private const val TAG = "Gamepad"
        private const val INIT_GAMEPAD = 0x00002000
        private const val AXIS_LEFTX = 0
        private const val AXIS_LEFTY = 1

        private var loaded: Result<SdlLibrary>? = null

        /** SDL3.dll at [path], loaded and started on the first call; null, said once, when it can't be. */
        @Synchronized
        fun load(path: Path): SdlLibrary? = (loaded ?: run {
            val start = System.nanoTime()
            runCatching { SdlLibrary(path) }.also { result ->
                loaded = result
                result.onSuccess { Log.i(TAG) { "SDL started in ${(System.nanoTime() - start) / 1_000_000} ms" } }
                    .onFailure { Log.w(TAG, it) { "No SDL: only XInput's game controllers are read" } }
            }
        }).getOrNull()
    }
}
