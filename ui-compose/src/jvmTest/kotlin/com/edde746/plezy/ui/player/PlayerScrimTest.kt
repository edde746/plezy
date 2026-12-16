package com.edde746.plezy.ui.player

import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.FormFactor
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class PlayerScrimTest {
    @Test
    fun onTvTheTopScrimStopsAtAFifthOfThePlayerWhateverTheTitle() {
        for (hdr in listOf(false, true)) {
            val column = scrimColumn(FormFactor.TV, hdr)
            val fifth = ceil(column.size * 0.2f).toInt()
            assertTrue(column.first() >= 0.7f, "hdr=$hdr: black at the top edge, ${column.first()}")
            assertTrue(column[column.size * 15 / 100] > 0f, "hdr=$hdr: still there at 15 %")
            assertEquals(0f, column[fifth + 1], "hdr=$hdr: clear past a fifth of ${column.size}")
        }
    }

    @Test
    fun onTvBothEdgesAreFourFifthsBlack() {
        val column = scrimColumn(FormFactor.TV, hdr = false)
        assertEquals(0.8f, column.first(), 2f / 255, "top edge")
        assertEquals(0.8f, column.last(), 2f / 255, "bottom edge")
    }

    @Test
    fun onTvTheBottomScrimReachesThreeTenthsUp() {
        val column = scrimColumn(FormFactor.TV, hdr = false)
        val threeTenths = ceil(column.size * 0.3f).toInt()
        assertTrue(column[column.size - column.size / 4] > 0f, "still there a quarter up")
        assertEquals(0f, column[column.size - threeTenths - 2], "clear past three tenths of ${column.size} up")
    }

    @Test
    fun onTvAnHdrPictureGetsTheScrimOfAnSdrOne() {
        val sdr = scrimColumn(FormFactor.TV, hdr = false)
        val hdr = scrimColumn(FormFactor.TV, hdr = true)
        assertEquals(sdr.size, hdr.size)
        sdr.indices.forEach { y -> assertEquals(sdr[y], hdr[y], 1f / 255, "at $y") }
    }

    @Test
    fun offTvTheTitleStillTakesTheTopScrimFurther() {
        val column = scrimColumn(FormFactor.DESKTOP, hdr = false)
        assertTrue(column[column.size / 4] > 0f, "past a fifth, under the title's reach: ${column[column.size / 4]}")
    }

    @Test
    fun offTvAnHdrPictureStillGetsADarkerScrim() {
        val sdr = scrimColumn(FormFactor.DESKTOP, hdr = false)
        val hdr = scrimColumn(FormFactor.DESKTOP, hdr = true)
        val tenth = sdr.size / 10
        assertTrue(hdr[tenth] > sdr[tenth] + 0.1f, "at a tenth: hdr ${hdr[tenth]}, sdr ${sdr[tenth]}")
    }

    private fun scrimColumn(formFactor: FormFactor, hdr: Boolean): List<Float> {
        var column = emptyList<Float>()
        runComposeUiTest {
            player(formFactor) { testPlayerState().copy(hdrPicture = hdr) }
            waitForIdle()
            val pixels = onRoot().captureToImage().toPixelMap()
            val x = pixels.width / 2
            column = (0 until pixels.height).map { pixels[x, it].alpha }
        }
        return column
    }
}
