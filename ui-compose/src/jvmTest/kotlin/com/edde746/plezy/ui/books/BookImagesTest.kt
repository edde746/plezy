package com.edde746.plezy.ui.books

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.ui.colourAt
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class BookImagesTest {
    @Test
    fun browsingThumbnailsPreservesPreparedPagesAndEvictsOldPreviews() {
        val cache = BookPageCache()
        val full = ImageBitmap(800, 1200)
        cache.put(0, 1200, full)
        val thumb = ImageBitmap(160, PREVIEW_PIXELS)
        for (page in 1..36) cache.put(page, PREVIEW_PIXELS, thumb)
        assertSame(full, cache.get(0, PREVIEW_PIXELS))
        assertSame(full, cache.get(0, 1200))
        assertNull(cache.preview(1))
        assertSame(thumb, cache.preview(36))
        assertNull(cache.get(36, 1200))
        cache.clear()
        assertNull(cache.get(0, 1200))
        assertNull(cache.preview(36))
    }

    private fun solid(colour: Color) = ImageBitmap(4, 4).also {
        Canvas(it).drawRect(Rect(0f, 0f, 4f, 4f), Paint().apply { color = colour })
    }

    @Test
    fun aMemoryHitDrawsOnTheFirstFrameWithoutStartingAnotherLoad() = runComposeUiTest {
        val red = solid(Color.Red)
        mainClock.autoAdvance = false
        setContent {
            ReaderImage(Modifier.size(40.dp), red, null, thumbnail = true, animate = true) { error("Already decoded") }
        }
        assertEquals("red", colourAt(20, 20))
    }

    @Test
    fun aJumpKeepsThePreviewUntilTheFullPageArrives() = runComposeUiTest {
        val page = CompletableDeferred<ImageBitmap>()
        val preview = solid(Color.Blue)
        setContent {
            ReaderImage(Modifier.size(40.dp), null, preview, thumbnail = false, animate = true) { page.await() }
        }
        assertEquals("blue", colourAt(20, 20))
        page.complete(solid(Color.Red))
        waitForIdle()
        assertEquals("red", colourAt(20, 20))
    }

    @Test
    fun onlyNewImagesFadeAndReducedMotionShowsThemImmediately() = runComposeUiTest {
        val page = CompletableDeferred<ImageBitmap>()
        mainClock.autoAdvance = false
        setContent {
            PlezyTheme {
                Row {
                    for (animate in listOf(true, false)) {
                        Box(Modifier.size(40.dp).background(Color.Black)) {
                            ReaderImage(Modifier.size(40.dp), null, null, thumbnail = true, animate = animate) { page.await() }
                        }
                    }
                }
            }
        }
        mainClock.advanceTimeByFrame()
        page.complete(solid(Color.Red))
        mainClock.advanceTimeBy(96)
        val pixels = onRoot().captureToImage().toPixelMap()
        val x = (20 * density.density).toInt()
        assertTrue(pixels[x, x].red in 0.05f..0.99f)
        assertEquals(1f, pixels[x * 3, x].red)
        mainClock.advanceTimeBy(180)
        assertEquals("red", colourAt(20, 20))
    }
}
