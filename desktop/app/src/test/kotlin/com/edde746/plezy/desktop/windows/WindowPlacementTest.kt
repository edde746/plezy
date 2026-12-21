package com.edde746.plezy.desktop.windows

import com.edde746.plezy.desktop.showsFullscreen
import dev.composedcomp.WindowPlacementMode
import dev.composedcomp.WindowPlacementSnapshot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WindowPlacementTest {
    private val placement = WindowPlacement(
        flags = 0,
        showCmd = 1,
        minX = -1,
        minY = -1,
        maxX = -1,
        maxY = -1,
        normal = PlacementRect(100, 50, 1380, 770),
    )

    /** A 1920x1080 monitor at the origin with a 48 px taskbar at its top. */
    private val primary = PlacementMonitor(PlacementRect(0, 0, 1920, 1080), PlacementRect(0, 48, 1920, 1080))

    @Test
    fun `a placement is stored as the 44 bytes of WINDOWPLACEMENT and read back`() {
        val bytes = placement.encode()
        assertEquals(44, bytes.size)
        assertEquals(listOf<Byte>(44, 0, 0, 0), bytes.take(4))
        assertEquals(listOf<Byte>(100, 0, 0, 0), bytes.slice(28 until 32))
        assertEquals(placement, WindowPlacement.decode(bytes))
    }

    @Test
    fun `a value of another size restores nothing`() {
        assertNull(WindowPlacement.decode(ByteArray(40)))
        assertNull(WindowPlacement.decode(placement.encode() + 0))
    }

    @Test
    fun `a saved place without a size restores nothing`() {
        assertNull(WindowPlacement.decode(ByteArray(44)))
        assertNull(WindowPlacement.decode(placement.copy(normal = PlacementRect(100, 50, 100, 770)).encode()))
        assertNull(WindowPlacement.decode(placement.copy(normal = PlacementRect(100, 50, 1380, 40)).encode()))
    }

    @Test
    fun `a window minimized from fullscreen is still fullscreen until it leaves it`() {
        assertTrue(showsFullscreen(WindowPlacementMode.Fullscreen, WindowPlacementMode.Fullscreen))
        assertTrue(showsFullscreen(WindowPlacementMode.Minimized, WindowPlacementMode.Fullscreen))
        assertFalse(showsFullscreen(WindowPlacementMode.Minimized, WindowPlacementMode.Normal))
        assertFalse(showsFullscreen(WindowPlacementMode.Minimized, WindowPlacementMode.Maximized))
        assertFalse(showsFullscreen(WindowPlacementMode.Normal, WindowPlacementMode.Fullscreen))
        assertFalse(showsFullscreen(WindowPlacementMode.Maximized, WindowPlacementMode.Fullscreen))
    }

    @Test
    fun `maximized and minimized from maximized restore maximized`() {
        assertTrue(placement.copy(showCmd = WindowPlacement.SW_SHOWMAXIMIZED).maximized)
        assertTrue(placement.copy(showCmd = 2, flags = WindowPlacement.WPF_RESTORETOMAXIMIZED).maximized)
        assertFalse(placement.copy(showCmd = 2).maximized)
        assertFalse(placement.maximized)
    }

    @Test
    fun `a snapped window saves its rect on screen in its monitors workspace coordinates`() {
        val snapped = WindowPlacement.arranged(placement, PlacementRect(0, 48, 960, 1080), primary)

        assertEquals(PlacementRect(0, 0, 960, 1032), snapped.normal)
        assertEquals(placement.showCmd, snapped.showCmd)
    }

    @Test
    fun `the window opens at the saved restored rect and maximized when it was`() {
        assertEquals(WindowPlacementSnapshot(100, 50, 1280, 720, WindowPlacementMode.Normal), placement.snapshot())
        val minimizedFromMaximized = placement.copy(showCmd = 2, flags = WindowPlacement.WPF_RESTORETOMAXIMIZED)
        assertEquals(WindowPlacementMode.Maximized, minimizedFromMaximized.snapshot().mode)
        assertEquals(WindowPlacementMode.Normal, placement.copy(showCmd = 2).snapshot().mode)
    }
}
