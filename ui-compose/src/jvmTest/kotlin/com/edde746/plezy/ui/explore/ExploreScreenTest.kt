package com.edde746.plezy.ui.explore

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogNextEpisode
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.catalog.CatalogMenuAction
import com.edde746.plezy.presentation.catalog.CatalogMenuEntry
import com.edde746.plezy.presentation.explore.CatalogSearchBody
import com.edde746.plezy.presentation.explore.ExploreBody
import com.edde746.plezy.presentation.explore.ExploreRow
import com.edde746.plezy.presentation.explore.ExploreRowIcon
import com.edde746.plezy.presentation.explore.ExploreSourceOption
import com.edde746.plezy.presentation.explore.ExploreUiState
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.NAVIGATION
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.catalog.CatalogCardActions
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.components.PlezyButton
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Explore over states built here: the source switcher as the filter row's first chip, the inline search in place of
 * the shelves, TV's filter row (switcher, Search, Refresh) in every state without shelves, and where focus goes as
 * Explore comes on view with and without a search.
 */
@OptIn(ExperimentalTestApi::class)
class ExploreScreenTest {
    private val calls = mutableListOf<String>()
    private val dispatcher = NavigationEventDispatcher()
    private val navigation = FocusRequester()
    private lateinit var focus: FocusManager
    private var onView by mutableStateOf(true)

    /** The switcher opens every connected source, each with its logo, the active one selected; a pick selects it. */
    @Test
    fun theSwitcherListsEverySourceWithItsLogo() = runComposeUiTest {
        explore(FormFactor.HANDHELD) { uiState(body = ExploreBody.Rows(listOf(shelf()))) }
        onNodeWithContentDescription(T.explore.selectSource, substring = true).performClick()
        for (source in SOURCES) {
            onNodeWithTag("explore.sourceLogo.${source.id.id}", useUnmergedTree = true).assertExists()
        }
        onNodeWithText(CatalogSourceId.MAL.displayName).performClick()
        runOnIdle { assertEquals(listOf("select:mal"), calls) }
    }

    /** With one source connected there is nothing to switch to: on a phone no chip names it, only the field does. */
    @Test
    fun aSingleSourceShowsNoSourceChipOnAPhone() = runComposeUiTest {
        explore(FormFactor.HANDHELD) { uiState(body = ExploreBody.Rows(listOf(shelf()))).copy(sources = SOURCES.take(1)) }
        onNodeWithText(T.explore.searchHint("Trakt"), useUnmergedTree = true).assertExists()
        onNodeWithText("Trakt").assertDoesNotExist()
        onNodeWithContentDescription(T.explore.selectSource, substring = true).assertDoesNotExist()
    }

    /**
     * The same shelf at a later time: its next episode's countdown is that time's, then gone once it has aired, in the
     * shelf and in its View All; the card without a countdown isn't made again.
     */
    @Test
    fun aCountdownFollowsTheTimeAndTheOtherCardsStay() = runComposeUiTest {
        val start = Instant.fromEpochSeconds(0)
        val airing = item("Airing").copy(nextEpisode = CatalogNextEpisode(start + 5.hours, episode = 3))
        val shelf = shelf("Still").let { it.copy(hub = it.hub.copy(items = listOf(airing.toMediaItem()) + it.hub.items)) }
        var now by mutableStateOf(start)
        var shown = emptyList<List<MediaCardUi>>()
        setContent { shown = listOf(rememberHubs(listOf(shelf), now, 342, 1280).single().items, rememberCatalogCards(shelf.hub.items, now, 342)) }
        waitForIdle()
        val first = shown
        for ((time, badges) in listOf(0.hours to listOf(T.explore.badge.nextEpisodeIn("3", "5 h")), 2.hours to listOf(T.explore.badge.nextEpisodeIn("3", "3 h")), 6.hours to emptyList())) {
            now = start + time
            waitForIdle()
            shown.zip(first) { cards, before ->
                assertEquals(badges, cards[0].qualityLabels)
                assertSame(before[1], cards[1])
            }
        }
    }

    /** On TV with one source the filter row holds Search and Refresh, no source chip. */
    @Test
    fun aSingleSourceShowsNoSourceChipOnTv() = runComposeUiTest {
        explore(FormFactor.TV) { uiState(body = ExploreBody.Rows(listOf(shelf()))).copy(sources = SOURCES.take(1)) }
        onNodeWithText(T.common.search).assertExists()
        onNodeWithText("Trakt").assertDoesNotExist()
        onNodeWithContentDescription(T.explore.selectSource, substring = true).assertDoesNotExist()
    }

    /** While the field holds text the search's results stand where the shelves were; the shelves come back after. */
    @Test
    fun searchResultsReplaceTheShelves() = runComposeUiTest {
        var state by mutableStateOf(uiState(body = ExploreBody.Rows(listOf(shelf()))))
        explore(FormFactor.HANDHELD) { state }
        onNodeWithText("Trending Movies").assertExists()
        onNodeWithContentDescription("Shelf Movie").assertExists()

        state = state.copy(searchText = "found", search = CatalogSearchBody.Results(listOf(item("Found Movie").toMediaItem())))
        onNodeWithContentDescription("Found Movie").assertExists()
        onNodeWithText("Trending Movies").assertDoesNotExist()
        onNodeWithContentDescription("Shelf Movie").assertDoesNotExist()

        state = state.copy(searchText = "", search = null)
        onNodeWithText("Trending Movies").assertExists()
    }

    @Test
    fun aFailedSearchOffersToRunAgain() = runComposeUiTest {
        explore(FormFactor.HANDHELD) { uiState(body = ExploreBody.Loading).copy(searchText = "found", search = CatalogSearchBody.Failed("No answer")) }
        onNodeWithText("No answer").assertExists()
        onNodeWithText(T.common.retry).performClick()
        assertEquals("refresh", calls.last())
    }

    /** The shelves are where they were once a search is cleared, and another source's start at the top. */
    @Test
    fun aClearedSearchBringsTheShelvesBackWhereTheyWereAndAnotherSourceStartsAtTheTop() = runComposeUiTest {
        val rows = (1..12).map { n -> shelf("Movie $n").let { it.copy(hub = it.hub.copy(id = "shelf$n", title = "Shelf $n")) } }
        var state by mutableStateOf(uiState(body = ExploreBody.Rows(rows)))
        explore(FormFactor.HANDHELD) { state }
        onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange) and hasScrollToIndexAction()).onFirst().performScrollToIndex(8)
        onNodeWithText("Shelf 9").assertIsDisplayed()

        state = state.copy(searchText = "found", search = CatalogSearchBody.Results(listOf(item("Found Movie").toMediaItem())))
        waitForIdle()
        state = state.copy(searchText = "", search = null)
        onNodeWithText("Shelf 9").assertIsDisplayed()

        state = state.copy(sources = state.sources.map { it.copy(selected = it.id == CatalogSourceId.MAL) })
        onNodeWithText("Shelf 1").assertIsDisplayed()
    }

    /** On TV a source without shelves keeps the filter row: the switcher, Search and Refresh stay reachable. */
    @Test
    fun theTvFilterRowStaysWithoutShelves() = runComposeUiTest {
        var state by mutableStateOf(uiState(body = ExploreBody.Empty("Nothing from Trakt")))
        explore(FormFactor.TV) { state }
        for (body in listOf(ExploreBody.Empty("Nothing from Trakt"), ExploreBody.Failed("Trakt failed"), ExploreBody.Loading)) {
            state = uiState(body = body)
            onNodeWithContentDescription(T.explore.selectSource, substring = true).assertExists()
            onNodeWithText(T.common.search).assertExists()
            onNodeWithText(T.common.refresh).assertExists()
        }
        state = uiState(body = ExploreBody.Empty("Nothing from Trakt"))
        onNodeWithText("Nothing from Trakt").assertExists()
        onNodeWithText(T.common.search).performClick()
        runOnIdle { assertEquals(listOf("search:trakt"), calls) }
    }

    /**
     * With a search showing results, focus coming to Explore goes to the first result every time: not to the field
     * (focus there would raise the keyboard over the results), not to another result it had. Up from the first result
     * reaches the field.
     */
    @Test
    fun aSearchWithResultsGetsFocusOnItsFirstResultEveryTime() = runComposeUiTest {
        val results = CatalogSearchBody.Results(listOf(item("Found Movie").toMediaItem(), item("Other Movie").toMediaItem()))
        val state = uiState(body = ExploreBody.Rows(listOf(shelf()))).copy(searchText = "found", search = results)
        exploreOnView { state }
        onNodeWithContentDescription("Found Movie").assertIsFocused()
        key(Key.DirectionUp)
        onNode(hasSetTextAction()).assertIsFocused()

        leaveAndComeBack()
        onNodeWithContentDescription("Found Movie").assertIsFocused()

        key(Key.DirectionDown)
        onNodeWithContentDescription("Other Movie").assertIsFocused()
        leaveAndComeBack()
        onNodeWithContentDescription("Found Movie").assertIsFocused()
    }

    /** With a search showing no results, focus coming to Explore goes to the field. */
    @Test
    fun aSearchWithoutResultsGetsFocusOnTheField() = runComposeUiTest {
        val state = uiState(body = ExploreBody.Rows(listOf(shelf()))).copy(searchText = "nothing", search = CatalogSearchBody.Empty("Nothing found"))
        exploreOnView { state }
        onNode(hasSetTextAction()).assertIsFocused()
    }

    /**
     * Without a search focus goes to the first shelf, Up from it to the field; coming back after that it goes to the
     * shelf card it had, not to the field.
     */
    @Test
    fun withoutASearchFocusGoesToTheFirstShelfAndUpToTheField() = runComposeUiTest {
        exploreOnView { uiState(body = ExploreBody.Rows(listOf(shelf()))) }
        onNodeWithContentDescription("Shelf Movie").assertIsFocused()
        key(Key.DirectionUp)
        onNode(hasSetTextAction()).assertIsFocused()

        leaveAndComeBack()
        onNodeWithContentDescription("Shelf Movie").assertIsFocused()
    }

    /** A card's menu gives focus back to the card as it closes, not to the first shelf's first card. */
    @Test
    fun aClosedMenuGivesFocusBackToItsCard() = runComposeUiTest {
        exploreOnView { uiState(body = ExploreBody.Rows(listOf(shelf("Alpha", "Bravo", "Charlie")))) }
        openTheMenuOfTheSecondCard()
        key(Key.Escape)
        onNodeWithText("View details").assertDoesNotExist()
        onNodeWithContentDescription("Bravo").assertIsFocused()
    }

    /** By touch, with nothing focused, a card's menu gives focus to nothing as it closes: the field would raise the keyboard. */
    @Test
    fun byTouchAClosedMenuFocusesNothing() = runComposeUiTest {
        exploreOnView(touch = true) { uiState(body = ExploreBody.Rows(listOf(shelf()))) }
        runOnIdle { focus.clearFocus() }
        onAllNodes(isFocused()).assertCountEquals(0)
        onNodeWithContentDescription("Shelf Movie").performSemanticsAction(SemanticsActions.OnLongClick)
        onNodeWithText("View details").performSemanticsAction(SemanticsActions.OnClick)
        onNodeWithText("View details").assertDoesNotExist()
        onAllNodes(isFocused()).assertCountEquals(0)
    }

    /** The open menu's watchlist entry takes no press until its membership is known, then changes in place. */
    @Test
    fun theOpenMenusWatchlistEntryKeepsItsSizeAsItsMembershipLoads() = runComposeUiTest {
        val details = menuEntries.value
        menuEntries.value = details + CatalogMenuEntry(T.explore.rows.watchlist, CatalogMenuAction.Watchlist(add = true), enabled = false)
        explore(FormFactor.DESKTOP) { uiState(body = ExploreBody.Rows(listOf(shelf("Alpha")))) }
        onNodeWithContentDescription("Alpha").performSemanticsAction(SemanticsActions.OnLongClick)
        val size = onNode(hasText(T.explore.rows.watchlist) and hasClickAction()).assertIsNotEnabled().fetchSemanticsNode().size

        menuEntries.value = details + CatalogMenuEntry(T.explore.removeFromWatchlist, CatalogMenuAction.Watchlist(add = false))
        waitForIdle()
        assertEquals(size, onNode(hasText(T.explore.removeFromWatchlist) and hasClickAction()).assertIsEnabled().fetchSemanticsNode().size)
    }

    /** A refresh that takes a card while its menu is open: the closed menu gives focus to the card in its place. */
    @Test
    fun aMenuClosingOverACardARefreshTookGivesFocusToTheCardInItsPlace() = runComposeUiTest {
        var state by mutableStateOf(uiState(body = ExploreBody.Rows(listOf(shelf("Alpha", "Bravo", "Charlie")))))
        exploreOnView { state }
        openTheMenuOfTheSecondCard()
        state = uiState(body = ExploreBody.Rows(listOf(shelf("Alpha", "Charlie"))))
        waitForIdle()
        key(Key.Escape)
        onNodeWithText("View details").assertDoesNotExist()
        onNodeWithContentDescription("Charlie").assertIsFocused()
    }

    /**
     * With focus outside Explore (on the navigation, which was clicked to open it), a click on the search field gives
     * the field focus, so what is typed next lands in it; it isn't sent on to the first shelf as focus coming in is.
     */
    @Test
    fun aClickOnTheFieldFromOutsideFocusesTheField() = runComposeUiTest {
        exploreOnView { uiState(body = ExploreBody.Rows(listOf(shelf()))) }
        runOnIdle { navigation.requestFocus() }
        onNodeWithText(NAVIGATION).assertIsFocused()
        onNode(hasSetTextAction()).performMouseInput { click(center) }
        waitForIdle()
        onNode(hasSetTextAction()).assertIsFocused()
    }

    /** Right from the first card, Alpha, then the second's, Bravo's, long press: its menu, focus on its entry. */
    private fun ComposeUiTest.openTheMenuOfTheSecondCard() {
        onNodeWithContentDescription("Alpha").assertIsFocused()
        key(Key.DirectionRight)
        onNodeWithContentDescription("Bravo").assertIsFocused().performSemanticsAction(SemanticsActions.OnLongClick)
        onNodeWithText("View details").assertIsFocused()
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** Focus goes to the navigation while Explore leaves the view, then Explore comes back on view. */
    private fun ComposeUiTest.leaveAndComeBack() {
        runOnIdle { navigation.requestFocus() }
        onNodeWithText(NAVIGATION).assertIsFocused()
        onView = false
        waitForIdle()
        onView = true
        waitForIdle()
    }

    /**
     * A phone's Explore in a screen of the back stack, on view while [onView], beside the navigation's button, the keys
     * in use, or [touch].
     */
    private fun ComposeUiTest.exploreOnView(touch: Boolean = false, state: () -> ExploreUiState) = setContent {
        focus = LocalFocusManager.current
        val inputModes = LocalInputModeManager.current
        if (touch) SideEffect { inputModes.requestInputMode(InputMode.Touch) }
        val owner = remember { backOwner(dispatcher) }
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides owner,
            LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false),
        ) {
            PlezyTheme {
                Box(Modifier.size(DpSize(411.dp, 900.dp))) {
                    AdaptiveLayout(FormFactor.HANDHELD, Modifier.arrowKeyFocus()) {
                        OverlayHostBox {
                            val screen = remember { ScreenFocus { onView } }
                            Row {
                                PlezyButton(NAVIGATION, {}, Modifier.focusRequester(navigation))
                                Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { onView }) {
                                    CompositionLocalProvider(LocalScreenFocus provides screen) { ExploreContent(state(), intents(), actions()) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * On TV, focus sent into Explore from outside (the navigation opening it) while its shelves load waits for them and
     * lands on the first card, not on the filter row's first chip; sent again with the shelves there, it lands there too.
     */
    @Test
    fun onTvFocusSentInWhileLoadingLandsOnTheFirstCard() = runComposeUiTest {
        var state by mutableStateOf(uiState(body = ExploreBody.Loading))
        val screen = FocusRequester()
        explore(FormFactor.TV, Modifier.focusRequester(screen).focusGroup()) { state }
        runOnIdle { screen.requestFocus() }
        waitForIdle()
        onNodeWithText(T.common.search).assertIsNotFocused()
        state = uiState(body = ExploreBody.Rows(listOf(shelf())))
        waitForIdle()
        onNodeWithContentDescription("Shelf Movie").assertExists()
        onAllNodes(isFocused()).assertCountEquals(1)
        onNodeWithText(T.common.search).assertIsNotFocused()
        onNodeWithText(T.common.refresh).assertIsNotFocused()
    }

    private fun uiState(body: ExploreBody) = ExploreUiState(
        title = "Trakt",
        sources = SOURCES.map { ExploreSourceOption(it.id, it.name, it.selected) },
        searchHint = T.explore.searchHint("Trakt"),
        searchText = "",
        search = null,
        body = body,
    )

    private fun item(title: String) = CatalogItem(CatalogSourceId.TRAKT, MediaKind.MOVIE, title, CatalogItemIds(tmdb = title.hashCode()))

    private fun shelf(vararg titles: String = arrayOf("Shelf Movie")) = ExploreRow(
        MediaHub("explore:trakt:trending", "Trending Movies", "movie", titles.map { item(it).toMediaItem() }, size = titles.size),
        ExploreRowIcon.TRENDING,
    )

    private fun ComposeUiTest.explore(formFactor: FormFactor, frame: Modifier = Modifier, state: () -> ExploreUiState) = setContent {
        val owner = remember { backOwner(dispatcher) }
        val size = if (formFactor == FormFactor.TV) DpSize(960.dp, 540.dp) else DpSize(411.dp, 900.dp)
        CompositionLocalProvider(
            LocalNavigationEventDispatcherOwner provides owner,
            LocalAppearance provides Appearance.of(AppearanceSettings(), formFactor, supporterUnlocked = false),
        ) {
            PlezyTheme {
                Box(Modifier.size(size).then(frame)) {
                    AdaptiveLayout(formFactor, Modifier.arrowKeyFocus()) {
                        OverlayHostBox { ExploreContent(state(), intents(), actions()) }
                    }
                }
            }
        }
    }

    private fun intents() = ExploreIntents(
        selectSource = { calls += "select:${it.id}" },
        setSearchText = { calls += "text:$it" },
        submitSearch = { false },
        refresh = { calls += "refresh" },
        retry = { calls += "retry" },
        openSearch = { calls += "search:${it.id}" },
        openViewAll = { calls += "viewAll:${it.hub.id}" },
    )

    private val menuEntries = MutableStateFlow(listOf(CatalogMenuEntry("View details", CatalogMenuAction.ViewDetails)))

    private fun actions() = CatalogCardActions(
        open = { calls += "open:${it.title}" },
        menuEntries = { menuEntries },
        runMenu = { _, _ -> null },
    )

    private companion object {
        val SOURCES = listOf(
            ExploreSourceOption(CatalogSourceId.TRAKT, "Trakt", selected = true),
            ExploreSourceOption(CatalogSourceId.MAL, "MyAnimeList", selected = false),
            ExploreSourceOption(CatalogSourceId.PLEX, "Plex", selected = false),
        )
    }
}
