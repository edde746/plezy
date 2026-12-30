package com.edde746.plezy.presentation.navigation

import com.edde746.plezy.presentation.navigation.TopLevelDestination.DOWNLOADS
import com.edde746.plezy.presentation.navigation.TopLevelDestination.EXPLORE
import com.edde746.plezy.presentation.navigation.TopLevelDestination.HOME
import com.edde746.plezy.presentation.navigation.TopLevelDestination.LIBRARIES
import com.edde746.plezy.presentation.navigation.TopLevelDestination.LIVE_TV
import com.edde746.plezy.presentation.navigation.TopLevelDestination.SEARCH
import com.edde746.plezy.presentation.navigation.TopLevelDestination.SETTINGS
import com.edde746.plezy.settings.StartupSection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavigationTabsTest {
    @Test
    fun onlineShowsTheDestinationsInOrderWithLiveTvAndExploreOnlyWhileAvailableAndDownloadsWhereKept() {
        assertEquals(
            listOf(HOME, LIBRARIES, LIVE_TV, DOWNLOADS, EXPLORE, SEARCH, SETTINGS),
            NavigationTabs.visible(offline = false, hasExplore = true, hasLiveTv = true, downloads = true),
        )
        assertEquals(listOf(HOME, LIBRARIES, DOWNLOADS, SEARCH, SETTINGS), NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = true))
        assertEquals(listOf(HOME, LIBRARIES, SEARCH, SETTINGS), NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = false))
    }

    @Test
    fun offlineKeepsDownloadsAndSettingsAndWithoutDownloadsOnlySettings() {
        assertEquals(listOf(DOWNLOADS, SETTINGS), NavigationTabs.visible(offline = true, hasExplore = true, hasLiveTv = true, downloads = true))
        assertEquals(listOf(SETTINGS), NavigationTabs.visible(offline = true, hasExplore = true, hasLiveTv = true, downloads = false))
    }

    @Test
    fun aPhonesProfileMenuHoldsSettingsThenDownloadsThenExploreWhileMoreThanFourOthersShow() {
        fun held(explore: Boolean, liveTv: Boolean, downloads: Boolean, offline: Boolean = false) =
            NavigationTabs.profileMenuHeld(NavigationTabs.visible(offline, explore, liveTv, downloads))
        assertEquals(listOf(DOWNLOADS, SETTINGS), held(explore = true, liveTv = false, downloads = true))
        assertEquals(listOf(SETTINGS), held(explore = false, liveTv = false, downloads = true))
        assertEquals(listOf(SETTINGS), held(explore = true, liveTv = false, downloads = false))
        assertEquals(listOf(SETTINGS), held(explore = true, liveTv = true, downloads = true, offline = true))
        // Live TV keeps its place in the bar: Downloads, then Explore, make room for it.
        assertEquals(listOf(DOWNLOADS, SETTINGS), held(explore = false, liveTv = true, downloads = true))
        assertEquals(listOf(DOWNLOADS, EXPLORE, SETTINGS), held(explore = true, liveTv = true, downloads = true))
        assertEquals(listOf(EXPLORE, SETTINGS), held(explore = true, liveTv = true, downloads = false))
    }

    @Test
    fun startupPrefersTheVisiblePreferenceThenTheFirst() {
        val online = NavigationTabs.visible(offline = false, hasExplore = false, hasLiveTv = false, downloads = true)
        assertEquals(SEARCH, NavigationTabs.startup(online, preferred = SEARCH))
        assertEquals(HOME, NavigationTabs.startup(online, preferred = EXPLORE))
        assertEquals(HOME, NavigationTabs.startup(online, preferred = LIVE_TV))
        assertEquals(HOME, NavigationTabs.startup(online, preferred = null))
    }

    @Test
    fun theStartupChoicesAreTheirDestinationsInTheNavigationOrderUnavailableOnesIncluded() {
        assertEquals(listOf(HOME, LIBRARIES, LIVE_TV, EXPLORE, SEARCH), StartupSection.entries.map(NavigationTabs::startupOf))
    }
}

class ShellStoreTest {
    private class Shell(scope: TestScope, available: ShellAvailability, preferred: TopLevelDestination?, appleTv: Boolean = false) {
        val navigator = PlezyNavigator(Route.Home)
        val availability = MutableStateFlow(available)
        val store = ShellStore(
            navigator,
            availability,
            preferred,
            appleTv,
            // The Apple TV keeps no downloads.
            downloads = !appleTv,
            CoroutineScope(scope.backgroundScope.coroutineContext + UnconfinedTestDispatcher(scope.testScheduler)),
        )
        val selected: TopLevelDestination get() = store.state.value.selected
        val stack: List<Route> get() = navigator.backStack.value
    }

    private val online = ShellAvailability(offline = false, hasLiveTv = false, hasExplore = false)

    @Test
    fun aPreferredLiveTvStartsOnHomeAndOpensLiveTvOnceAServerHasIt() = runTest {
        val shell = Shell(this, online, preferred = LIVE_TV)
        assertEquals(HOME, shell.selected)
        assertEquals(listOf(Route.Home), shell.stack)

        shell.availability.value = online.copy(hasLiveTv = true)
        runCurrent()
        assertEquals(LIVE_TV, shell.selected)
        assertEquals(listOf(Route.LiveTv), shell.stack)
    }

    @Test
    fun aPreferredLiveTvWithAServerStartsOnIt() = runTest {
        val shell = Shell(this, online.copy(hasLiveTv = true), preferred = LIVE_TV)
        assertEquals(LIVE_TV, shell.selected)
        assertEquals(listOf(Route.LiveTv), shell.stack)
    }

    @Test
    fun pickingADestinationCancelsThePendingStartupSwitch() = runTest {
        val shell = Shell(this, online, preferred = EXPLORE)
        shell.store.select(SEARCH)

        shell.availability.value = online.copy(hasExplore = true)
        runCurrent()
        assertEquals(SEARCH, shell.selected)
    }

    @Test
    fun selectingADestinationThatDoesNotShowIsIgnored() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.store.select(EXPLORE)
        assertEquals(HOME, shell.selected)
        shell.store.select(LIBRARIES)
        assertEquals(LIBRARIES, shell.selected)
    }

    @Test
    fun aLibraryPickedShowsLibrariesAsLeftOnlyWhileItsStackStandsForThatLibrary() = runTest {
        val shell = Shell(this, online, preferred = null)
        val show = Route.MediaDetail(com.edde746.plezy.model.ServerId("server_1"), "show")
        shell.store.selectLibrary("shows", standsFor = null)
        shell.navigator.navigate(show)
        shell.store.select(HOME)

        // Movies picked over the show left open under Shows: Libraries at its root, not the show.
        shell.store.selectLibrary("movies", standsFor = "shows")
        assertEquals(LIBRARIES, shell.selected)
        assertEquals(listOf(Route.Libraries), shell.stack)

        shell.navigator.navigate(show)
        shell.store.select(HOME)
        // Shows picked: its show again, as it was left.
        shell.store.selectLibrary("shows", standsFor = "shows")
        assertEquals(listOf(Route.Libraries, show), shell.stack)
    }

    @Test
    fun liveTvIsADestinationOnlyWhileAServerHasIt() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.store.select(LIVE_TV)
        assertEquals(HOME, shell.selected)

        shell.availability.value = online.copy(hasLiveTv = true)
        runCurrent()
        shell.store.select(LIVE_TV)
        assertEquals(LIVE_TV, shell.selected)
        assertEquals(listOf(Route.LiveTv), shell.stack)
    }

    @Test
    fun anUndecidedAvailabilityChangesNothingUntilItIsDecided() = runTest {
        val shell = Shell(this, online.copy(hasLiveTv = true), preferred = LIVE_TV)
        val schedule = Route.LiveTvShowSchedule("News", "server_1")
        shell.navigator.navigate(schedule)

        // A profile whose servers haven't answered yet: Live TV stays where it is, with its screens.
        shell.availability.value = online.copy(decided = false)
        runCurrent()
        assertTrue(LIVE_TV in shell.store.state.value.destinations)
        assertEquals(listOf(Route.LiveTv, schedule), shell.stack)

        shell.availability.value = online
        runCurrent()
        assertFalse(LIVE_TV in shell.store.state.value.destinations)
        assertEquals(HOME, shell.selected)
    }

    @Test
    fun liveTvGoingAwayShowsTheFirstDestinationAndForgetsLiveTvsScreens() = runTest {
        val shell = Shell(this, online.copy(hasLiveTv = true), preferred = LIVE_TV)
        val schedule = Route.LiveTvShowSchedule("News", "server_1")
        shell.navigator.navigate(schedule)

        shell.availability.value = online
        runCurrent()
        assertEquals(HOME, shell.selected)
        assertFalse(Route.LiveTv in shell.navigator.stacks.value)
        assertFalse(schedule in shell.navigator.stacks.value)

        // Back again: Live TV opens at its root, not on the schedule left open.
        shell.availability.value = online.copy(hasLiveTv = true)
        runCurrent()
        shell.store.select(LIVE_TV)
        assertEquals(listOf(Route.LiveTv), shell.stack)
    }

    @Test
    fun openAtRootShowsTheDestinationPoppedToItsRoot() = runTest {
        val shell = Shell(this, online, preferred = null)
        val movie = Route.MediaDetail(com.edde746.plezy.model.ServerId("server_1"), "movie", offline = true)
        shell.store.select(DOWNLOADS)
        shell.navigator.navigate(movie)
        shell.store.select(HOME)

        shell.store.openAtRoot(DOWNLOADS)
        assertEquals(DOWNLOADS, shell.selected)
        assertEquals(listOf(Route.Downloads), shell.stack)
    }

    @Test
    fun openAtRootIgnoresADestinationThatDoesNotShow() = runTest {
        val shell = Shell(this, online, preferred = null, appleTv = true)
        shell.store.openAtRoot(DOWNLOADS)
        assertEquals(HOME, shell.selected)
    }

    @Test
    fun `a linked title opened as the player closes over an app gone offline shows in Downloads`() = runTest {
        val shell = Shell(this, online, preferred = null)
        val movie = Route.MediaDetail(com.edde746.plezy.model.ServerId("server_1"), "movie", offline = true)
        shell.navigator.navigate(Route.Player)
        shell.availability.value = online.copy(offline = true)
        runCurrent()

        // In one go, before anything that follows the stacks runs.
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            shell.navigator.remove(Route.Player)
            shell.store.open(movie)
        }
        runCurrent()
        assertEquals(listOf(Route.Downloads, movie), shell.stack)

        // It stays as the app comes back online.
        shell.availability.value = online
        runCurrent()
        assertEquals(listOf(Route.Downloads, movie), shell.stack)
    }

    @Test
    fun `a linked title stays as the preferred start comes to show`() = runTest {
        val shell = Shell(this, online, preferred = LIVE_TV)
        val movie = Route.MediaDetail(com.edde746.plezy.model.ServerId("server_1"), "movie")
        shell.store.open(movie)

        shell.availability.value = online.copy(hasLiveTv = true)
        runCurrent()
        assertEquals(listOf(Route.Home, movie), shell.stack)
    }

    @Test
    fun aDownloadsStartOpensDownloads() = runTest {
        val shell = Shell(this, online, preferred = DOWNLOADS)
        assertEquals(DOWNLOADS, shell.selected)
        assertEquals(listOf(Route.Downloads), shell.stack)
    }

    @Test
    fun goingOfflineSwitchesToDownloadsAndComingBackRestoresTheDestination() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.store.select(SEARCH)

        shell.availability.value = online.copy(offline = true)
        runCurrent()
        assertEquals(DOWNLOADS, shell.selected)
        assertEquals(listOf(DOWNLOADS, SETTINGS), shell.store.state.value.destinations)
        assertTrue(shell.store.state.value.offline)

        shell.availability.value = online
        runCurrent()
        assertEquals(SEARCH, shell.selected)
    }

    @Test
    fun goingOfflineWhileThePlayerIsOpenKeepsItUntilItClosesThenSwitchesToDownloads() = runTest {
        val shell = Shell(this, online, preferred = null)
        val movie = Route.MediaDetail(com.edde746.plezy.model.ServerId("server_1"), "movie")
        shell.navigator.navigate(movie)
        shell.navigator.navigate(Route.Player)

        shell.availability.value = online.copy(offline = true)
        runCurrent()
        assertEquals(listOf(Route.Home, movie, Route.Player), shell.stack)
        assertEquals(HOME, shell.selected)
        assertFalse(shell.store.state.value.offline, "the chrome under the player holds what it showed")

        shell.navigator.pop(Route.Player)
        runCurrent()
        assertEquals(DOWNLOADS, shell.selected)
        assertEquals(listOf(DOWNLOADS, SETTINGS), shell.store.state.value.destinations)
        assertTrue(shell.store.state.value.offline)

        // Back online: the title the player closed over, as going offline left it.
        shell.availability.value = online
        runCurrent()
        assertEquals(listOf(Route.Home, movie), shell.stack)
    }

    @Test
    fun backOnlineWhileADownloadPlaysOfflineKeepsThePlayerUntilItCloses() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.availability.value = online.copy(offline = true)
        runCurrent()
        shell.navigator.navigate(Route.Player)

        shell.availability.value = online
        runCurrent()
        assertEquals(listOf(Route.Downloads, Route.Player), shell.stack)

        shell.navigator.pop(Route.Player)
        runCurrent()
        assertEquals(HOME, shell.selected)
        assertFalse(shell.store.state.value.offline)
    }

    @Test
    fun goingOfflineUnderTheRequiredPickerKeepsItShown() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.navigator.replaceStack(listOf(Route.ProfilePicker(required = true)))

        shell.availability.value = online.copy(offline = true)
        runCurrent()
        assertEquals(HOME, shell.selected)
        assertEquals(listOf<Route>(Route.ProfilePicker(required = true)), shell.stack)

        shell.availability.value = online
        runCurrent()
        assertEquals(HOME, shell.selected)
        assertEquals(listOf<Route>(Route.ProfilePicker(required = true)), shell.stack)

        // Offline when the app is entered: Downloads opens.
        shell.availability.value = online.copy(offline = true)
        runCurrent()
        shell.navigator.select(HOME)
        runCurrent()
        assertEquals(DOWNLOADS, shell.selected)
        assertEquals(listOf(Route.Downloads), shell.stack)
        assertTrue(shell.store.state.value.offline)
    }

    @Test
    fun aPreferredDestinationShowingUnderAGateOpensOnceTheAppIsEntered() = runTest {
        for (gate in listOf(Route.SignIn, Route.ProfilePicker(required = true))) {
            val shell = Shell(this, online, preferred = LIVE_TV)
            shell.navigator.replaceStack(listOf(gate))

            shell.availability.value = online.copy(hasLiveTv = true)
            runCurrent()
            assertEquals(listOf(gate), shell.stack)

            shell.navigator.select(shell.navigator.stacks.value.shown)
            runCurrent()
            assertEquals(LIVE_TV, shell.selected)
            assertEquals(listOf(Route.LiveTv), shell.stack)
            assertEquals(listOf<Route>(Route.Home), shell.navigator.stacks.value.stack(HOME), "the gate is gone")
        }
    }

    @Test
    fun pickingADestinationOfflineKeepsItWhenTheNetworkReturns() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.availability.value = online.copy(offline = true)
        runCurrent()
        shell.store.select(SETTINGS)

        shell.availability.value = online
        runCurrent()
        assertEquals(SETTINGS, shell.selected)
    }

    @Test
    fun aDestinationStillShownWhenGoingOfflineStaysShown() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.store.select(SETTINGS)
        shell.availability.value = online.copy(offline = true)
        runCurrent()
        assertEquals(SETTINGS, shell.selected)
    }

    @Test
    fun aDestinationThatStopsShowingGivesWayToTheFirst() = runTest {
        val shell = Shell(this, online.copy(hasExplore = true), preferred = null)
        shell.store.select(EXPLORE)

        shell.availability.value = online
        runCurrent()
        assertEquals(HOME, shell.selected)
        assertFalse(EXPLORE in shell.store.state.value.destinations)
    }

    @Test
    fun backPopsThenShowsTheFirstDestinationThenAsksBeforeExiting() = runTest {
        val shell = Shell(this, online, preferred = null)
        shell.store.select(LIBRARIES)
        shell.navigator.navigate(Route.Player)

        assertEquals(ShellBack.POPPED, shell.store.back())
        assertEquals(ShellBack.FIRST_DESTINATION, shell.store.back())
        assertEquals(HOME, shell.selected)
        assertEquals(ShellBack.EXIT_PROMPT, shell.store.back())
        assertTrue(shell.store.state.value.exitPrompt)
        assertEquals(ShellBack.EXIT, shell.store.back())
        assertFalse(shell.store.state.value.exitPrompt, "an app the system keeps shows no prompt when it is opened again")
    }

    @Test
    fun onlyTheFirstDestinationsRootIsWhereBackArmsTheExit() = runTest {
        val shell = Shell(this, online, preferred = null)
        assertTrue(shell.store.atFirstRoot)
        shell.navigator.navigate(Route.Player)
        assertFalse(shell.store.atFirstRoot)
        shell.store.back()
        shell.store.select(LIBRARIES)
        assertFalse(shell.store.atFirstRoot)
    }

    @Test
    fun theExitPromptLastsThreeSecondsAndASwitchResetsIt() = runTest {
        val shell = Shell(this, online, preferred = null)
        assertEquals(ShellBack.EXIT_PROMPT, shell.store.back())
        advanceTimeBy(3_001)
        assertFalse(shell.store.state.value.exitPrompt)
        assertEquals(ShellBack.EXIT_PROMPT, shell.store.back())

        shell.store.select(SEARCH)
        assertFalse(shell.store.state.value.exitPrompt)
        assertEquals(ShellBack.FIRST_DESTINATION, shell.store.back())
        assertEquals(ShellBack.EXIT_PROMPT, shell.store.back())
    }

    @Test
    fun offlineBackReturnsToDownloadsTheFirstDestination() = runTest {
        val shell = Shell(this, online.copy(offline = true), preferred = SEARCH)
        assertEquals(DOWNLOADS, shell.selected)
        shell.store.select(SETTINGS)
        assertEquals(ShellBack.FIRST_DESTINATION, shell.store.back())
        assertEquals(DOWNLOADS, shell.selected)
    }

    @Test
    fun theAppleTvHandsBackAtTheRootToTheSystem() = runTest {
        val shell = Shell(this, online, preferred = null, appleTv = true)
        assertEquals(ShellBack.SYSTEM, shell.store.back())
        assertFalse(shell.store.state.value.exitPrompt)
    }

    @Test
    fun anOfflineStartIgnoresThePreferenceForTheFirstDestinationThatShows() = runTest {
        val offline = online.copy(offline = true, hasExplore = true, hasLiveTv = true)
        assertEquals(DOWNLOADS, Shell(this, offline, preferred = LIVE_TV).selected)
        assertEquals(DOWNLOADS, Shell(this, offline, preferred = EXPLORE).selected)
        assertEquals(DOWNLOADS, Shell(this, offline, preferred = LIBRARIES).selected)
        // The Apple TV keeps no downloads: offline only Settings shows.
        assertEquals(SETTINGS, Shell(this, offline, preferred = LIBRARIES, appleTv = true).selected)
    }
}
