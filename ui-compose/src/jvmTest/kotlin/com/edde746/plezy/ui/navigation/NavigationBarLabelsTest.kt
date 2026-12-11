package com.edde746.plezy.ui.navigation

import com.edde746.plezy.strings.InterfaceLocale
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.AndroidFonts
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.interfaceLanguages
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class NavigationBarLabelsTest {
    /**
     * A phone's bar with Live TV: Explore shows only while a catalog source is connected, and Downloads goes to the
     * profile's menu beside Live TV ([com.edde746.plezy.presentation.navigation.NavigationTabs.profileMenuHeld]).
     */
    private val phone = TopLevelDestination.entries - TopLevelDestination.EXPLORE - TopLevelDestination.DOWNLOADS

    /**
     * Show Navigation Bar Labels off: the phone's bar shows its icons alone (each named for accessibility) in a 56 dp
     * bar, which gives the screen the height the labels took; on again, the labels come back.
     */
    @Test
    fun thePhonesBarHidesItsLabelsWhenTheSettingIsOff() = runComposeUiTest {
        var labels by mutableStateOf(false)
        val home = TopLevelDestination.HOME.label
        setContent {
            PlezyTheme {
                Box(Modifier.size(400.dp, 700.dp)) {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        NavigationScaffold(TopLevelDestination.entries, TopLevelDestination.HOME, onSelect = {}, showNavigation = true, barLabels = labels) {
                            Box(Modifier.fillMaxSize().testTag("screen"))
                        }
                    }
                }
            }
        }
        assertEquals(0, onAllNodesWithText(home).fetchSemanticsNodes().size, "a label shows with the setting off")
        assertEquals(1, onAllNodesWithContentDescription(home).fetchSemanticsNodes().size, "the icon alone has no name")
        // The window less the 1 dp hairline and the 56 dp bar.
        onNodeWithTag("screen").assertHeightIsEqualTo(643.dp)

        labels = true
        waitForIdle()
        assertEquals(1, onAllNodesWithText(home).fetchSemanticsNodes().size, "the label didn't come back")
        // The labelled bar is 64 dp high.
        onNodeWithTag("screen").assertHeightIsEqualTo(635.dp)
    }

    /**
     * A phone's rail (landscape) follows the setting as the bar does, and shows its labels only while every destination
     * fits with its label (72 dp each): 5 fit in 700 dp, not in 340 dp. Icons alone keep their names.
     */
    @Test
    fun aPhonesRailShowsLabelsOnlyWhenTheSettingIsOnAndTheyFit() {
        val home = TopLevelDestination.HOME.label
        for ((height, labels, shown) in listOf(Triple(700, true, true), Triple(700, false, false), Triple(340, true, false))) runComposeUiTest {
            setContent {
                PlezyTheme {
                    Box(Modifier.size(914.dp, height.dp)) {
                        AdaptiveLayout(FormFactor.HANDHELD) {
                            NavigationScaffold(TopLevelDestination.entries, TopLevelDestination.HOME, onSelect = {}, showNavigation = true, barLabels = labels) {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
            val case = "$height dp, setting ${if (labels) "on" else "off"}"
            assertEquals(if (shown) 1 else 0, onAllNodesWithText(home).fetchSemanticsNodes().size, "$case: labels shown $shown expected")
            assertEquals(if (shown) 0 else 1, onAllNodesWithContentDescription(home).fetchSemanticsNodes().size, "$case: the icon alone has no name")
        }
    }

    /**
     * In every interface language each destination's label shows whole on one line, a long one ("Einstellungen") at a
     * smaller size: in a phone's bar upright (411 dp wide) and in its rail held sideways (411 dp tall), in Android's
     * fonts ([AndroidFonts]).
     */
    @Test
    fun everyLanguagesLabelsShowWholeInAPhonesBarAndRail() {
        val cut = mutableListOf<String>()
        try {
            for (language in interfaceLanguages) {
                InterfaceLocale.show(language)
                for ((width, height) in listOf(411 to 891, 891 to 411)) runComposeUiTest {
                    setContent {
                        PlezyTheme {
                            AndroidFonts {
                                Box(Modifier.size(width.dp, height.dp)) {
                                    AdaptiveLayout(FormFactor.HANDHELD) {
                                        NavigationScaffold(phone, TopLevelDestination.HOME, onSelect = {}, showNavigation = true, barLabels = true) {
                                            Box(Modifier.fillMaxSize())
                                        }
                                    }
                                }
                            }
                        }
                    }
                    for (destination in phone) {
                        val layouts = mutableListOf<TextLayoutResult>()
                        onNode(hasText(destination.label) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
                            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                        val layout = layouts.single()
                        // A word too long for its box breaks onto a second line that one line's height clips.
                        if (layout.didOverflowHeight || layout.isLineEllipsized(0)) cut += "$language ${width}x$height dp: \"${destination.label}\" is cut"
                    }
                }
            }
        } finally {
            InterfaceLocale.show("en")
        }
        assertTrue(cut.isEmpty(), cut.joinToString("\n"))
    }

    /**
     * At the largest font scale (2) a label too long for its item even at the smallest size ("Einstellungen" in a
     * 411 dp phone's bar) ends in "…" inside its box, never cut off mid-letter.
     */
    @Test
    fun aLabelTooLongAtItsSmallestSizeEndsInAnEllipsis() {
        InterfaceLocale.show("de")
        try {
            runComposeUiTest {
                // The "…"'s advance, unrounded: a measured size's whole pixels overstate it by up to one.
                var ellipsis = 0f
                bar(fontScale = 2f) { ellipsis = it.measure("…", MaterialTheme.typography.labelMedium.copy(fontSize = NavigationLabelMin)).getLineRight(0) }
                val label = TopLevelDestination.SETTINGS.label
                val layout = layoutOf(label)
                // The semantics' layout doesn't flag the ellipsis; the letters it shows leave room for it after them, where
                // a clipped line runs to its box's edge.
                val shown = layout.getLineEnd(0, visibleEnd = true)
                val right = layout.getLineRight(0)
                assertTrue(
                    layout.lineCount == 1 && shown < label.length && right + ellipsis <= layout.size.width + 0.5f,
                    "\"$label\": ${layout.lineCount} lines, $shown letters shown, its line to $right px and a $ellipsis px \"…\" in ${layout.size.width}",
                )
            }
        } finally {
            InterfaceLocale.show("en")
        }
    }

    /**
     * The bar's labels read as one set: one size for all, the one the tightest label needs (German on a 411 dp phone:
     * full size at font scale 1 while every label fits its item at full size, below it only when one doesn't; the 10 sp
     * floor at 2), not "Start" at full size beside a shrunk "Einstellungen".
     */
    @Test
    fun theBarsLabelsShareOneSize() {
        InterfaceLocale.show("de")
        val wrong = mutableListOf<String>()
        try {
            for (fontScale in listOf(1f, 2f)) runComposeUiTest {
                // Each label's first letter at 10 sp: its size on screen is that letter's width over this, times 10.
                val reference = HashMap<String, Float>()
                // The bar's labels are Material's labelMedium at full size.
                var full = 0f
                // Each label's width at full size, for whether all of them fit their items at it.
                val atFull = HashMap<String, Int>()
                bar(fontScale) { measurer ->
                    full = MaterialTheme.typography.labelMedium.fontSize.value
                    val style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp)
                    for (destination in phone) {
                        reference[destination.label] = measurer.measure(destination.label, style).getBoundingBox(0).width
                        atFull[destination.label] = measurer.measure(destination.label, MaterialTheme.typography.labelMedium, maxLines = 1, softWrap = false).size.width
                    }
                }
                val layouts = phone.associate { it.label to layoutOf(it.label) }
                val fitAtFull = layouts.all { (label, layout) -> atFull.getValue(label) <= layout.layoutInput.constraints.maxWidth }
                val sizes = layouts.mapValues { (label, layout) -> layout.getBoundingBox(0).width / reference.getValue(label) * 10 }
                val read = sizes.entries.joinToString { (label, size) -> "\"" + label + "\" " + "%.1f".format(size) + " sp" }
                if (sizes.values.max() - sizes.values.min() > 0.3f) wrong += "at font scale $fontScale: $read"
                if (fontScale == 1f && fitAtFull && sizes.values.min() < full - 0.3f) wrong += "at font scale 1 every label fits at full size, yet they shrink: $read"
                if (fontScale == 1f && !fitAtFull && sizes.values.max() > full - 0.3f) wrong += "at font scale 1 a label too long at full size keeps it: $read"
                if (fontScale == 2f && sizes.values.any { abs(it - NavigationLabelMin.value) > 0.3f }) wrong += "at font scale 2 the labels aren't at the floor: $read"
            }
        } finally {
            InterfaceLocale.show("en")
        }
        assertTrue(wrong.isEmpty(), wrong.joinToString("\n"))
    }

    /**
     * Every destination in a 411 dp phone's bar with its labels, at [fontScale], in Android's fonts ([AndroidFonts]);
     * [measure] gets a text measurer there.
     */
    private fun ComposeUiTest.bar(fontScale: Float, measure: @Composable (TextMeasurer) -> Unit) = setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
            PlezyTheme {
                AndroidFonts {
                    measure(rememberTextMeasurer())
                    Box(Modifier.size(411.dp, 891.dp)) {
                        AdaptiveLayout(FormFactor.HANDHELD) {
                            NavigationScaffold(phone, TopLevelDestination.HOME, onSelect = {}, showNavigation = true, barLabels = true) {
                                Box(Modifier.fillMaxSize())
                            }
                        }
                    }
                }
            }
        }
    }

    private fun ComposeUiTest.layoutOf(label: String): TextLayoutResult {
        val layouts = mutableListOf<TextLayoutResult>()
        onNode(hasText(label) and SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single()
    }
}
