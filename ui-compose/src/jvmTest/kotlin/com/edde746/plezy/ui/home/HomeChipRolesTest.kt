package com.edde746.plezy.ui.home

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.appSession
import kotlin.test.Test

/** What a screen reader hears of Home's command chips on TV: buttons, not tabs, with no selected state. */
@OptIn(ExperimentalTestApi::class)
class HomeChipRolesTest {
    @Test
    fun onTvRefreshIsAButtonWithNoSelectedState() = runComposeUiTest {
        appSession(TopLevelDestination.HOME, { DpSize(960.dp, 540.dp) }, FormFactor.TV, content = { HomeScreen(it) }) { _, placed ->
            waitUntil(timeoutMillis = 20_000) { "home.refresh" in placed }
            onNode(hasClickAction() and hasText(T.common.refresh))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
                .assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Selected))
        }
    }
}
