package com.edde746.plezy.ui.downloads

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.presentation.libraries.LibrariesUiState
import com.edde746.plezy.presentation.libraries.libraryListEntries
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.appSession
import com.edde746.plezy.ui.libraries.LibraryPicker
import com.edde746.plezy.ui.theme.PlezyTheme
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

/**
 * Downloads is a destination of its own: a page whose header row starts with its view chip (no title), opened by
 * Home's Downloads shortcut, and no longer a choice of Libraries' library chip.
 */
@OptIn(ExperimentalTestApi::class)
class DownloadsPageTest {
    @BeforeTest
    fun setUp() {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
    }

    @Test
    fun aDownloadsStartShowsThePageUnderNoTitleWithoutTheLibraryChip() = runComposeUiTest {
        appSession(TopLevelDestination.DOWNLOADS, content = { DownloadsDestination(it) }) { app, placed ->
            waitUntil(timeoutMillis = 20_000) { "downloads.tab.manage" in placed }
            assertEquals(listOf<Route>(Route.Downloads), app.navigator.backStack.value)
            assertFalse("downloads.title" in placed, "the page's header row starts with a title")
            assertFalse("libraries.picker" in placed, "the library chip still leads Downloads' row")
        }
    }

    @Test
    fun librariesChipListsTheLibrariesAndNotDownloads() = runComposeUiTest {
        val movies = MediaLibrary(id = "1", backend = BackendKind.JELLYFIN, title = "Movies", kind = MediaKind.MOVIE, serverId = "s1", serverName = "Home")
        val shows = MediaLibrary(id = "2", backend = BackendKind.JELLYFIN, title = "Shows", kind = MediaKind.SHOW, serverId = "s1", serverName = "Home")
        val state = LibrariesUiState(libraries = listOf(movies, shows), entries = libraryListEntries(listOf(movies, shows), groupByServer = true), selected = movies)
        setContent { PlezyTheme { Box(Modifier.size(1280.dp, 720.dp)) { LibraryPicker(state, onLibrary = {}) } } }
        onNode(hasClickAction() and hasText("Movies")).performClick()
        waitForIdle()
        onNodeWithText("Shows").assertExists()
        onAllNodesWithText(T.navigation.downloads).assertCountEquals(0)
    }
}
