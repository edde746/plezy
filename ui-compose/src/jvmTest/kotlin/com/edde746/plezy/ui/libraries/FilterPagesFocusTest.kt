package com.edde746.plezy.ui.libraries

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.app.AppBootstrap
import com.edde746.plezy.app.BuildFlavor
import com.edde746.plezy.app.SystemInputs
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.data.DatabaseFactory
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryFilterResult
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaFilter
import com.edde746.plezy.model.MediaFilterValue
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaLibrary
import com.edde746.plezy.presentation.libraries.LibraryBrowseStore
import com.edde746.plezy.presentation.libraries.LibraryTabContext
import com.edde746.plezy.servers.LibrariesStore
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TestMain
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.proxy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlin.test.Test

/**
 * Browse's filters on TV under the remote: a field's page opens with focus on its first entry, or on the value chosen
 * there; Back from it focuses the field's row it came from.
 */
@OptIn(ExperimentalTestApi::class)
class FilterPagesFocusTest {
    private val genre = MediaFilter("genre", "Genre", key = "genre")
    private val year = MediaFilter("year", "Year", key = "year")
    private val tag = MediaFilter("tag", "Tag", key = "tag")

    @Test
    fun aPageOpensOnItsValueAndBackFocusesItsRow() = runComposeUiTest {
        sheet {
            onNode(row(genre.title)).assertIsFocused()
            key(Key.DirectionDown)
            onNode(row(year.title)).assertIsFocused()
            key(Key.DirectionCenter)
            onNode(row(T.libraries.all)).assertIsFocused()
            key(Key.Escape)
            onNode(row(year.title)).assertIsFocused()

            key(Key.DirectionCenter)
            onNode(row(T.libraries.all)).assertIsFocused()
            // All, Exclude, then the values: 2021, 2020.
            repeat(3) { key(Key.DirectionDown) }
            onNode(row("2020")).assertIsFocused()
            key(Key.DirectionCenter)
            key(Key.Escape)
            onNode(row(year.title)).assertIsFocused()
            key(Key.DirectionCenter)
            onNode(row("2020")).assertIsFocused()
        }
    }

    /** On a page long enough to search, typing then erasing a search that hides the chosen value leaves focus in it. */
    @Test
    fun aSearchHidingThenShowingTheChosenValueKeepsFocusInIt() = runComposeUiTest {
        sheet {
            onNode(row(tag.title)).performClick()
            onNode(row("Tag 3")).performClick()
            key(Key.Escape)
            onNode(row(tag.title)).assertIsFocused()
            key(Key.DirectionCenter)
            onNode(row("Tag 3")).assertIsFocused()
            val search = onNode(hasSetTextAction())
            search.requestFocus().assertIsFocused()
            search.performTextInput("zz")
            waitForIdle()
            search.performTextClearance()
            waitForIdle()
            onNode(row("Tag 3")).assertExists()
            search.assertIsFocused()
        }
    }

    private fun row(label: String) = hasText(label) and hasClickAction()

    /** The filters sheet of a Jellyfin film library whose genres and years come with its fields. */
    private fun ComposeUiTest.sheet(test: ComposeUiTest.() -> Unit) {
        TestMain.install()
        SystemInputs.report(listOf("en"), region = null, captions = false, audioDescriptions = false)
        AppBootstrap.local(DatabaseFactory.inMemory(), BuildFlavor.SIDELOADED, "test").use { boot ->
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
            try {
                val values = mapOf(
                    genre.filter to listOf(MediaFilterValue("drama", "Drama"), MediaFilterValue("comedy", "Comedy")),
                    year.filter to listOf(MediaFilterValue("2021", "2021"), MediaFilterValue("2020", "2020")),
                    tag.filter to (1..20).map { MediaFilterValue("tag$it", "Tag $it") },
                )
                val server = proxy<MediaBackend> { name, _ ->
                    when (name) {
                        "fetchSortOptions" -> emptyList<Any>()
                        "fetchLibraryFiltersWithValues" -> LibraryFilterResult(listOf(genre, year, tag), values)
                        "fetchLibraryPagedContent" -> LibraryPage(emptyList<MediaItem>(), totalCount = 0)
                        "getBackend" -> BackendKind.JELLYFIN
                        else -> null
                    }
                }
                val prefs = boot.graph.data.libraryPrefs
                val library = MediaLibrary("films", BackendKind.JELLYFIN, "Films", MediaKind.MOVIE)
                val browse = LibraryBrowseStore(LibraryTabContext(library, { server }, LibrariesStore(prefs, scope, emptyFlow()), emptyFlow()), scope, prefs, canGroupByFolders = false)
                runOnUiThread { browse.reload() }
                waitUntil(timeoutMillis = 5_000) { browse.state.value.filters.isNotEmpty() }
                setContent { TvFrame { BrowseOptionsSheet(browse, onDismiss = {}) } }
                waitForIdle()
                test()
            } finally {
                scope.cancel()
            }
        }
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }
}
