package com.edde746.plezy.ui.trackers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.trackers.LibraryGroupUi
import com.edde746.plezy.presentation.trackers.LibrarySwitchUi
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.settings.SettingsList
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.rememberFocusMemory
import kotlin.test.Test
import kotlin.test.assertEquals

/** A tracker's library filter with two servers of one name (Plex and Jellyfin on one machine): a group each. */
@OptIn(ExperimentalTestApi::class)
class LibraryFilterGroupsTest {
    @Test
    fun twoServersOfOneNameEachShowTheirLibraries() = runComposeUiTest {
        val switched = mutableListOf<Pair<String, Boolean>>()
        val groups = listOf(
            LibraryGroupUi("NAS", listOf(LibrarySwitchUi("plex:1", "Movies", false))),
            LibraryGroupUi("NAS", listOf(LibrarySwitchUi("jellyfin:1", "Shows", false))),
        )
        setContent {
            PlezyTheme {
                Box(Modifier.size(411.dp, 800.dp)) {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        val memory = rememberFocusMemory()
                        SettingsList { libraryGroups(groups, memory) { library, on -> switched += library to on } }
                    }
                }
            }
        }
        onAllNodesWithText("NAS").assertCountEquals(2)
        onNodeWithText("Shows").performClick()
        runOnIdle { assertEquals(listOf("jellyfin:1" to true), switched) }
    }
}
