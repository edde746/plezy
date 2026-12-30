package com.edde746.plezy.ui.search

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.SearchHit
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.rankSearchHits
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.search.SearchDeps
import com.edde746.plezy.presentation.search.SearchPhase
import com.edde746.plezy.presentation.search.SearchStore
import com.edde746.plezy.servers.SearchAggregationResult
import com.edde746.plezy.ui.PlacedProbes
import com.edde746.plezy.ui.appSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.swing.Swing
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A search asked for from outside the screen (a `plezy://search` link, [SearchStore.search]) on a TV: its text is in the
 * field, whatever the field last held, and its first result has focus, also when it landed before the screen showed.
 */
@OptIn(ExperimentalTestApi::class)
class SearchLinkTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)
    private val queries = mutableListOf<String>()

    private fun found(query: String): SearchAggregationResult {
        val items = (1..3).map {
            MediaItem(id = "$query$it", backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = "$query $it", serverId = "a", libraryId = "1")
        }
        return SearchAggregationResult(rankSearchHits(items.map { SearchHit.Media(it) }, query, 100), items, emptyList(), setOf(ServerId("a")), emptySet(), emptySet())
    }

    private fun store() = SearchStore(
        SearchDeps(
            search = { query, _ -> queries += query; found(query) },
            hiddenLibrariesReady = {},
            hiddenLibraryKeys = { emptySet() },
            hiddenLibraryChanges = emptyFlow(),
            client = { null },
            serverCount = { 1 },
            libraryLabel = { null },
            cardOptions = { CardOptions() },
            open = {},
            menu = {},
            watchStates = emptyFlow(),
            fetchItem = { _, _ -> null },
        ),
        scope,
    )

    /** The app on a TV on Settings, its Search over a server that finds three titles for anything. */
    private fun tv(test: ComposeUiTest.(AppSession, PlacedProbes, SearchStore) -> Unit) = runComposeUiTest {
        appSession(TopLevelDestination.SETTINGS, formFactor = FormFactor.TV) { app, placed ->
            val store = runOnUiThread { store().also { app.navigator.retain(Route.Search, { it }, SearchStore::close) } }
            try {
                test(app, placed, store)
            } finally {
                scope.cancel()
            }
        }
    }

    private fun ComposeUiTest.awaitFieldAndFocus(text: String, placed: PlacedProbes) {
        waitUntil(timeoutMillis = 20_000) { placed.focused == "search.result.0" }
        waitForIdle()
        onNode(hasSetTextAction() and hasText(text)).assertExists()
        assertEquals("search.result.0", placed.focused)
    }

    @Test
    fun resultsThatLandedBeforeTheScreenShowsTakeFocus() = tv { app, placed, store ->
        runOnUiThread { store.search("the matrix") }
        waitUntil(timeoutMillis = 20_000) { store.state.value.phase == SearchPhase.RESULTS }
        runOnUiThread { app.navigator.select(TopLevelDestination.SEARCH) }
        awaitFieldAndFocus("the matrix", placed)
    }

    @Test
    fun aSearchShowsOverTheTextTheFieldHeldAsItLeftTheScreen() = tv { app, placed, store ->
        runOnUiThread {
            app.navigator.select(TopLevelDestination.SEARCH)
            store.search("alien")
        }
        awaitFieldAndFocus("alien", placed)
        runOnUiThread { app.navigator.select(TopLevelDestination.SETTINGS) }
        waitUntil(timeoutMillis = 20_000) { "search.field" !in placed }

        runOnUiThread {
            app.navigator.select(TopLevelDestination.SEARCH)
            store.search("the matrix")
        }
        awaitFieldAndFocus("the matrix", placed)
        assertEquals(listOf("alien", "the matrix"), queries)
    }

    @Test
    fun aSearchWithoutTextShowsAnEmptyFieldWithFocus() = tv { app, placed, store ->
        runOnUiThread {
            app.navigator.select(TopLevelDestination.SEARCH)
            store.search("alien")
        }
        awaitFieldAndFocus("alien", placed)
        runOnUiThread { store.search(null) }
        waitUntil(timeoutMillis = 20_000) { placed.focused == "search.field" }
        waitForIdle()
        onNode(hasSetTextAction() and hasText("alien")).assertDoesNotExist()
        assertEquals(listOf("alien"), queries)
    }

    @Test
    fun aSearchWhileTheScreenShowsReplacesItsTextAndTakesFocus() = tv { app, placed, store ->
        runOnUiThread {
            app.navigator.select(TopLevelDestination.SEARCH)
            store.search("alien")
        }
        awaitFieldAndFocus("alien", placed)
        runOnUiThread { store.search("the matrix") }
        waitUntil(timeoutMillis = 20_000) { store.state.value.results.firstOrNull()?.key == "a:the matrix1" }
        awaitFieldAndFocus("the matrix", placed)
    }

    @Test
    fun aSearchAfterBackToTheFirstDestinationTakesFocus() = tv { app, placed, store ->
        waitUntil(timeoutMillis = 20_000) { placed.focused != null }
        // To the navigation, then from there to Home.
        repeat(2) {
            onRoot().performKeyInput { pressKey(Key.Back) }
            waitForIdle()
        }
        assertEquals("nav.home", placed.focused)
        runOnUiThread {
            app.navigator.select(TopLevelDestination.SEARCH)
            store.search("alien")
        }
        awaitFieldAndFocus("alien", placed)
    }
}
