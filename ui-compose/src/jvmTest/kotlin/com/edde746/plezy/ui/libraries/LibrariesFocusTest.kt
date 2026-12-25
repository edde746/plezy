package com.edde746.plezy.ui.libraries

import androidx.compose.ui.Modifier
import dev.edde746.focus.rememberFocus
import com.edde746.plezy.ui.components.PlezyButton
import androidx.compose.foundation.layout.Row
import androidx.navigationevent.DirectNavigationEventInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isSelected
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import com.edde746.plezy.presentation.browse.HubUi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.presentation.layout.CardShape
import com.edde746.plezy.presentation.libraries.LibrariesLoad
import com.edde746.plezy.presentation.libraries.LibrariesUiState
import com.edde746.plezy.presentation.libraries.LibraryTab
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.NAVIGATION
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.card
import com.edde746.plezy.ui.components.ItemMenu
import com.edde746.plezy.ui.components.ItemMenuEntry
import com.edde746.plezy.ui.components.PlezyChip
import com.edde746.plezy.ui.components.PlezyIconButton
import dev.edde746.focus.rememberFocusMemory
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.movieCard
import com.edde746.plezy.ui.theme.LocalAppearance
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Libraries on TV under the remote: one filter row (the library chip, the tab chips, Browse's options chips, the
 * actions) over the shown tab. Focus goes to the shown tab's chip, loaded or not, where it stays as the items land;
 * the D-pad walks along the row, down into the tab and up from its grid's first row to the row's control right above
 * the card (through Browse's letter control where one shows).
 */
@OptIn(ExperimentalTestApi::class)
class LibrariesFocusTest {
    private var tab by mutableStateOf(LibraryTab.BROWSE)
    private var loaded by mutableStateOf(true)

    // A screen pushed over Libraries (a hub's View All): the tab's content leaves until Back.
    private var covered by mutableStateOf(false)

    // The letter filtering Browse (Jellyfin, Emby), named over the grid by its control, which clears it, and the bar's
    // letters (none: no bar).
    private var letter by mutableStateOf<String?>(null)
    private var barLetters by mutableStateOf(emptyList<String>())

    // Recommended's one hub, and the card whose menu is open.
    private var hubCards by mutableStateOf(CARDS.take(8))
    private var menuFor by mutableStateOf<String?>(null)
    private val back = DirectNavigationEventInput()

    // Genres among the tabs, its tiles two genres.
    private var genres = false

    /** A tab that has loaded also starts on its chip: Left reaches the library chip, Down the first item, one move each. */
    @Test
    fun aTabThatHasLoadedStartsOnItsChip() = runComposeUiTest {
        libraries()
        onNode(viewMenu(LibraryTab.BROWSE)).assertIsFocused()
        key(Key.DirectionLeft)
        onNodeWithText(PICKER).assertIsFocused()
        key(Key.DirectionRight)
        key(Key.DirectionDown)
        onNode(card("Alpha")).assertIsFocused()
    }

    /** A tab with nothing to show yet places focus on its chip, which keeps it when the items land: Down goes into them. */
    @Test
    fun aTabStillLoadingKeepsFocusOnItsChipWhenItsItemsLand() = runComposeUiTest {
        loaded = false
        libraries()
        onNode(viewMenu(LibraryTab.BROWSE)).assertIsFocused()

        loaded = true
        waitForIdle()
        onNode(viewMenu(LibraryTab.BROWSE)).assertIsFocused()
        key(Key.DirectionDown)
        onNode(card("Alpha")).assertIsFocused()
    }

    /** Up from the Browse grid's first row goes to the row's control right above the card. */
    @Test
    fun upFromTheGridsFirstRowGoesToTheControlAboveIt() = runComposeUiTest {
        libraries()
        for (name in listOf("Alpha", "Bravo", "Charlie", "Delta")) {
            onNode(card(name)).requestFocus()
            key(Key.DirectionUp)
            assertAbove(onNode(card(name)).fetchSemanticsNode().boundsInRoot, "Up from $name")
        }
    }

    /** Up from the Browse grid's first row goes to the letter control where one shows, and Up again to the row's control above it. */
    @Test
    fun upFromTheGridsFirstRowGoesToTheLetterControlFirst() = runComposeUiTest {
        letter = "M"
        libraries()
        onNode(card("Delta")).requestFocus()
        key(Key.DirectionUp)
        onNodeWithText(LETTER_CONTROL).assertIsFocused()
        val control = onNodeWithText(LETTER_CONTROL).fetchSemanticsNode().boundsInRoot
        key(Key.DirectionUp)
        assertAbove(control, "Up from the letter control")
    }

    /**
     * Clearing the letter from its control hands focus to Browse's chip as the grid goes while the list reloads, even
     * where the letter was picked on the bar, which takes focus back as it shows again after a reload it picked.
     */
    @Test
    fun clearingTheLetterFromItsControlHandsFocusToTheTabChip() = runComposeUiTest {
        barLetters = BAR
        libraries()
        onNodeWithContentDescription("Alphabet navigation").requestFocus()
        key(Key.Enter)
        onNodeWithText("Starting with # · Clear").assertIsDisplayed()
        key(Key.DirectionLeft)
        key(Key.DirectionUp)
        onNodeWithText("Starting with # · Clear").assertIsFocused()
        key(Key.Enter)
        onAllNodesWithText("Starting with # · Clear").assertCountEquals(0)
        // The list reloads unfiltered: the grid, with its bar, shows again.
        loaded = true
        waitForIdle()
        onNode(viewMenu(LibraryTab.BROWSE)).assertIsFocused()
    }

    /** Up from the first row of another tab's grid goes to the control above it too: the library chip from the first. */
    @Test
    fun upFromAnotherTabsFirstRowGoesToTheControlAboveIt() = runComposeUiTest {
        tab = LibraryTab.PLAYLISTS
        libraries()
        onNode(card("Alpha")).requestFocus()
        key(Key.DirectionUp)
        onNodeWithText(PICKER).assertIsFocused()
    }

    /** On Recommended Up from a card along the rail's first hub goes to the header control right above the card. */
    @Test
    fun upFromRecommendedsRailGoesToTheControlAboveIt() = runComposeUiTest {
        tab = LibraryTab.RECOMMENDED
        libraries()
        key(Key.DirectionDown)
        onNode(card("Alpha"), useUnmergedTree = true).assertIsFocused()
        repeat(5) { key(Key.DirectionRight) }
        // From the sixth card on to the first whose middle lies under a control: a card under the gap between two has
        // none right above it, and focus search weighs which of them is nearer.
        var card = onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        for (step in 0 until 3) {
            val above = onAllNodes(hasClickAction()).fetchSemanticsNodes().map { it.boundsInRoot }.filter { it.bottom <= card.top }
            if (above.any { card.center.x in it.left..it.right }) break
            key(Key.DirectionRight)
            card = onNode(isFocused()).fetchSemanticsNode().boundsInRoot
        }
        key(Key.DirectionUp)
        assertAbove(card, "Up from a card along the rail")
    }

    /** Back from a Recommended hub's View All gives focus back to its View All, not to the card focused before it. */
    @Test
    fun backFromAHubsViewAllFocusesItsViewAll() = runComposeUiTest {
        tab = LibraryTab.RECOMMENDED
        libraries()
        key(Key.DirectionDown)
        onNode(card("Alpha"), useUnmergedTree = true).assertIsFocused()
        repeat(8) { key(Key.DirectionRight) }
        onNodeWithText("View All").assertIsFocused()
        key(Key.Enter)
        onAllNodesWithText("View All").assertCountEquals(0)

        covered = false
        waitForIdle()
        onNodeWithText("View All").assertIsFocused()
    }

    /** A reload of Recommended that takes a card while its menu is open: the closed menu gives focus to the one in its place. */
    @Test
    fun aMenuClosingOverARecommendedCardAReloadTookGivesFocusToTheCardInItsPlace() = runComposeUiTest {
        tab = LibraryTab.RECOMMENDED
        libraries()
        key(Key.DirectionDown)
        repeat(2) { key(Key.DirectionRight) }
        onNode(card("Charlie"), useUnmergedTree = true).assertIsFocused().performSemanticsAction(SemanticsActions.OnLongClick)
        onNodeWithText("Mark as Watched").assertIsFocused()
        hubCards = hubCards.filter { it.title != "Charlie" }
        waitForIdle()
        menuFor = null
        waitForIdle()
        onNode(card("Delta"), useUnmergedTree = true).assertIsFocused()
    }

    /**
     * Where the chips fit: Right from the last tab goes to the actions, Left from the library chip to the navigation,
     * Down from a chip to the tab's first item.
     */
    @Test
    fun theFilterRowWalksSidewaysAndLeadsDownIntoTheTab() = runComposeUiTest {
        tab = LibraryTab.PLAYLISTS
        libraries()
        onNodeWithText(LibraryTab.PLAYLISTS.label).requestFocus()
        key(Key.DirectionRight)
        onNode(hasContentDescription("Refresh")).assertIsFocused()

        onNodeWithText(PICKER).requestFocus()
        key(Key.DirectionLeft)
        onNodeWithText(NAVIGATION).assertIsFocused()

        onNodeWithText(LibraryTab.COLLECTIONS.label).requestFocus()
        key(Key.DirectionDown)
        onNode(card("Alpha")).assertIsFocused()
    }

    /**
     * Where the chips don't fit (Browse's options beside every tab on a 960 wide TV) the tabs become one dropdown chip of
     * the shown tab's icon, named for it, and no chip runs past the window: the other tabs are in its menu.
     */
    @Test
    fun chipsThatDoNotFitBecomeTheViewMenu() = runComposeUiTest {
        libraries()
        onNode(viewMenu(LibraryTab.BROWSE)).assertIsDisplayed()
        onAllNodesWithText(LibraryTab.PLAYLISTS.label).assertCountEquals(0)
        onNodeWithText(SORT).assertIsDisplayed()
        onNode(viewMenu(LibraryTab.BROWSE)).requestFocus()
        key(Key.DirectionDown)
        onNode(card("Alpha")).assertIsFocused()
    }

    /** A screen reader hears the tab chips as tabs, the shown one alone selected; the row's other chips are not tabs. */
    @Test
    fun theTabChipsAreTabsWithTheShownOneSelected() = runComposeUiTest {
        tab = LibraryTab.COLLECTIONS
        libraries()
        val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
        onAllNodes(isTab).assertCountEquals(4)
        onAllNodes(isTab and isSelected()).assertCountEquals(1)
        onNode(isTab and isSelected()).assertTextEquals(LibraryTab.COLLECTIONS.label)
    }

    /** Down from the actions goes into the shown tab as from the chips. */
    @Test
    fun downFromTheActionsGoesIntoTheShownTab() = runComposeUiTest {
        libraries()
        onNode(hasContentDescription("Refresh")).requestFocus()
        key(Key.DirectionDown)
        onNode(card("Alpha")).assertIsFocused()
    }

    /** The view menu's chip, named for the shown [tab]. */
    private fun viewMenu(tab: LibraryTab) = hasContentDescription("${T.libraries.content}: ${tab.label}")

    /** Focus is on the row's control nearest across to [below]'s middle, of those wholly above it. */
    private fun ComposeUiTest.assertAbove(below: Rect, what: String) {
        val above = onAllNodes(hasClickAction()).fetchSemanticsNodes().filter { it.boundsInRoot.bottom <= below.top }
        val nearest = above.minBy { abs(it.boundsInRoot.center.x - below.center.x) }
        val focused = onNode(isFocused()).fetchSemanticsNode()
        assertEquals(nearest.boundsInRoot, focused.boundsInRoot, what)
    }

    /** A genre picked on Genres puts focus on the first title it shows; Back returns to Genres, on that genre. */
    @Test
    fun aGenrePickedFocusesItsFirstTitleAndBackReturnsToIt() = runComposeUiTest {
        genres = true
        tab = LibraryTab.GENRES
        libraries()
        onNodeWithText("Drama").requestFocus()
        key(Key.Enter)
        onNode(card("Alpha")).assertIsFocused()
        runOnIdle { back.backCompleted() }
        waitForIdle()
        onNodeWithText("Drama").assertIsFocused()
        runOnIdle { assertEquals(LibraryTab.GENRES, tab) }
    }

    /** Going to Genres by its chip and back to Browse forgets the genre: Back then is not the genre's. */
    @Test
    fun leavingBrowseByItsChipForgetsTheGenre() = runComposeUiTest {
        genres = true
        tab = LibraryTab.GENRES
        libraries()
        onNodeWithText("Drama").requestFocus()
        key(Key.Enter)
        onNode(card("Alpha")).assertIsFocused()
        tab = LibraryTab.GENRES
        waitForIdle()
        tab = LibraryTab.BROWSE
        waitForIdle()
        runOnIdle { back.backCompleted() }
        waitForIdle()
        runOnIdle { assertEquals(LibraryTab.BROWSE, tab) }
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /**
     * Libraries' TV layout as the screen composes it: the filter row (the library chip, the tab chips, on Browse its
     * options chips, Refresh), the shown tab's grid of eighteen cards (nothing while not [loaded]), and the screen's
     * focus placement.
     */
    private fun ComposeUiTest.libraries() = setContent {
        TvFrame(back) {
            val memory = rememberFocusMemory()
            val focus = remember { LibrariesFocus(memory) }
            GenrePickFocus(tab, focus, touch = false) { tab = LibraryTab.GENRES }
            // The tab's saved state (its rows' scroll), kept while covered as the navigation keeps a covered screen's.
            val saved = rememberSaveableStateHolder()
            val state = LibrariesUiState(
                load = LibrariesLoad.CONTENT,
                libraries = listOf(MOVIES),
                selected = MOVIES,
                tabs = listOf(LibraryTab.RECOMMENDED, LibraryTab.BROWSE, LibraryTab.COLLECTIONS, LibraryTab.PLAYLISTS) + listOfNotNull(LibraryTab.GENRES.takeIf { genres }),
                tab = tab,
            )
            LibrariesBar(
                tabs = state.tabs,
                tab = tab,
                focus = focus,
                onTab = { tab = it; memory.place(chipKey(it)) },
                picker = { PlezyChip(PICKER, selected = false, onClick = {}) },
                options = if (tab == LibraryTab.BROWSE) {
                    { _ ->
                        PlezyChip(GROUPING, selected = false, onClick = {})
                        PlezyChip(FILTERS, selected = false, onClick = {})
                        PlezyChip(SORT, selected = false, onClick = {})
                    }
                } else {
                    null
                },
                name = PICKER,
                onShuffle = null,
                more = { PlezyIconButton(PlezyIcons.Refresh, "Refresh", onClick = {}) },
            ) {
                if (!covered) saved.SaveableStateProvider(tab) {
                    if (tab == LibraryTab.GENRES) {
                        // Genres' tiles: one picked filters Browse and shows it, as the screen's store does.
                        Row {
                            for (genre in listOf("Comedy", "Drama")) {
                                val key = itemKey("genre/$genre")
                                PlezyButton(genre, { focus.pickGenre(key); tab = LibraryTab.BROWSE }, Modifier.rememberFocus(memory, key))
                            }
                        }
                    } else if (loaded && tab == LibraryTab.RECOMMENDED) {
                        val hub = HubUi("recent", "Recently Added", hubCards, CardShape.POSTER, more = true)
                        HubShelves(listOf(hub), LocalAppearance.current, focus, onOpen = {}, onMenu = { menuFor = it.title }, onViewAll = { covered = true })
                        SideEffect { focus.report(tab, "${hub.id}/${CARDS.first().id}") }
                    } else if (loaded) {
                        PagedItemsGrid(
                            tab = tab,
                            focus = focus,
                            total = CARDS.size,
                            card = CARDS::getOrNull,
                            shape = CardShape.POSTER,
                            appearance = LocalAppearance.current,
                            onMissing = {},
                            onClick = {},
                            onLongClick = {},
                            letters = barLetters,
                            currentLetter = letter,
                            onLetter = { letter = it; null },
                            filterLetter = letter?.takeIf { tab == LibraryTab.BROWSE },
                            onClearLetter = { letter = null; loaded = false },
                        )
                    }
                }
            }
            focus.Restore(state, ready = !covered)
            ItemMenu(menuFor != null, { menuFor = null }, listOf(ItemMenuEntry("Mark as Watched")), probe = "menu", title = menuFor)
        }
    }

    private companion object {
        val MOVIES = MediaLibrary(id = "1", backend = BackendKind.JELLYFIN, title = "Movies", kind = MediaKind.MOVIE, serverId = "s1")
        const val FILTERS = "Filters"
        const val SORT = "Sort"
        const val PICKER = "Films"
        const val GROUPING = "Movies"
        const val LETTER_CONTROL = "Starting with M · Clear"
        val BAR = listOf("#") + ('A'..'Z').map(Char::toString)
        val CARDS = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo", "Foxtrot", "Golf", "Hotel", "India", "Juliet", "Kilo", "Lima", "Mike", "November", "Oscar", "Papa", "Quebec", "Romeo")
            .map { movieCard(it) }
    }
}
