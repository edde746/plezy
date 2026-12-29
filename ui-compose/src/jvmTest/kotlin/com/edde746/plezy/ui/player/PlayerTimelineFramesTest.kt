package com.edde746.plezy.ui.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Density
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.format.formatTimecode
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.player.PlayheadMotion
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.floor
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.TimeSource

/**
 * With the controls up over a playing film the controls draw a frame as the times count a second on and as the played
 * part or what was read ahead grows by a pixel, seconds apart on a long film: none for the engine's reports in between,
 * several a second, nor at the display's refreshes, which on a weak TV take the CPU the video needs.
 */
class PlayerTimelineFramesTest {
    @Test
    fun theControlsDrawNoFramesWhileTheFilmMovesLessThanAPixel() {
        for (formFactor in listOf(FormFactor.TV, FormFactor.DESKTOP, FormFactor.HANDHELD)) {
            // Two hours on a bar under 1920 pixels wide: a pixel is about four seconds of the film.
            fun report(seconds: Double) = testTimeline.copy(
                position = formatTimecode(seconds), duration = "2:00:00", remaining = "−${formatTimecode(7200.0 - floor(seconds))}",
                positionLabel = "${formatTimecode(seconds)} / 2:00:00", progress = (seconds / 7200).toFloat(), buffered = ((seconds + 60) / 7200).toFloat(),
                positionSeconds = seconds, durationSeconds = 7200.0, motion = PlayheadMotion(1.0, TimeSource.Monotonic.markNow()),
            )
            val timeline = MutableStateFlow(report(3600.0))
            val scene = ImageComposeScene(1920, 1080, Density(2f)) {
                val owner = remember { backOwner() }
                CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
                    PlezyTheme {
                        Box(Modifier.fillMaxSize()) {
                            AdaptiveLayout(formFactor) {
                                OverlayHostBox {
                                    PlayerScreen(
                                        testPlayerState(), timeline, testPlayerConfig, onCommand = {}, onInput = { false }, onTimelineFocusChanged = {},
                                        onControlsHeightChanged = {},
                                    ) {}
                                }
                            }
                        }
                    }
                }
            }
            try {
                var now = 0L
                fun refresh(): Boolean {
                    val drawing = scene.hasInvalidations()
                    scene.render(now).close()
                    now += REFRESH_NANOS
                    return drawing
                }
                // The controls come in and settle.
                repeat(SETTLE_REFRESHES) { refresh() }
                // Two seconds of 60 Hz with a report every quarter second, each one a new motion.
                val frames = (0 until COUNTED_REFRESHES).count { i ->
                    if (i % REPORT_REFRESHES == 0) {
                        timeline.value = report(3600.0 + i / 60.0)
                    }
                    refresh()
                }
                // The second that passes, and a pixel of the played part and of what was read.
                assertTrue(frames <= 3, "$formFactor: the controls drew $frames frames in $COUNTED_REFRESHES refreshes")
            } finally {
                scene.close()
            }
        }
    }

    private companion object {
        const val REFRESH_NANOS = 16_666_667L
        const val SETTLE_REFRESHES = 120
        const val COUNTED_REFRESHES = 120
        const val REPORT_REFRESHES = 15
    }
}
