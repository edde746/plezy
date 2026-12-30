package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.withKeyDown
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaRole
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.playback.session.PlayRequest
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.components.LocalOpenRoute
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.menu.MediaMenuHost
import com.edde746.plezy.ui.menu.MenuAnchor
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.probe.layoutProbe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The TV detail under the remote: the action row's buttons and their order, where Up and Down from it go, ⋮ and a
 * season's menu being the shared media menu, an episode card and an extra playing, an extra's menu, and Back after a
 * child screen leaves.
 */
@OptIn(ExperimentalTestApi::class)
class DetailTvFocusTest {
    private val probe = FocusedProbe()

    @Test
    fun aMoviesActionRowRunsPlayVersionsTrailerDownloadWatchedThenMore() = runComposeUiTest {
        detail(DetailFixture.movie(tv = true))
        assertEquals("detail.play", probe.focused)
        assertEquals(listOf("detail.versions", "detail.trailer", "detail.download", "detail.watched", "detail.more"), walk(Key.DirectionRight, 5))
    }

    @Test
    fun aShowsActionRowShufflesAndHasNoVersions() = runComposeUiTest {
        detail(DetailFixture.show(tv = true))
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        assertEquals("detail.play", probe.focused)
        assertEquals(listOf("detail.shuffle", "detail.download", "detail.watched", "detail.more"), walk(Key.DirectionRight, 4))
    }

    @Test
    fun upFromPlayReachesTheTitleBlockAndDownTheFirstSectionBelow() = runComposeUiTest {
        detail(DetailFixture.movie(tv = true))
        press(Key.DirectionUp)
        assertEquals("detail.overviewMore", probe.focused)
        press(Key.DirectionDown)
        assertEquals("detail.play", probe.focused)
        press(Key.DirectionDown)
        assertEquals("detail.extra.0", probe.focused)
    }

    @Test
    fun moreOpensTheSharedMediaMenuOfTheItemWithoutWhatTheRowShows() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = true)
        detail(fixture)
        val row = walk(Key.DirectionRight, 5)
        assertEquals("detail.more", probe.focused)
        assertTrue("detail.trailer" in row && "detail.watched" in row, "$row")
        press(Key.DirectionCenter)
        val menu = checkNotNull(fixture.menu.menu.value) { "More opened no menu" }
        assertTrue("Arrival" in menu.title, menu.title)
        // The row's trailer and watched buttons: the menu leaves them out.
        val entries = menu.entries.map { it.label }
        assertTrue(entries.isNotEmpty(), "$entries")
        assertFalse(T.tooltips.playTrailer in entries, "$entries")
        assertFalse(T.mediaMenu.markAsWatched in entries, "$entries")
    }

    @Test
    fun theSeasonChipsMenuKeyAndHeldSelectOpenTheSeasonsMenu() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true)
        detail(fixture)
        onNode(episode("1. Episode 1")).assertIsFocused()
        press(Key.DirectionUp)
        assertEquals("detail.season.0", probe.focused)

        onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        waitForIdle()
        assertSeasonMenu(fixture)
        runOnIdle { fixture.menu.dismiss() }

        onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        mainClock.advanceTimeBy(1_000)
        onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        waitForIdle()
        assertSeasonMenu(fixture)
    }

    @Test
    fun anEpisodeCardPlaysTheEpisode() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true)
        detail(fixture)
        press(Key.DirectionRight)
        onNode(episode("2. Episode 2")).assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals(listOf("s1e2"), fixture.plays.map { (it as PlayRequest.Item).itemId })
    }

    @Test
    fun anEpisodeCardShowsTheEpisodesOwnNumberWhenEarlierEpisodesAreMissing() = runComposeUiTest {
        detail(DetailFixture.show(tv = true, firstEpisode = 2))
        onNode(episode("2. Episode 2")).assert(hasText("2"))
        onNode(episode("3. Episode 3")).assert(hasText("3"))
    }

    @Test
    fun theCastFollowsTheExtrasAndAnExtraPlaysOnSelectAndOpensItsMenuOnTheMenuKeyAndAHeldSelect() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = true)
        detail(fixture)
        assertEquals(listOf("detail.extra.0", "detail.cast.0"), walk(Key.DirectionDown, 2))
        onNodeWithText(T.discover.extras).assertExists()
        press(Key.DirectionUp)
        assertEquals("detail.extra.0", probe.focused)

        press(Key.DirectionCenter)
        assertEquals(listOf("trailer"), fixture.plays.map { (it as PlayRequest.Item).itemId })

        onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        waitForIdle()
        assertExtraMenu(fixture)
        runOnIdle { fixture.menu.dismiss() }

        onRoot().performKeyInput { keyDown(Key.DirectionCenter) }
        mainClock.advanceTimeBy(1_000)
        onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
        waitForIdle()
        assertExtraMenu(fixture)
        assertEquals(1, fixture.plays.size, "the held Select also played the extra")
    }

    /**
     * A child screen that leaves as Back goes down: the release that follows, in the detail's first frames, is not a
     * second Back; a Back after that leaves the detail. The system's Back acts on the release, as Android's does.
     */
    @Test
    fun theBackReleaseThatLeftAChildIsIgnoredAndTheNextBackLeaves() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = true)
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    Box(
                        Modifier.fillMaxSize().onKeyEvent { event ->
                            (event.key == Key.Back && event.type == KeyEventType.KeyUp).also { if (it) fixture.navigator.back() }
                        },
                    ) {
                        val stack by fixture.navigator.backStack.collectAsState()
                        if (stack.last() == fixture.route) {
                            val state by fixture.store.state.collectAsState()
                            DetailContent(state, fixture.intents)
                        } else {
                            ChildScreen { fixture.navigator.back() }
                        }
                    }
                }
            }
        }
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        assertEquals("detail.cast.0", probe.focused)
        press(Key.DirectionCenter)
        assertTrue(fixture.navigator.current is Route.Person, "the cast card opened ${fixture.navigator.current}")
        assertEquals("child", probe.focused)

        mainClock.autoAdvance = false
        onRoot().performKeyInput { keyDown(Key.Back) }
        assertEquals(fixture.route, fixture.navigator.current)
        // The detail shows again, and focus comes back into it a frame later.
        mainClock.advanceTimeByFrame()
        mainClock.advanceTimeByFrame()
        assertTrue(probe.focused.orEmpty().startsWith("detail."), "focus is on ${probe.focused}, not in the detail")
        onRoot().performKeyInput { keyUp(Key.Back) }
        assertEquals(fixture.route, fixture.navigator.current, "the release that left the child also left the detail")

        mainClock.autoAdvance = true
        press(Key.Back)
        assertEquals(Route.Home, fixture.navigator.current)
    }

    /**
     * Each director with a page is a stop under the cast, Left and Right between them past one without; Select opens
     * their titles, and Back comes back to them.
     */
    @Test
    fun eachDirectorOpensTheirTitlesAndBackComesBackToThem() = runComposeUiTest {
        val directors = listOf(MediaRole("d1", "Denis Villeneuve"), MediaRole(null, "Nobody"), MediaRole("d2", "Jane Doe"))
        val fixture = DetailFixture.movie(tv = true, directors = directors)
        setContent {
            val stack by fixture.navigator.backStack.collectAsState()
            CompositionLocalProvider(LocalLayoutProbe provides probe, LocalOpenRoute provides { fixture.navigator.navigate(it) }) {
                TvFrame(onView = { stack.last() == fixture.route }) {
                    val saved = rememberSaveableStateHolder()
                    if (stack.last() == fixture.route) {
                        saved.SaveableStateProvider("detail") {
                            val state by fixture.store.state.collectAsState()
                            DetailContent(state, fixture.intents)
                        }
                    }
                }
            }
        }
        waitForIdle()
        assertEquals(listOf("detail.extra.0", "detail.cast.0", "detail.info.0"), walk(Key.DirectionDown, 3))
        assertEquals(listOf("detail.info.2", "detail.info.2"), walk(Key.DirectionRight, 2))
        assertEquals(listOf("detail.info.0", "detail.info.0"), walk(Key.DirectionLeft, 2))
        press(Key.DirectionDown)
        assertEquals("detail.info.0", probe.focused)
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        assertEquals(Route.Person(ServerId(DetailFixture.SERVER), "d2", "Jane Doe"), fixture.navigator.current)

        runOnIdle { fixture.navigator.back() }
        waitForIdle()
        assertEquals("detail.info.2", probe.focused)
    }

    /**
     * While the server can't be used, the cast and the director open nothing, and Down and Up still pass the cast and the
     * information; once the server is back they open their pages again. The server going or coming while the information
     * has focus leaves the focus there.
     */
    @Test
    fun withoutItsServerTheCastAndTheDirectorOpenNothingAndFocusStillPassesThem() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = true, directors = listOf(MediaRole("d1", "Denis Villeneuve")))
        fixture.serverUsable.value = false
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe, LocalOpenRoute provides { fixture.navigator.navigate(it) }) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(state, fixture.intents)
                }
            }
        }
        waitForIdle()
        assertEquals(listOf("detail.extra.0", "detail.cast.0", "detail.info"), walk(Key.DirectionDown, 3))
        assertEquals(listOf("detail.cast.0", "detail.extra.0"), walk(Key.DirectionUp, 2))
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(fixture.route, fixture.navigator.current, "the cast card opened nothing")

        runOnIdle { fixture.serverUsable.value = true }
        waitForIdle()
        assertEquals(listOf("detail.info.0"), walk(Key.DirectionDown, 1))
        press(Key.DirectionCenter)
        assertEquals(Route.Person(ServerId(DetailFixture.SERVER), "d1", "Denis Villeneuve"), fixture.navigator.current)
        runOnIdle { fixture.navigator.back() }
        waitForIdle()
        assertEquals("detail.info.0", probe.focused)

        runOnIdle { fixture.serverUsable.value = false }
        waitForIdle()
        assertEquals("detail.info", probe.focused, "focus stays on the information")
        runOnIdle { fixture.serverUsable.value = true }
        waitForIdle()
        assertEquals("detail.info.0", probe.focused, "focus goes back to the name")

        assertEquals(listOf("detail.cast.0"), walk(Key.DirectionUp, 1))
        press(Key.DirectionCenter)
        assertTrue(fixture.navigator.current is Route.Person, "the cast card opened ${fixture.navigator.current}")
    }

    /** Down from any card of the rail above the information, however far along it, lands on the first director. */
    @Test
    fun downFromAnyCardOfTheLastRailLandsOnTheFirstDirector() {
        val cast = List(8) { MediaRole(id = "p$it", tag = "Actor Number $it", role = "Part $it") }
        val similar = List(12) { DetailFixture.item("m$it", MediaKind.MOVIE, "Movie $it") }
        val hub = MediaHub("similar", "More Like This", "movie", similar, serverId = DetailFixture.SERVER)
        val directors = listOf(MediaRole("d1", "Denis Villeneuve"), MediaRole("d2", "Jane Doe"))
        // The cast is the last rail where there is one, else the related hub.
        for (rail in listOf(DetailFixture.movie(tv = true, directors = directors, cast = cast), DetailFixture.movie(tv = true, directors = directors, cast = emptyList(), related = listOf(hub)))) {
            for (card in listOf(0, 3, 7)) runComposeUiTest {
                setContent {
                    CompositionLocalProvider(LocalLayoutProbe provides probe, LocalOpenRoute provides {}) {
                        TvFrame {
                            val state by rail.store.state.collectAsState()
                            DetailContent(state, rail.intents)
                        }
                    }
                }
                waitForIdle()
                walk(Key.DirectionDown, 2)
                walk(Key.DirectionRight, card)
                press(Key.DirectionDown)
                assertEquals("detail.info.0", probe.focused, "Down from card $card")
            }
        }
    }

    /** Back from a related hub's View All grid gives focus back to the hub's View All card. */
    @Test
    fun backFromARelatedHubsViewAllFocusesItsViewAll() = runComposeUiTest {
        val similar = (1..3).map { DetailFixture.item("m$it", MediaKind.MOVIE, "Movie $it") }
        val hub = MediaHub("similar", "More Like This", "movie", similar, more = true, serverId = DetailFixture.SERVER)
        val fixture = DetailFixture.movie(tv = true, related = listOf(hub))
        setContent {
            val stack by fixture.navigator.backStack.collectAsState()
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame(onView = { stack.last() == fixture.route }) {
                    // The detail leaves while the grid covers it, its saved state kept, as the navigation does.
                    val saved = rememberSaveableStateHolder()
                    if (stack.last() == fixture.route) {
                        saved.SaveableStateProvider("detail") {
                            val state by fixture.store.state.collectAsState()
                            DetailContent(state, fixture.intents)
                        }
                    }
                }
            }
        }
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        repeat(3) { press(Key.DirectionRight) }
        assertTrue(probe.focused.orEmpty().endsWith(".viewAll.card"), "focus is on ${probe.focused}, not View All")
        press(Key.DirectionCenter)
        assertTrue(fixture.navigator.current is Route.HubDetail, "View All opened ${fixture.navigator.current}")

        runOnIdle { fixture.navigator.back() }
        waitForIdle()
        assertTrue(probe.focused.orEmpty().endsWith(".viewAll.card"), "focus came back to ${probe.focused}, not View All")
    }

    /** The last section focused rests at the top under the title's line, as every section does: those above it are gone. */
    @Test
    fun theInformationFocusedRestsUnderTheTitlesLineWithNothingAboveItShowing() = runComposeUiTest {
        val similar = (1..3).map { DetailFixture.item("m$it", MediaKind.MOVIE, "Movie $it") }
        val hub = MediaHub("similar", "More Like This", "movie", similar, serverId = DetailFixture.SERVER)
        detail(DetailFixture.movie(tv = true, related = listOf(hub)))
        assertEquals("detail.info", walk(Key.DirectionDown, 4).last())
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val studio = onNodeWithText("Paramount").getBoundsInRoot()
        assertTrue(studio.top >= TitleBand, "the information starts at ${studio.top}, under the title's line ($TitleBand)")
        assertNothingShowsUnderTheTitle(hasContentDescription("Amy Adams", substring = true), "the cast")
        assertNothingShowsUnderTheTitle(hasContentDescription("Movie 1"), "More Like This")
    }

    /** The information's words start at the cast heading's leading edge; only its focus ring reaches past them. */
    @Test
    fun theInformationsWordsLineUpWithTheCastHeading() = runComposeUiTest {
        detail(DetailFixture.movie(tv = true))
        repeat(6) { if (probe.focused != "detail.cast.0") press(Key.DirectionDown) }
        assertEquals("detail.cast.0", probe.focused)
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val heading = onNodeWithText(T.discover.cast).getBoundsInRoot()
        press(Key.DirectionDown)
        assertEquals("detail.info", probe.focused)
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val studio = onNodeWithText("Paramount").getBoundsInRoot()
        assertEquals(heading.left, studio.left, "the studio's left edge")
    }

    /** A related hub focused rests at the top under the title's line, its posters whole, the extras above it gone. */
    @Test
    fun aRelatedHubFocusedRestsUnderTheTitlesLineWithItsPostersWholeAndNothingAboveItShowing() = runComposeUiTest {
        val similar = (1..3).map { DetailFixture.item("m$it", MediaKind.MOVIE, "Movie $it") }
        val hub = MediaHub("similar", "More Like This", "movie", similar, serverId = DetailFixture.SERVER)
        detail(DetailFixture.movie(tv = true, related = listOf(hub)))
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        val poster = onNode(hasContentDescription("Movie 1") and hasClickAction())
        poster.assertIsFocused()
        mainClock.advanceTimeBy(1_000)
        waitForIdle()
        val heading = onNodeWithText("More Like This").getBoundsInRoot()
        assertTrue(heading.top >= TitleBand, "More Like This starts at ${heading.top}, under the title's line ($TitleBand)")
        val posterTop = poster.getBoundsInRoot().top
        assertTrue(posterTop >= TitleBand, "the first poster starts at $posterTop, under the title's line ($TitleBand)")
        assertNothingShowsUnderTheTitle(hasText("Trailer"), "the extras")
    }

    /**
     * A movie's action row is laid out unseen until its buttons are known, its sections until the page is ready: nothing
     * of them is shown, read out or reachable by the remote. The row then shows whole with Play focused, ahead of the
     * sections, which come in under it without moving it.
     */
    @Test
    fun aMoviesActionsShowWithPlayFocusedAheadOfItsSectionsWhichComeInWithoutMovingThem() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = true)
        val actionsReady = mutableStateOf(false)
        val ready = mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    val shown = state.copy(actionsReady = state.actionsReady && actionsReady.value, ready = state.ready && ready.value)
                    DetailContent(shown, fixture.intents)
                }
            }
        }
        waitForIdle()
        onAllNodesWithText(T.discover.extras).assertCountEquals(0)
        val trailerButton = hasContentDescription(T.tooltips.playTrailer) and hasClickAction()
        onAllNodes(trailerButton).assertCountEquals(0)
        repeat(3) { press(Key.DirectionDown) }
        assertTrue(probe.focused == null || probe.focused == "detail.overviewMore", "focus reached ${probe.focused} before the actions showed")

        actionsReady.value = true
        waitForIdle()
        // Focus left on the overview's More by the presses above stays there; Down from it reaches Play.
        if (probe.focused == "detail.overviewMore") press(Key.DirectionDown)
        assertEquals("detail.play", probe.focused)
        val trailer = onNode(trailerButton).getBoundsInRoot()
        onAllNodesWithText(T.discover.extras).assertCountEquals(0)

        ready.value = true
        waitForIdle()
        onNodeWithText(T.discover.extras).assertExists()
        assertEquals(trailer, onNode(trailerButton).getBoundsInRoot())
        assertEquals("detail.play", probe.focused)
    }

    /**
     * A show's focus starts on its episodes, so its page opens resting there: once ready, its season chips come in at
     * their resting place under the title's line, its first episode focused, and the page doesn't move after.
     */
    @Test
    fun aShowsSeasonsComeInAtTheirRestingPlaceAndThePageHoldsStill() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true)
        val ready = mutableStateOf(false)
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(state.copy(ready = state.ready && ready.value), fixture.intents)
                }
            }
        }
        waitForIdle()
        onAllNodesWithText("Season 1").assertCountEquals(0)

        mainClock.autoAdvance = false
        ready.value = true
        mainClock.advanceTimeByFrame()
        val first = onNode(hasText("Season 1") and hasClickAction()).getBoundsInRoot().top
        mainClock.advanceTimeBy(1_000)
        val settled = onNode(hasText("Season 1") and hasClickAction()).getBoundsInRoot().top
        assertEquals(settled, first, "the season chips came in at $first and moved to $settled")
        assertTrue(settled >= TitleBand && settled <= TitleBand * 2, "the season chips rest at $settled, not under the title's line ($TitleBand)")
        onNode(episode("1. Episode 1")).assertIsFocused()
    }

    /**
     * A show's page opens on its episodes while its related hubs still load. They come in below, with what lies under
     * them, without moving the episodes or the focus.
     */
    @Test
    fun aShowOpensOnItsEpisodesAheadOfItsRelatedHubsWhichComeInBelow() = runComposeUiTest {
        val similar = (1..3).map { DetailFixture.item("m$it", MediaKind.SHOW, "Show $it") }
        val fixture = DetailFixture.show(tv = true, related = listOf(MediaHub("similar", "More Like This", "show", similar, serverId = DetailFixture.SERVER)))
        val pending = mutableStateOf(true)
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(if (pending.value) state.copy(related = emptyList(), relatedPending = true) else state, fixture.intents)
                }
            }
        }
        waitForIdle()
        onNode(episode("1. Episode 1")).assertIsFocused()
        onAllNodesWithText(T.discover.cast).assertCountEquals(0)
        val shown = onNode(episode("1. Episode 1")).getBoundsInRoot()

        pending.value = false
        waitForIdle()
        onNode(episode("1. Episode 1")).assertIsFocused()
        assertEquals(shown, onNode(episode("1. Episode 1")).getBoundsInRoot())
        press(Key.DirectionDown)
        onNode(hasContentDescription("Show 1") and hasClickAction()).assertIsFocused()
    }

    /** Focus moving along the seasons faster than their episodes load stays on them, the page around it shown. */
    @Test
    fun focusStaysOnTheSeasonsWhileItPassesOnesNotLoaded() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true, watched = List(8) { 0 })
        detail(fixture)
        press(Key.DirectionUp)
        assertEquals("detail.season.0", probe.focused)

        val passed = (1..6).map {
            press(Key.DirectionRight)
            assertTrue(fixture.store.state.value.ready, "the page went away at season $it")
            probe.focused
        }

        assertEquals((1..6).map { "detail.season.$it" }, passed)
    }

    /** An episode deleted through its menu leaves focus on the one taking its place, and the last one leaves it on Play. */
    @Test
    fun deletingEpisodesKeepsFocusInTheirPlaceAndThenOnPlay() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true)
        val anchor = MenuAnchor()
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(state, fixture.intents)
                    MediaMenuHost(fixture.menu, anchor)
                }
            }
        }
        waitForIdle()
        onNode(episode("1. Episode 1")).assertIsFocused()
        for (next in listOf("2. Episode 2", "3. Episode 3", null)) {
            onRoot().performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
            waitForIdle()
            runOnIdle { fixture.menu.select(checkNotNull(fixture.menu.menu.value).entries.single { it.label == T.mediaMenu.deleteEpisodeFromServer }.id) }
            waitForIdle()
            runOnIdle { fixture.menu.confirm(true) }
            waitForIdle()
            if (next != null) onNode(episode(next)).assertIsFocused() else assertEquals("detail.play", probe.focused)
        }
    }

    /** An episode another app deleted while it has focus: focus goes to the one beside it. */
    @Test
    fun anEpisodeTheServerDeletedLeavesFocusOnTheOneBesideIt() = runComposeUiTest {
        val fixture = DetailFixture.show(tv = true)
        detail(fixture)
        press(Key.DirectionRight)
        onNode(episode("2. Episode 2")).assertIsFocused()
        runOnIdle { fixture.deletions.notifyDeletedItem(checkNotNull(fixture.store.episodeItem("s1e2"))) }
        waitForIdle()
        onNode(episode("1. Episode 1")).assertIsFocused()
    }

    /** What [matcher] finds, a section above the one focused, shows no further down than the title's line. */
    private fun ComposeUiTest.assertNothingShowsUnderTheTitle(matcher: SemanticsMatcher, what: String) {
        onAllNodes(matcher).fetchSemanticsNodes().forEach { node ->
            val bottom = with(density) { node.boundsInRoot.bottom.toDp() }
            assertTrue(bottom <= TitleBand, "$what shows down to $bottom, past the title's line ($TitleBand)")
        }
    }

    private fun ComposeUiTest.assertSeasonMenu(fixture: DetailFixture) {
        val menu = checkNotNull(fixture.menu.menu.value) { "the season's menu didn't open" }
        assertTrue("Season 1" in menu.title, menu.title)
        val entries = menu.entries.map { it.label }
        assertTrue(T.mediaMenu.markAsWatched in entries, "$entries")
        assertTrue(T.mediaMenu.deleteSeasonFromServer in entries, "$entries")
    }

    private fun assertExtraMenu(fixture: DetailFixture) {
        val menu = checkNotNull(fixture.menu.menu.value) { "the extra's menu didn't open" }
        assertTrue("Trailer" in menu.title, menu.title)
        assertTrue(T.mediaMenu.markAsWatched in menu.entries.map { it.label }, "${menu.entries.map { it.label }}")
    }

    private fun ComposeUiTest.detail(fixture: DetailFixture) {
        setContent {
            CompositionLocalProvider(LocalLayoutProbe provides probe) {
                TvFrame {
                    val state by fixture.store.state.collectAsState()
                    DetailContent(state, fixture.intents)
                }
            }
        }
        waitForIdle()
    }

    /** The episode card named [title]. */
    private fun episode(title: String): SemanticsMatcher = hasContentDescription(title) and hasClickAction()

    /** The focused element's harness name after each of [times] presses of [key]. */
    private fun ComposeUiTest.walk(key: Key, times: Int): List<String?> = List(times) {
        press(key)
        probe.focused
    }

    private fun ComposeUiTest.press(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }
}

/** A screen over the detail: one button holding focus, which leaves as Back goes down. */
@androidx.compose.runtime.Composable
private fun ChildScreen(leave: () -> Unit) {
    val focus = remember { FocusRequester() }
    PlezyButton(
        "Actor",
        onClick = {},
        modifier = Modifier
            .focusRequester(focus)
            .layoutProbe("child")
            .onKeyEvent { event -> (event.key == Key.Back && event.type == KeyEventType.KeyDown).also { if (it) leave() } },
    )
    LaunchedEffect(Unit) { focus.requestFocus() }
}

/** The band at the top of the page that the title's name takes once the page has moved off the title block. */
private val TitleBand = 56.dp
