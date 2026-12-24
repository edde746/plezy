package com.edde746.plezy.ui.explore

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.explore.CatalogSearchBody
import com.edde746.plezy.presentation.explore.CatalogSearchUiState
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.catalog.CatalogCardActions
import kotlinx.coroutines.flow.flowOf
import kotlin.test.Test

/** Focus on TV's catalog search: the field as it opens, and the result a detail was opened from as that closes. */
@OptIn(ExperimentalTestApi::class)
class CatalogSearchScreenTest {
    @Test
    fun focusStartsInTheFieldAndComesBackToTheResultOpened() = runComposeUiTest {
        var detail by mutableStateOf(false)
        val found = listOf("Alpha", "Bravo").map { CatalogItem(CatalogSourceId.TRAKT, MediaKind.MOVIE, it, CatalogItemIds(tmdb = it.hashCode())).toMediaItem() }
        var state by mutableStateOf(CatalogSearchUiState("Search Trakt", "a", CatalogSearchBody.Results(found)))
        val actions = CatalogCardActions(open = { detail = true }, menuEntries = { flowOf(emptyList()) }, runMenu = { _, _ -> null })
        setContent {
            TvFrame(onView = { !detail }) {
                val saved = rememberSaveableStateHolder()
                if (!detail) saved.SaveableStateProvider("search") { CatalogSearchContent(state, actions, {}, {}, { false }, {}) }
            }
        }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()

        val bravo = onNodeWithContentDescription("Bravo")
        bravo.requestFocus()
        onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
        bravo.assertDoesNotExist()
        detail = false
        waitForIdle()
        bravo.assertIsFocused()

        // A search still running as the detail opened has replaced the results since.
        detail = true
        waitForIdle()
        state = state.copy(body = CatalogSearchBody.Results(found.take(1)))
        detail = false
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
    }
}
