package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.presentation.detail.TrackStatusUi
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.roundToInt
import kotlin.test.Test
import kotlin.test.assertEquals

/** The tracks line under a title's actions. */
@OptIn(ExperimentalTestApi::class)
class TrackStatusTest {
    /**
     * A line that fits shows every part whole: a long audio label isn't cut to an even share of the width while the
     * line has room, so it draws as it does with all the room in the world.
     */
    @Test
    fun aLongAudioLabelShowsWholeWhileTheLineHasRoom() = runComposeUiTest {
        val tracks = TrackStatusUi(listOf("1080p"), audio = "English", audioDetail = "AAC 2.0 - to Stereo Downmix", subtitle = "Off", subtitleDetail = null)
        val style = TextStyle(fontSize = 15.sp)
        setContent {
            PlezyTheme {
                Column {
                    TrackStatus(tracks, style, Modifier.width(500.dp))
                    TrackStatus(tracks, style, Modifier.width(900.dp))
                }
            }
        }
        val (fitting, roomy) = onAllNodes(hasContentDescription(tracks.semanticLabel)).fetchSemanticsNodes().map { it.boundsInRoot }
        val image = onRoot().captureToImage().toPixelMap()
        var differing = 0
        for (x in fitting.left.roundToInt() until fitting.right.roundToInt()) {
            for (y in 0 until fitting.height.roundToInt()) {
                if (image[x, fitting.top.roundToInt() + y] != image[x, roomy.top.roundToInt() + y]) differing++
            }
        }
        assertEquals(0, differing, "pixels of the 500 dp line that differ from the 900 dp one")
    }
}
