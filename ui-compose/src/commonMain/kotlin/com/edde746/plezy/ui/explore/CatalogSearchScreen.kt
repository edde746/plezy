package com.edde746.plezy.ui.explore

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.presentation.explore.CatalogSearchBody
import com.edde746.plezy.presentation.explore.CatalogSearchUiState
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.ui.catalog.CatalogCardActions
import com.edde746.plezy.ui.catalog.CatalogMenuHost
import com.edde746.plezy.ui.catalog.CatalogMenuState
import com.edde746.plezy.ui.catalog.catalogItemOf
import com.edde746.plezy.ui.catalog.rememberCatalogCardActions
import com.edde746.plezy.ui.components.EmptyState
import com.edde746.plezy.ui.components.ErrorState
import com.edde746.plezy.ui.components.LoadingState
import com.edde746.plezy.ui.components.ScreenHeader
import com.edde746.plezy.ui.components.SearchField
import com.edde746.plezy.ui.components.TimedToast
import dev.edde746.focus.FocusInto
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.theme.LocalPlezyDimens
import com.edde746.plezy.ui.probe.layoutProbe

/**
 * A catalog source's search ([route]; TV's Explore opens it): its title, the field (focused on arrival) and what it
 * found as a list, or the prompt, the search's failure with Retry or its empty answer. A row opens its title's detail,
 * a long press its menu. Harness names: `catalogSearch.*`.
 */
@Composable
fun CatalogSearchScreen(app: AppSession, route: Route.CatalogSearch, modifier: Modifier = Modifier) {
    val store = remember(app, route) { app.catalogSearch(route) } ?: return
    val state by store.state.collectAsState()
    CatalogSearchContent(state, rememberCatalogCardActions(app), app.navigator::back, store::setQuery, store::submit, store::retry, modifier)
}

/** [CatalogSearchScreen] over [state]. */
@Composable
internal fun CatalogSearchContent(
    state: CatalogSearchUiState,
    actions: CatalogCardActions,
    onBack: () -> Unit,
    onQuery: (String) -> Unit,
    onSubmit: () -> Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val menu = remember { CatalogMenuState() }
    var message by remember { mutableStateOf<String?>(null) }
    val field = remember { FocusRequester() }
    val memory = rememberFocusMemory()
    val opening = remember { memory.lastFocused == null }
    val open = { items: List<MediaItem>, id: String -> items.catalogItemOf(id)?.let(actions.open) }
    val openMenu = { items: List<MediaItem>, id: String -> items.catalogItemOf(id)?.let { menu.open(it, id) } }
    CatalogMenuHost(menu, actions, onMessage = { message = it }, modifier.fillMaxSize().layoutProbe("catalogSearch", reportsFocus = false)) {
        val results = rememberLazyListState()
        Column(Modifier.fillMaxSize()) {
            ScreenHeader(state.title, onBack = onBack, scrolled = { results.canScrollBackward })
            SearchField(
                state.query,
                state.title,
                onText = onQuery,
                onSubmit = onSubmit,
                probe = "catalogSearch.field",
                clearProbe = "catalogSearch.clear",
                modifier = Modifier.padding(horizontal = LocalPlezyDimens.current.screenPadding, vertical = 8.dp),
                fieldModifier = Modifier.rememberFocus(memory, FIELD_KEY, field),
            )
            Box(Modifier.fillMaxSize()) {
                when (val body = state.body) {
                    is CatalogSearchBody.Idle -> EmptyState(body.prompt.orEmpty(), icon = PlezyIcons.Search)
                    CatalogSearchBody.Loading -> LoadingState()
                    is CatalogSearchBody.Failed -> ErrorState(body.text, onRetry = onRetry)
                    is CatalogSearchBody.Empty -> EmptyState(body.text, icon = PlezyIcons.Search)
                    is CatalogSearchBody.Results -> LazyColumn(Modifier.fillMaxSize().layoutProbe("catalogSearch.results", reportsFocus = false), state = results) {
                        catalogResults(body.items, open = { items, id -> open(items, id) }, openMenu = { items, id -> openMenu(items, id) }) { Modifier.rememberFocus(memory, "result/${it.id}") }
                        item { Box(Modifier.fillMaxWidth().height(16.dp)) }
                    }
                }
            }
        }
        message?.let { text ->
            TimedToast(text, "catalogSearch.message", onShown = { message = null }, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalPlezyDimens.current.sectionSpacing))
        }
    }
    // Opened: the field. Come back to: the result it was left from, or the field once that result is gone.
    FocusInto(field, Unit, ready = opening)
    RestoreFocus(memory, ready = !opening, fallback = FIELD_KEY.takeUnless { opening })
}

/** The field's key in the screen's focus memory. */
private const val FIELD_KEY = "field"
