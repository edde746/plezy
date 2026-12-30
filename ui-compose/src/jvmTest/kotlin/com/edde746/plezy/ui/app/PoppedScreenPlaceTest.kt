package com.edde746.plezy.ui.app

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.settings.SettingsPageId
import com.edde746.plezy.ui.appSession
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * A screen popped back to a phone's tab keeps its header below the status bar until it has faded out, though the bar is
 * back at once and the tab's own screen reaches up under the status bar.
 */
@OptIn(ExperimentalTestApi::class)
class PoppedScreenPlaceTest {
    @Test
    fun aSettingsPagesHeaderStaysInPlaceAsItLeaves() = headerStays(Route.SettingsPage(SettingsPageId.GENERAL))

    @Test
    fun theProfilePickersHeaderStaysInPlaceAsItLeaves() = headerStays(Route.ProfilePicker(required = false))

    private fun headerStays(page: Route) = runComposeUiTest {
        appSession(TopLevelDestination.SETTINGS, { DpSize(411.dp, 731.dp) }, FormFactor.HANDHELD, statusBar = 40.dp) { app, placed ->
            waitUntil(timeoutMillis = 20_000) { ROW in placed && BAR in placed }
            runOnUiThread { app.navigator.navigate(page) }
            waitUntil(timeoutMillis = 10_000) { BACK in placed && ROW !in placed && BAR !in placed }
            waitForIdle()
            val place = placed.getValue(BACK)
            assertTrue(place.top >= with(density) { 40.dp.toPx() }, "the header under the status bar at rest: $place")

            mainClock.autoAdvance = false
            runOnUiThread { app.navigator.back() }
            val deadline = TimeSource.Monotonic.markNow() + 10.seconds
            var besideTheBar = 0
            while (true) {
                assertTrue(deadline.hasNotPassedNow(), "the page never left")
                mainClock.advanceTimeByFrame()
                val now = placed[BACK] ?: break
                assertEquals(place, now, "the header moved as it left")
                if (BAR in placed) besideTheBar++
            }
            assertTrue(besideTheBar > 0, "the page was gone before the bar came back")
        }
    }

    private companion object {
        const val BACK = "header.back"
        const val BAR = "nav.home"
        const val ROW = "settings.row.general"
    }
}
