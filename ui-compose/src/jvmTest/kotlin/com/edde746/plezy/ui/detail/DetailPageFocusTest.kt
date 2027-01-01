package com.edde746.plezy.ui.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.model.MediaRole
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.detail.MediaDetailUiState
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.LocalOpenRoute
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.components.PlezyButton
import com.edde746.plezy.ui.music.dockedBarFocus
import com.edde746.plezy.ui.navigation.NavigationScaffold
import dev.edde746.focus.arrowKeyFocus
import com.edde746.plezy.ui.probe.FocusedProbe
import com.edde746.plezy.ui.probe.LocalLayoutProbe
import com.edde746.plezy.ui.probe.layoutProbe
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * A phone's detail under a keyboard's arrows: where Up and Down from the action row go, the walk back up from the
 * sections below to Play with the page at its top, and the back button leaving only while the detail is on top.
 */
@OptIn(ExperimentalTestApi::class)
class DetailPageFocusTest {
    private val probe = FocusedProbe()

    @Test
    fun downFromPlayReachesTheOverviewAndUpComesBack() = runComposeUiTest {
        detail(DetailFixture.movie(tv = false))
        assertEquals("detail.play", probe.focused)
        press(Key.DirectionDown)
        assertEquals("detail.overviewMore", probe.focused)
        press(Key.DirectionUp)
        assertEquals("detail.play", probe.focused)
    }

    @Test
    fun withAnOverviewThatFitsDownFromPlayReachesTheFirstSection() = runComposeUiTest {
        detail(DetailFixture.movie(tv = false, overview = "A linguist talks to the visitors."))
        assertEquals("detail.play", probe.focused)
        press(Key.DirectionDown)
        assertEquals("detail.cast.0", probe.focused)
    }

    @Test
    fun theExtrasFollowTheCastInTheArrowKeyOrder() = runComposeUiTest {
        detail(DetailFixture.movie(tv = false, overview = "A linguist talks to the visitors."))
        press(Key.DirectionDown)
        assertEquals("detail.cast.0", probe.focused)
        press(Key.DirectionDown)
        assertEquals("detail.extra.0", probe.focused)
        press(Key.DirectionUp)
        assertEquals("detail.cast.0", probe.focused)
    }

    /** Under a keyboard each director with a page is a stop at the page's foot, Enter opening their titles. */
    @Test
    fun theArrowsReachEachDirectorAndEnterOpensTheirTitles() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = false, overview = "A linguist talks to the visitors.", directors = DIRECTORS)
        detail(fixture)
        repeat(MAX_STEPS) { if (probe.focused != "detail.info.0") press(Key.DirectionDown) }
        assertEquals("detail.info.0", probe.focused)
        press(Key.DirectionRight)
        assertEquals("detail.info.2", probe.focused)
        press(Key.Enter)
        assertEquals(Route.Person(ServerId(DetailFixture.SERVER), "d2", "Jane Doe"), fixture.navigator.current)
    }

    /** Names too long to share a line wrap, and Right still goes from one to the next on the line below. */
    @Test
    fun rightReachesADirectorOnTheNextLine() = runComposeUiTest {
        val long = listOf(MediaRole("d1", "Alexandria Montgomery Featherstonehaugh"), MediaRole("d2", "Bartholomew Cunningham Worthington"))
        val fixture = DetailFixture.movie(tv = false, overview = "A linguist talks to the visitors.", directors = long)
        detail(fixture)
        repeat(MAX_STEPS) { if (probe.focused != "detail.info.0") press(Key.DirectionDown) }
        assertEquals("detail.info.0", probe.focused)
        val first = onNodeWithText(long[0].tag).getBoundsInRoot()
        val second = onNodeWithText(long[1].tag).getBoundsInRoot()
        assertTrue(second.top >= first.bottom, "the names share a line: $first $second")
        press(Key.DirectionRight)
        assertEquals("detail.info.1", probe.focused)
        press(Key.DirectionRight)
        assertEquals("detail.info.1", probe.focused)
        press(Key.DirectionLeft)
        assertEquals("detail.info.0", probe.focused)
    }

    /** Down from the information at a page's end goes on to the bar docked under it while one shows, and Up comes back to where it was. */
    @Test
    fun downFromTheInformationGoesOnToTheDockedBarAndUpComesBack() {
        for (formFactor in listOf(FormFactor.HANDHELD, FormFactor.DESKTOP)) {
            docked(formFactor, DetailFixture.movie(tv = false), "detail.info")
            docked(formFactor, DetailFixture.movie(tv = false, directors = DIRECTORS), "detail.info.2")
        }
    }

    private fun docked(formFactor: FormFactor, fixture: DetailFixture, end: String) = runComposeUiTest {
        var bar by mutableStateOf(false)
        val main = FocusRequester()
        detail(fixture, formFactor, bar = {
            if (bar) Box(Modifier.dockedBarFocus(main)) { PlezyButton("Bar", {}, Modifier.focusRequester(main).layoutProbe("bar")) }
        })
        repeat(MAX_STEPS) { if (probe.focused?.startsWith("detail.info") != true) press(Key.DirectionDown) }
        repeat(2) { press(Key.DirectionRight) }
        assertEquals(end, probe.focused)
        press(Key.DirectionDown)
        assertEquals(end, probe.focused, "no bar")

        bar = true
        waitForIdle()
        press(Key.DirectionDown)
        assertEquals("bar", probe.focused)
        press(Key.DirectionUp)
        assertEquals(end, probe.focused)
        press(Key.DirectionDown)
        bar = false
        waitForIdle()
        assertEquals(end, probe.focused, "the bar went")
    }

    /** A tap on a director's name opens their titles; a name without a page is plain text. */
    @Test
    fun aTapOnADirectorOpensTheirTitles() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = false, overview = "A linguist talks to the visitors.", directors = DIRECTORS)
        detail(fixture)
        onNodeWithText("Nobody").performScrollTo().assertHasNoClickAction()
        onNodeWithText("Denis Villeneuve").performScrollTo().performClick()
        assertEquals(Route.Person(ServerId(DetailFixture.SERVER), "d1", "Denis Villeneuve"), fixture.navigator.current)
    }

    /** A page opened for an episode waits for its action row, without which its rows don't show, then goes to the episode. */
    @Test
    fun anEpisodesPageGoesToItOnceTheActionsAreIn() = runComposeUiTest {
        var arrived by mutableStateOf(false)
        val opened = Route.MediaDetail(ServerId(DetailFixture.SERVER), "show", initialEpisodeId = "s1e6")
        detail(DetailFixture.show(tv = false, episodes = 8, opened = { opened })) { if (arrived) it else it.copy(actionsReady = false) }
        arrived = true
        waitForIdle()
        assertEquals("detail.episode.s1e6", probe.focused)
    }

    @Test
    fun upFromTheCastWalksBackThroughTheSeasonsAndTheOverviewToPlayAtThePagesTop() = runComposeUiTest {
        detail(DetailFixture.show(tv = false, episodes = 4))
        assertEquals("detail.play", probe.focused)
        val titleTop = onAllNodesWithText("Severance").onFirst().getBoundsInRoot().top
        repeat(MAX_STEPS) { if (probe.focused != "detail.cast.0") press(Key.DirectionDown) }
        assertEquals("detail.cast.0", probe.focused)

        val walk = mutableListOf<String>()
        repeat(MAX_STEPS) {
            if (probe.focused == "detail.play") return@repeat
            press(Key.DirectionUp)
            // An episode row and its ⋮ are one stop of the walk.
            probe.focused?.removeSuffix(".menu")?.takeIf { it != walk.lastOrNull() }?.let(walk::add)
        }
        assertEquals(
            listOf("detail.episode.s1e4", "detail.episode.s1e3", "detail.episode.s1e2", "detail.episode.s1e1", "detail.season.0", "detail.overviewMore", "detail.play"),
            walk,
        )
        assertEquals(titleTop, onAllNodesWithText("Severance").onFirst().getBoundsInRoot().top, "the page didn't come back to its top")
    }

    @Test
    fun theBackButtonLeavesOnlyWhileTheDetailIsTheTopScreen() = runComposeUiTest {
        val fixture = DetailFixture.movie(tv = false)
        detail(fixture)
        val child = Route.Person(ServerId(DetailFixture.SERVER), "p1", "Amy Adams", null, "Louise Banks")
        runOnIdle { fixture.navigator.navigate(child) }
        onNodeWithContentDescription(T.common.back).performClick()
        runOnIdle { assertEquals(child, fixture.navigator.current) }
        runOnIdle { fixture.navigator.back() }
        onNodeWithContentDescription(T.common.back).performClick()
        runOnIdle { assertEquals(Route.Home, fixture.navigator.current) }
    }

    private fun ComposeUiTest.detail(
        fixture: DetailFixture,
        formFactor: FormFactor = FormFactor.HANDHELD,
        bar: @Composable () -> Unit = {},
        shown: (MediaDetailUiState) -> MediaDetailUiState = { it },
    ) {
        setContent {
            val owner = remember { backOwner() }
            CompositionLocalProvider(
                LocalNavigationEventDispatcherOwner provides owner,
                LocalAppearance provides Appearance.of(AppearanceSettings(), formFactor, supporterUnlocked = false),
                LocalLayoutProbe provides probe,
                LocalOpenRoute provides { fixture.navigator.navigate(it) },
            ) {
                PlezyTheme {
                    Box(if (formFactor == FormFactor.HANDHELD) Modifier.size(411.dp, 760.dp) else Modifier.size(1280.dp, 720.dp)) {
                        AdaptiveLayout(formFactor, Modifier.arrowKeyFocus()) {
                            OverlayHostBox {
                                val state by fixture.store.state.collectAsState()
                                NavigationScaffold(
                                    TopLevelDestination.entries,
                                    TopLevelDestination.HOME,
                                    onSelect = {},
                                    showNavigation = formFactor != FormFactor.HANDHELD,
                                    bottomAccessory = bar,
                                    atRoot = false,
                                ) { DetailContent(shown(state), fixture.intents) }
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

    private companion object {
        /** More presses than any walk here takes. */
        const val MAX_STEPS = 20
        val DIRECTORS = listOf(MediaRole("d1", "Denis Villeneuve"), MediaRole(null, "Nobody"), MediaRole("d2", "Jane Doe"))
    }
}
