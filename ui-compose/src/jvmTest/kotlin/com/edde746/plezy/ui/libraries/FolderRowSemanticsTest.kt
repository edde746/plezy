package com.edde746.plezy.ui.libraries

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.presentation.libraries.FolderRowUi
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A folder row in Browse by folders tells a screen reader whether it is open, and opens or closes on its actions. */
@OptIn(ExperimentalTestApi::class)
class FolderRowSemanticsTest {
    @Test
    fun aFolderReportsAndTogglesItsDisclosure() = runComposeUiTest {
        var expanded by mutableStateOf(false)
        var toggles = 0
        setContent {
            PlezyTheme {
                FolderRow(folder(expanded), playable = false, Modifier, onClick = { toggles++ }, onMenu = {}, onPlay = {})
            }
        }
        val row = onNodeWithText("Holiday 2026")
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, T.common.collapsed))
        row.performSemanticsAction(SemanticsActions.Expand)
        runOnIdle { assertEquals(1, toggles) }

        expanded = true
        row.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, T.common.expanded))
        row.performSemanticsAction(SemanticsActions.Collapse)
        runOnIdle { assertEquals(2, toggles) }
    }

    @Test
    fun anItemWithoutChildrenHasNoDisclosure() = runComposeUiTest {
        setContent {
            PlezyTheme {
                FolderRow(folder(false).copy(folder = false, expandable = false), playable = false, Modifier, onClick = {}, onMenu = {}, onPlay = {})
            }
        }
        onNodeWithText("Holiday 2026")
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.StateDescription))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
    }

    private fun folder(expanded: Boolean) = FolderRowUi(
        id = "holiday", depth = 0, title = "Holiday 2026", folder = true, expandable = true, expanded = expanded, loading = false,
        subtitle = null, metadata = null, thumb = null, placeholder = PlaceholderKind.entries.first(), wide = false, watched = false,
        blurred = false,
    )
}
