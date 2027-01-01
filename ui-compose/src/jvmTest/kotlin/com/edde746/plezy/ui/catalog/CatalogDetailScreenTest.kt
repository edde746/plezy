package com.edde746.plezy.ui.catalog

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.catalog.CatalogItem
import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogCastMember
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRatingSource
import com.edde746.plezy.presentation.catalog.CatalogDetailLink
import com.edde746.plezy.presentation.catalog.CatalogDetailFact
import com.edde746.plezy.presentation.catalog.CatalogDetailUiState
import com.edde746.plezy.presentation.catalog.CatalogLibraryCopy
import com.edde746.plezy.presentation.catalog.CatalogLibrarySection
import com.edde746.plezy.presentation.catalog.CatalogRelationEntry
import com.edde746.plezy.presentation.catalog.CatalogRequestAction
import com.edde746.plezy.presentation.catalog.CatalogWatchlistAction
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.seerr.SeerrBlock
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.FocusVisibility
import dev.edde746.focus.LocalFocusVisibility
import androidx.compose.ui.semantics.SemanticsProperties
import com.edde746.plezy.ui.navigation.NavigationScaffold
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.test.requestFocus

/** A catalog title's detail over states built here: its action bar, and the D-pad through its sections and library copies. */
@OptIn(ExperimentalTestApi::class)
class CatalogDetailScreenTest {
    private val calls = mutableListOf<String>()
    private val dispatcher = NavigationEventDispatcher()
    private val probe = FocusedProbe()
    private val menu = CatalogMenuState()
    private var covered by mutableStateOf(false)
    private var shown by mutableStateOf<CatalogDetailUiState?>(null)

    /** The related titles stand side by side as far as the page is wide, its own margins aside. */
    @Test
    fun theRelatedTitlesFillThePagesWidth() = runComposeUiTest {
        val relations = listOf("Sicario", "Dune").map { CatalogRelationEntry("Sequel", it, title(it)) }
        detail(FormFactor.TV, state().copy(relations = relations))
        val (first, second) = relations.map { onNode(button(it.text)).fetchSemanticsNode().boundsInRoot }
        assertEquals(first.top, second.top)
        assertTrue(second.left > first.right)
    }

    /** A long press on a card of More like this opens its menu, as on every other catalog card. */
    @Test
    fun aLongPressOnAMoreLikeThisCardOpensItsMenu() = runComposeUiTest {
        detail(FormFactor.HANDHELD, state().copy(related = listOf(title("Sicario"))))
        onNodeWithContentDescription("Sicario").performSemanticsAction(SemanticsActions.OnLongClick)
        assertEquals("Sicario", menu.shown?.item?.title)
    }

    /**
     * On TV the D-pad walks down the detail page in its order: from the actions through the overview, each library copy
     * in the listed order (best quality first), the cast, then the links in the information at the foot; Up from the
     * cast reaches the last copy, and Select on a copy opens it.
     */
    @Test
    fun theDpadWalksEachLibraryCopyThenTheCastThenTheLinks() = runComposeUiTest {
        detail(
            FormFactor.TV,
            state().copy(
                overview = LONG_OVERVIEW,
                links = listOf(CatalogDetailLink(LINK, "https://www.themoviedb.org/movie/329865")),
                library = copies(MOVIES, UHD),
                cast = listOf(CatalogCastMember("Amy Adams", "Louise Banks")),
            ),
        )
        onNodeWithText(T.explore.addToWatchlist).assertIsFocused()
        press(Key.DirectionDown)
        assertEquals("catalogDetail.overview", probe.focused)
        press(Key.DirectionDown)
        onNode(button(MOVIES)).assertIsFocused()
        press(Key.DirectionDown)
        onNode(button(UHD)).assertIsFocused()
        press(Key.DirectionDown)
        assertEquals("catalogDetail.cast.0", probe.focused)
        press(Key.DirectionDown)
        onNode(button(LINK)).assertIsFocused()
        press(Key.DirectionUp)
        assertEquals("catalogDetail.cast.0", probe.focused)
        press(Key.DirectionUp)
        onNode(button(UHD)).assertIsFocused()
        press(Key.DirectionCenter)
        runOnIdle { assertEquals(listOf("copy:$UHD"), calls) }
    }

    /**
     * On TV with nothing below the cast that takes a press (no links), Down from the cast still moves on, to the facts
     * at the foot, the page scrolling to them; Up comes back to the cast.
     */
    @Test
    fun downFromTheCastReachesTheFacts() = runComposeUiTest {
        detail(
            FormFactor.TV,
            state().copy(
                cast = listOf(CatalogCastMember("Amy Adams", "Louise Banks")),
                facts = listOf(CatalogDetailFact("Studios", "FilmNation")),
                crew = listOf(CatalogDetailFact("Director", "Denis Villeneuve")),
            ),
        )
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.cast.0") press(Key.DirectionDown) }
        assertEquals("catalogDetail.cast.0", probe.focused)
        press(Key.DirectionDown)
        assertEquals("catalogDetail.facts", probe.focused)
        onNodeWithText("Denis Villeneuve").assertIsDisplayed()
        press(Key.DirectionUp)
        assertEquals("catalogDetail.cast.0", probe.focused)
    }

    /** On TV, Up from below back onto the actions brings the page back to its top: the tagline and the title show again. */
    @Test
    fun upOntoTheActionsScrollsThePageBackToItsTop() = runComposeUiTest {
        detail(
            FormFactor.TV,
            state().copy(
                tagline = "Why are they here?",
                stats = (1..40).map { "Stat $it" },
                overview = LONG_OVERVIEW,
                cast = listOf(CatalogCastMember("Amy Adams", "Louise Banks")),
            ),
        )
        val top = onNodeWithText("Why are they here?").getBoundsInRoot()
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.cast.0") press(Key.DirectionDown) }
        assertEquals("catalogDetail.cast.0", probe.focused)
        assertNotEquals(top, onNodeWithText("Why are they here?").getBoundsInRoot(), "the page scrolled down")

        repeat(MAX_STEPS) { if (probe.focused !in ACTIONS) press(Key.DirectionUp) }
        assertTrue(probe.focused in ACTIONS, "${probe.focused}")
        assertEquals(top, onNodeWithText("Why are they here?").getBoundsInRoot())
    }

    /**
     * On TV a title only Available has nothing to press in its actions row: the overview is the page's topmost stop, and
     * Up onto it from below brings the page back to its top.
     */
    @Test
    fun upOntoTheOverviewBringsThePageToItsTopWhereNoActionTakesAPress() = runComposeUiTest {
        detail(FormFactor.TV, available().copy(settled = false, overview = LONG_OVERVIEW, library = copies(MOVIES)))
        val top = onNodeWithText("Arrival").getBoundsInRoot()
        runOnIdle { shown = checkNotNull(shown).copy(settled = true) }
        waitForIdle()
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.cast.0") press(Key.DirectionDown) }
        assertNotEquals(top, onNodeWithText("Arrival").getBoundsInRoot(), "the page scrolled down")

        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.overview") press(Key.DirectionUp) }
        assertEquals("catalogDetail.overview", probe.focused)
        assertEquals(top, onNodeWithText("Arrival").getBoundsInRoot())
    }

    /**
     * With an overview that shows whole, the library copy is the topmost stop: Up onto it brings the page back to how it
     * opened, as near its top as shows the copy.
     */
    @Test
    fun upOntoACopyBringsThePageBackToHowItOpenedWhereNothingAboveTakesFocus() = runComposeUiTest {
        detail(FormFactor.TV, available().copy(library = copies(MOVIES)))
        onNode(button(MOVIES)).assertIsFocused()
        val opened = onNodeWithText("Arrival").getBoundsInRoot()
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.cast.0") press(Key.DirectionDown) }
        assertNotEquals(opened, onNodeWithText("Arrival").getBoundsInRoot(), "the page scrolled down")

        press(Key.DirectionUp)
        onNode(button(MOVIES)).assertIsFocused()
        assertEquals(opened, onNodeWithText("Arrival").getBoundsInRoot())
    }

    /**
     * Beside the TV column, Up from the page's topmost stop stays on it, be that the overview or, where it takes no
     * focus, a copy the head leaves at the window's foot.
     */
    @Test
    fun upFromThePagesTopmostStopStaysOnItBesideTheTvColumn() = runComposeUiTest {
        val page = available().copy(stats = (1..40).map { "Stat $it" }, library = copies(MOVIES))
        detail(FormFactor.TV, page.copy(overview = LONG_OVERVIEW), navigation = true)
        repeat(MAX_STEPS) { press(Key.DirectionUp) }
        assertEquals("catalogDetail.overview", probe.focused)

        runOnIdle { shown = page }
        waitForIdle()
        onNode(button(MOVIES)).requestFocus()
        waitForIdle()
        repeat(MAX_STEPS) { press(Key.DirectionUp) }
        assertEquals("catalogDetail.copy.0", probe.focused)
        press(Key.DirectionLeft)
        assertEquals("nav.explore", probe.focused)
    }

    /** A title only Available, with a cast and a background long enough to scroll its head away. */
    private fun available() = state().copy(
        watchlist = null,
        request = CatalogRequestAction(329865, "Arrival", SeerrBlock.AVAILABLE),
        hasTrailer = false,
        cast = listOf(CatalogCastMember("Amy Adams", "Louise Banks")),
    )

    /**
     * With focus not showing (a mouse's), focus handed to a control still in view, as a sheet closing does, leaves a
     * scrolled page where it is.
     */
    @Test
    fun focusHandedBackUnshownKeepsAScrolledPageInPlace() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(overview = LONG_OVERVIEW), focusShown = false)
        onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 100f) }
        waitForIdle()
        val scrolled = onNodeWithText("Arrival").getBoundsInRoot()
        onNodeWithText(T.seerr.request).requestFocus()
        waitForIdle()
        onNodeWithText(T.seerr.request).assertIsFocused()
        assertEquals(scrolled, onNodeWithText("Arrival").getBoundsInRoot())
    }

    /** Two characters of one name and role (an anime's supporting cast) each have their card. */
    @Test
    fun aCastWithARepeatedNameShowsEveryMember() = runComposeUiTest {
        detail(FormFactor.HANDHELD, state().copy(cast = List(2) { CatalogCastMember("Guard", "Supporting") }))
        onAllNodesWithText("Guard").assertCountEquals(2)
    }

    /** On TV a press opens a long overview whole in a sheet, its text focused, and Down scrolls through it. */
    @Test
    fun aLongOverviewOpensInASheetThatDownScrollsOnTv() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(overview = LONG_OVERVIEW))
        press(Key.DirectionDown)
        assertEquals("catalogDetail.overview", probe.focused)
        press(Key.DirectionCenter)
        val text = onNode(hasText(LONG_OVERVIEW) and isFocused() and !hasClickAction())
        val top = text.fetchSemanticsNode().positionInRoot.y
        press(Key.DirectionDown)
        text.assertIsFocused()
        assertTrue(text.fetchSemanticsNode().positionInRoot.y < top, "Down scrolls the overview")
    }

    /** An overview that shows whole is plain text: it takes no press, and the D-pad passes it. */
    @Test
    fun anOverviewThatFitsTakesNoFocusOrPress() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(library = copies(MOVIES)))
        onNode(hasText("Linguist", substring = true) and hasClickAction()).assertDoesNotExist()
        press(Key.DirectionDown)
        onNode(button(MOVIES)).assertIsFocused()
    }

    /** With nothing after it that takes focus, Down from the cast still reaches a short background at the page's foot. */
    @Test
    fun downFromTheCastReachesABackgroundThatFits() = runComposeUiTest {
        detail(
            FormFactor.TV,
            state().copy(
                cast = listOf(CatalogCastMember("Amy Adams", "Louise Banks")),
                ratings = listOf(MediaRatingSource("imdb", 8.6)),
                background = "First line\nLast line",
            ),
        )
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.cast.0") press(Key.DirectionDown) }
        press(Key.DirectionDown)
        assertEquals("catalogDetail.background", probe.focused)
        val text = onNode(hasText("Last line", substring = true))
        text.assertHasNoClickAction()
        assertTrue(text.fetchSemanticsNode().let { it.boundsInRoot.height == it.size.height.toFloat() }, "the background shows whole")
        press(Key.DirectionUp)
        assertEquals("catalogDetail.cast.0", probe.focused)
    }

    /** A later lookup that adds a copy before the focused one and re-sorts the list leaves focus on the same copy. */
    @Test
    fun focusStaysOnTheSameCopyWhenTheCopiesAreMergedAgain() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(library = copies(MOVIES, UHD)))
        repeat(MAX_STEPS) { if (probe.focused != "catalogDetail.copy.1") press(Key.DirectionDown) }
        onNode(button(UHD)).assertIsFocused()
        runOnIdle { shown = checkNotNull(shown).copy(library = copies(ANIME, UHD, MOVIES)) }
        waitForIdle()
        onNode(button(UHD)).assertIsFocused()
        assertEquals("catalogDetail.copy.1", probe.focused)
        runOnIdle { shown = checkNotNull(shown).copy(library = copies(ANIME, MOVIES, UHD)) }
        waitForIdle()
        onNode(button(UHD)).assertIsFocused()
        assertEquals("catalogDetail.copy.2", probe.focused)
    }

    /** On TV focus starts on the first action (Watchlist); Right walks to Request and Watch trailer, which act. */
    @Test
    fun focusStartsOnTheActionRowWhichActs() = runComposeUiTest {
        detail(FormFactor.TV, state())
        onNodeWithText(T.explore.addToWatchlist).assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        onNodeWithText(T.seerr.request).assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        onNode(hasContentDescription(T.explore.detail.watchTrailer)).performClick()
        onNodeWithText(T.explore.addToWatchlist).performClick()
        runOnIdle { assertEquals(listOf("request", "trailer", "watchlist"), calls) }
    }

    /**
     * Until the detail has settled the page shows its title alone, nothing that the detail's lines, actions or sections
     * would push along; then they come in together, under the title where it was, focus on the first action.
     */
    @Test
    fun thePageComesInWholeOnceTheDetailHasSettled() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(settled = false, facts = listOf(CatalogDetailFact("Studios", "FilmNation"))))
        val title = onNodeWithText("Arrival").getBoundsInRoot()
        for (line in listOf("2016 • 1h 56m", T.explore.addToWatchlist, "Linguist Louise Banks leads an elite team.", "FilmNation")) {
            onAllNodesWithText(line).assertCountEquals(0)
        }
        runOnIdle { shown = checkNotNull(shown).copy(settled = true) }
        waitForIdle()
        onNodeWithText(T.explore.addToWatchlist).assertIsFocused()
        onNodeWithText("FilmNation").assertExists()
        assertEquals(title, onNodeWithText("Arrival").getBoundsInRoot())
    }

    /**
     * Request turns into what a request makes it (Requested, Processing, Available) as a status label, not a button
     * that takes no press, and keeps its width doing so, so the actions beside it stay put.
     */
    @Test
    fun requestTurnsIntoAStatusLabelOfItsWidth() = runComposeUiTest {
        detail(FormFactor.HANDHELD, state().copy(stats = emptyList()))
        val request = bounds(T.seerr.request)
        val watchlist = bounds(T.explore.addToWatchlist)
        val trailer = onNode(hasContentDescription(T.explore.detail.watchTrailer)).getBoundsInRoot()
        for (block in listOf(SeerrBlock.REQUESTED, SeerrBlock.PROCESSING, SeerrBlock.AVAILABLE)) {
            runOnIdle { shown = checkNotNull(shown).copy(request = CatalogRequestAction(329865, "Arrival", block)) }
            waitForIdle()
            onNode(button(block.label)).assertDoesNotExist()
            val now = onNode(hasText(block.label)).getBoundsInRoot()
            assertEquals(request.left, now.left, "${block.label}'s left")
            assertEquals(request.right, now.right, "${block.label}'s right")
            assertEquals(watchlist.left, bounds(T.explore.addToWatchlist).left, "Watchlist's left beside ${block.label}")
            assertEquals(trailer.left, onNode(hasContentDescription(T.explore.detail.watchTrailer)).getBoundsInRoot().left, "Watch trailer's left beside ${block.label}")
        }
    }

    /** The store's message shows at the foot and is reported shown once it has been up. */
    @Test
    fun theMessageShows() = runComposeUiTest {
        detail(FormFactor.HANDHELD, state(message = T.explore.detail.trailerUnavailable))
        onNodeWithText(T.explore.detail.trailerUnavailable).assertExists()
    }

    /** On TV the overview's words start where the title's do, its press highlight reaching past them. */
    @Test
    fun theOverviewLinesUpWithTheTitleOnTv() = runComposeUiTest {
        detail(FormFactor.TV, state())
        val title = onNodeWithText("Arrival").getBoundsInRoot()
        val words = onNodeWithText("Linguist Louise Banks leads an elite team.", useUnmergedTree = true).getBoundsInRoot()
        assertEquals(title.left, words.left, "the overview's left edge")
    }

    /**
     * On a touch screen focus coming back to the page (a sheet over it closing, as after a request) lands on nothing
     * that scrolls it: the page stays where it was, its title on screen, and the cast below the fold takes no focus.
     */
    @Test
    fun aTouchScreenPageKeepsItsPlaceWhenFocusComesBack() = runComposeUiTest {
        val cast = (1..6).map { CatalogCastMember(name = "Actor $it", secondary = "Role $it") }
        // Enough stats above the cast to put it below the window, and nothing above it that takes the focus first.
        val stats = (1..120).map { "Stat $it" }
        detail(FormFactor.HANDHELD, state().copy(watchlist = null, request = null, hasTrailer = false, overview = null, stats = stats, cast = cast), touch = true)
        val title = onNodeWithText("Arrival").getBoundsInRoot()
        // Android hands a window focus back as a move down from its top.
        runOnIdle { focus.moveFocus(FocusDirection.Down) }
        waitForIdle()
        assertEquals(null, probe.focused)
        assertEquals(title, onNodeWithText("Arrival").getBoundsInRoot())
    }

    /**
     * On TV a title already requested opens with focus on the first action that takes a press, never on its status;
     * Request turning into Requested under the focus (a request sent from the sheet) hands it on the same way.
     */
    @Test
    fun focusStartsPastADisabledRequest() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(watchlist = null, request = CatalogRequestAction(329865, "Arrival", SeerrBlock.REQUESTED)))
        onNode(hasContentDescription(T.explore.detail.watchTrailer)).assertIsFocused()
        runOnIdle { shown = checkNotNull(shown).copy(request = CatalogRequestAction(329865, "Arrival")) }
        press(Key.DirectionLeft)
        onNodeWithText(T.seerr.request).assertIsFocused()
        runOnIdle { shown = checkNotNull(shown).copy(request = CatalogRequestAction(329865, "Arrival", SeerrBlock.REQUESTED)) }
        waitForIdle()
        onNode(hasContentDescription(T.explore.detail.watchTrailer)).assertIsFocused()
    }

    /**
     * On TV the page a copy, or a player, covered comes back with focus where it was; a request sent from it then still
     * hands focus from Request on to the next action.
     */
    @Test
    fun focusComesBackToTheControlThePageWasLeftFrom() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(watchlist = null, library = copies(MOVIES, UHD)))
        onNode(button(UHD)).requestFocus()
        leaveAndComeBack()
        onNode(button(UHD)).assertIsFocused()

        onNodeWithText(T.seerr.request).requestFocus()
        leaveAndComeBack()
        onNodeWithText(T.seerr.request).assertIsFocused()
        runOnIdle { shown = checkNotNull(shown).copy(request = CatalogRequestAction(329865, "Arrival", SeerrBlock.REQUESTED)) }
        waitForIdle()
        onNode(hasContentDescription(T.explore.detail.watchTrailer)).assertIsFocused()
    }

    /** Request sent elsewhere while the page is covered: it comes back with focus on the next action. */
    @Test
    fun aRequestGoneWhileThePageWasCoveredHandsFocusOn() = runComposeUiTest {
        detail(FormFactor.TV, state().copy(watchlist = null))
        onNodeWithText(T.seerr.request).assertIsFocused()
        leaveAndComeBack { shown = checkNotNull(shown).copy(request = CatalogRequestAction(329865, "Arrival", SeerrBlock.REQUESTED)) }
        onNode(hasContentDescription(T.explore.detail.watchTrailer)).assertIsFocused()
    }

    private fun ComposeUiTest.leaveAndComeBack(meanwhile: () -> Unit = {}) {
        covered = true
        waitForIdle()
        onNodeWithText("Arrival").assertDoesNotExist()
        meanwhile()
        covered = false
        waitForIdle()
    }

    /** On TV a title whose actions take no press opens with focus on its first library copy, once the copies are in. */
    @Test
    fun focusStartsOnTheFirstCopyWhereNoActionTakesAPress() = runComposeUiTest {
        val available = state().copy(watchlist = null, request = CatalogRequestAction(329865, "Arrival", SeerrBlock.AVAILABLE), hasTrailer = false)
        detail(FormFactor.TV, available.copy(library = CatalogLibrarySection.Checking))
        runOnIdle { shown = available.copy(library = copies(MOVIES, UHD)) }
        waitForIdle()
        onNode(button(MOVIES)).assertIsFocused()
    }

    /**
     * The Ratings section names each score's source as people know it (Rotten Tomatoes' two panels, IMDb), never by
     * its key, and writes the score as that source does; a tracker's score for a source the title already carries
     * shows once.
     */
    @Test
    fun theRatingsNameTheirSourcesAndShowEachOnce() = runComposeUiTest {
        val critics = MediaRatingSource("rottenTomatoesCritic", 9.5)
        val audience = MediaRatingSource("rottenTomatoesAudience", 9.2)
        val imdb = MediaRatingSource("imdb", 8.6)
        detail(FormFactor.HANDHELD, state().copy(ratings = listOf(imdb), communityRatings = listOf(critics, audience, imdb)))
        onNodeWithText("rottenTomatoes", substring = true).assertDoesNotExist()
        onNodeWithContentDescription("${T.common.ratingSource.rottenTomatoesCritic} 95%").assertExists()
        onNodeWithContentDescription("${T.common.ratingSource.rottenTomatoesAudience} 92%").assertExists()
        onAllNodesWithContentDescription("${T.common.ratingSource.imdb} 8.6").assertCountEquals(1)
    }

    /** A logo on a page with no picture starts under Back's row, never under the bar or Back. */
    @Test
    fun aLogoWithoutAPictureStaysClearOfBack() = runComposeUiTest {
        detail(FormFactor.HANDHELD, state().copy(item = state().item.copy(logoUrl = "/logo.png")))
        val logo = onAllNodesWithContentDescription("Arrival").onFirst().getBoundsInRoot()
        assertTrue(logo.top >= 68.dp, "the logo's top at ${logo.top}")
    }

    private fun state(message: String? = null) = CatalogDetailUiState(
        item = CatalogItem(CatalogSourceId.TRAKT, MediaKind.MOVIE, "Arrival", CatalogItemIds(tmdb = 329865)),
        tagline = null,
        title = "Arrival",
        metaLine = "2016 • 1h 56m",
        genres = "Drama • Science Fiction",
        watchlist = CatalogWatchlistAction(onWatchlist = false, label = T.explore.addToWatchlist),
        request = CatalogRequestAction(329865, "Arrival"),
        hasTrailer = true,
        settled = true,
        stats = listOf("7.6", T.explore.badge.available),
        overview = "Linguist Louise Banks leads an elite team.",
        background = null,
        facts = emptyList(),
        recommenders = emptyList(),
        ratings = emptyList(),
        communityRatings = emptyList(),
        schedule = emptyList(),
        crew = emptyList(),
        tags = null,
        watchOnLinks = emptyList(),
        links = emptyList(),
        library = CatalogLibrarySection.NotInLibrary,
        castTitle = T.explore.cast,
        cast = emptyList(),
        relations = emptyList(),
        related = emptyList(),
        message = message,
    )

    private lateinit var focus: FocusManager

    private fun ComposeUiTest.detail(formFactor: FormFactor, state: CatalogDetailUiState, touch: Boolean = false, focusShown: Boolean = true, navigation: Boolean = false) {
        val visibility = FocusVisibility(focusShown)
        shown = state
        setContent {
            focus = LocalFocusManager.current
            val inputModes = LocalInputModeManager.current
            if (touch) SideEffect { inputModes.requestInputMode(InputMode.Touch) }
            val owner = remember { backOwner(dispatcher) }
            val size = if (formFactor == FormFactor.TV) DpSize(960.dp, 540.dp) else DpSize(411.dp, 900.dp)
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppearance provides Appearance.of(AppearanceSettings(), formFactor, supporterUnlocked = false),
                LocalLayoutProbe provides probe,
                LocalFocusVisibility provides visibility,
            ) {
                PlezyTheme {
                    Box(Modifier.size(size)) {
                        AdaptiveLayout(formFactor, Modifier.arrowKeyFocus()) {
                            OverlayHostBox {
                                val saved = rememberSaveableStateHolder()
                                NavigationScaffold(TopLevelDestination.entries, TopLevelDestination.EXPLORE, onSelect = {}, showNavigation = navigation) {
                                    if (!covered) saved.SaveableStateProvider("page") { CatalogDetailContent(checkNotNull(shown), intents(), menu = menu) }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun title(name: String) = CatalogItem(CatalogSourceId.TRAKT, MediaKind.MOVIE, name, CatalogItemIds(tmdb = name.hashCode()))

    /** The pressable element showing [text]. */
    private fun button(text: String): SemanticsMatcher = hasText(text) and hasClickAction()

    /** The bounds of the button showing [text]. */
    private fun ComposeUiTest.bounds(text: String): DpRect = onNode(button(text)).getBoundsInRoot()

    /** The title in the libraries named [titles], in that order, each on its own server. */
    private fun copies(vararg titles: String) = CatalogLibrarySection.Copies(
        titles.map { title ->
            val item = MediaItem(id = "arrival", backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = "Arrival", serverId = title)
            CatalogLibraryCopy(key = item.globalKey, item = item, backend = BackendKind.JELLYFIN, title = title, subtitle = null, libraryKind = MediaKind.MOVIE)
        },
        uncheckedNote = null,
    )

    private fun intents() = CatalogDetailIntents(
        toggleWatchlist = { calls += "watchlist" },
        request = { calls += "request" },
        playTrailer = { calls += "trailer" },
        openLink = { calls += "link:$it" },
        revealSpoilerTags = { calls += "spoilers" },
        messageShown = { calls += "messageShown" },
        openItem = { calls += "open:${it.title}" },
        openCopy = { calls += "copy:${it.title}" },
        openPerson = { calls += "person:${it.personId}" },
        back = null,
    )

    private companion object {
        const val LINK = "Open on TMDB"
        const val MOVIES = "Movies"
        const val UHD = "4K Movies"
        const val ANIME = "Anime"
        val LONG_OVERVIEW = (1..80).joinToString("\n") { "Line $it of the plot" }

        /** More presses than any walk here takes. */
        const val MAX_STEPS = 10
        val ACTIONS = setOf("catalogDetail.watchlist", "catalogDetail.request")
    }
}
