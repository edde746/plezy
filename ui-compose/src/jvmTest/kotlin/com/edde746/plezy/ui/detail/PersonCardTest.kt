package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.presentation.detail.CastUi
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** A cast member to a screen reader: one element, a button that opens them where they have a page. */
@OptIn(ExperimentalTestApi::class)
class PersonCardTest {
    @Test
    fun aPersonReadsOnceAndIsAButtonOnlyWhereItOpens() = runComposeUiTest {
        var opened = 0
        setContent {
            PlezyTheme {
                Row {
                    PersonCard(CastUi("p1", "Amy Adams", "Louise", null), 100.dp, onClick = { opened++ })
                    PersonCard(CastUi(null, "Jeremy Renner", "Ian", null), 100.dp, onClick = null)
                }
            }
        }
        onNodeWithContentDescription("Amy Adams, Louise").assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
        assertEquals(1, opened)
        onNodeWithContentDescription("Jeremy Renner, Ian").assertHasNoClickAction()
            .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Role))
        onNodeWithText("Amy Adams").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.HideFromAccessibility))
    }
}
