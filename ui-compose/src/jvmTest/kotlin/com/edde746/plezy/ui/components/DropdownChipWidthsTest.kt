package com.edde746.plezy.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.LayoutProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class DropdownChipWidthsTest {
    @Test
    fun predictedWidthFitsTheWholeLabelAndLeadingIconAtFractionalDensity() = runComposeUiTest {
        val density = Density(2.1f)
        val labels = listOf("Filters", "Browse")
        val widths = mutableMapOf<String, Int>()
        var iconWidth = 0f
        val probe = LayoutProbe { _, bounds -> iconWidth = bounds?.width ?: 0f }
        setContent {
            TvFrame {
                CompositionLocalProvider(LocalDensity provides density, LocalLayoutProbe provides probe) {
                    Column {
                        for (label in labels) {
                            val withIcon = label == "Filters"
                            val width = dropdownChipWidths(listOf(label), icon = withIcon).single()
                            widths[label] = width
                            PlezyChip(
                                label, selected = false, onClick = {},
                                modifier = Modifier.widthIn(max = with(density) { width.toDp() }),
                                dropdown = true,
                                leadingIcon = if (withIcon) PlezyIcons.FilterAlt else null,
                                iconProbe = "filterIcon",
                            )
                        }
                    }
                }
            }
        }
        for (label in labels) {
            val chip = onNode(hasClickAction() and hasText(label)).fetchSemanticsNode()
            assertEquals(widths.getValue(label), chip.layoutInfo.width, label)
            val layouts = mutableListOf<TextLayoutResult>()
            onNodeWithText(label, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertFalse(layouts.single().isLineEllipsized(0), label)
        }
        assertTrue(iconWidth > 0f, "The leading filter icon fits at the predicted width")
    }
}
