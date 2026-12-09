package com.edde746.plezy.ui.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.SearchHit
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.rankSearchHits
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.search.SearchDeps
import com.edde746.plezy.presentation.search.SearchStore
import com.edde746.plezy.servers.SearchAggregationResult
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.focus.rememberFocusMemory
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Search runs as the user types, their screen reader's focus staying in the field: what each search found is spoken as
 * it lands (a polite live region whose text changes), and nothing while it runs.
 */
@OptIn(ExperimentalTestApi::class)
class SearchAnnouncementsTest {
    private val server = ServerId("a")
    private val movies = (1..2).map {
        MediaItem(id = "m$it", backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = "Maestro Movie $it", serverId = "a", libraryId = "1")
    }

    /** The answer the next search waits for. */
    private var answer = CompletableDeferred<List<MediaItem>>()

    private fun found(items: List<MediaItem>, query: String) =
        SearchAggregationResult(rankSearchHits(items.map { SearchHit.Media(it) }, query, 100), items, emptyList(), setOf(server), emptySet(), emptySet())

    @Test
    fun `each landed search says what it found and nothing while it runs`() = searching { store ->
        store.setQuery("Maestro")
        store.submit()
        waitForIdle()
        status().assert(silent)
        val node = status().fetchSemanticsNode().id

        answer.complete(movies)
        waitUntil(timeoutMillis = 5_000) { says(T.explore.totalResults(2, "2")) }

        answer = CompletableDeferred()
        store.setQuery("Maestro zzqxvj")
        store.submit()
        waitForIdle()
        status().assert(silent)

        answer.complete(emptyList())
        waitUntil(timeoutMillis = 5_000) { says(T.messages.noResultsFound) }
        // The same node throughout: a live region is spoken as its text changes, not as it first shows.
        assertEquals(node, status().fetchSemanticsNode().id)
    }

    @Test
    fun `a failed search says it failed`() = searching { store ->
        answer.completeExceptionally(IllegalStateException("offline"))
        store.setQuery("Maestro")
        store.submit()
        waitUntil(timeoutMillis = 5_000) { says(T.explore.searchFailed) }
    }

    /** Search's body over a store whose searches wait for [answer]. */
    private fun searching(steps: ComposeUiTest.(SearchStore) -> Unit) = runComposeUiTest {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val store = SearchStore(
            SearchDeps(
                search = { query, _ -> found(answer.await(), query) },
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
        val list = LazyListState()
        try {
            setContent {
                val state by store.state.collectAsState()
                PlezyTheme {
                    AdaptiveLayout(FormFactor.DESKTOP) {
                        Box(Modifier.size(800.dp, 500.dp)) {
                            SearchBody(state, store, rememberFocusMemory(), list, signInAgain = {}) {}
                        }
                    }
                }
            }
            steps(store)
        } finally {
            scope.cancel()
        }
    }

    private fun ComposeUiTest.status(): SemanticsNodeInteraction =
        onNode(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, LiveRegionMode.Polite), useUnmergedTree = true)

    private fun ComposeUiTest.says(text: String): Boolean =
        status().fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription) == listOf(text)

    private val silent = SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription)
}
