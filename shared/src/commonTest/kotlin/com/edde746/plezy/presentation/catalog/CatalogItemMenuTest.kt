package com.edde746.plezy.presentation.catalog

import com.edde746.plezy.catalog.CatalogItemIds
import com.edde746.plezy.catalog.CatalogLink
import com.edde746.plezy.catalog.CatalogSourceId
import com.edde746.plezy.catalog.matching.LibraryWatchlistCandidates
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.explore.CatalogSourcesState
import com.edde746.plezy.presentation.explore.FakeCatalogSource
import com.edde746.plezy.strings.T
import com.edde746.plezy.presentation.MainProbe
import com.edde746.plezy.testmain.MainSwitch
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CatalogItemMenuTest {
    /**
     * A source whose membership is [membership] until a change flips a title's, as a real one does before its request
     * answers (and back when it fails), recording its watchlist calls; [gate] holds a change open.
     */
    private class WatchlistSource : FakeCatalogSource(CatalogSourceId.TRAKT) {
        var membership: Boolean? = null
        private val changed = mutableMapOf<Int?, Boolean>()
        var loads = 0
        var loading: CompletableDeferred<Unit>? = null
        val changes = mutableListOf<String>()
        var gate: CompletableDeferred<Unit>? = null
        var fails = false
        var main: MainProbe? = null
        val changesOnMain = mutableListOf<Boolean>()

        override suspend fun ensureWatchlistLoaded() {
            loads++
            loading?.await()
        }

        override fun isOnWatchlist(kind: MediaKind, ids: CatalogItemIds): Boolean? = changed[ids.tmdb] ?: membership

        override suspend fun addToWatchlist(kind: MediaKind, ids: CatalogItemIds) = change("add:${ids.tmdb}", ids, true)

        override suspend fun removeFromWatchlist(kind: MediaKind, ids: CatalogItemIds) = change("remove:${ids.tmdb}", ids, false)

        private suspend fun change(call: String, ids: CatalogItemIds, on: Boolean) {
            changes += call
            main?.let { changesOnMain += it.running }
            val before = changed[ids.tmdb]
            changed[ids.tmdb] = on
            gate?.await()
            if (fails) {
                if (before == null) changed.remove(ids.tmdb) else changed[ids.tmdb] = before
                throw IllegalStateException("refused")
            }
        }
    }

    private object Host : CatalogDetailHost {
        override val hasBrowser = true
        override val use24HourClock = true

        override suspend fun youTubeAppInstalled() = true

        override suspend fun openUrl(url: String) = true

        override fun playTrailer(trailer: MediaItem) = true
    }

    private val source = WatchlistSource()
    private val candidates = LibraryWatchlistCandidates { listOf(source) }

    private fun TestScope.menu(host: CatalogDetailHost = Host) =
        CatalogItemMenu(MutableStateFlow(CatalogSourcesState(connected = listOf(source))), candidates, host, backgroundScope)

    /** The test's scheduler (`runTest(scheduler)`) and its main dispatcher's: the test's clock runs both. */
    private val scheduler = TestCoroutineScheduler()

    // The menu runs its work on the main dispatcher: a test one that runs it at once, unless a test sets its own.
    @BeforeTest
    fun setUp() = MainSwitch.use(UnconfinedTestDispatcher(scheduler))

    @AfterTest
    fun tearDown() = MainSwitch.reset()

    @Test
    fun theOpenMenuOffersNoChangeUntilTheMembershipIsKnown() = runTest(scheduler) {
        val item = source.item("Matrix")
        val loading = CompletableDeferred<Unit>()
        source.loading = loading
        val shown = mutableListOf<CatalogMenuEntry>()
        backgroundScope.launch { menu().openEntries(item).collect { shown += it.last() } }
        runCurrent()
        assertEquals(listOf(T.explore.rows.watchlist to false), shown.map { it.label to it.enabled })

        source.membership = true
        loading.complete(Unit)
        runCurrent()
        assertEquals(CatalogMenuEntry(T.explore.removeFromWatchlist, CatalogMenuAction.Watchlist(add = false)), shown.last())

        assertEquals(shown.last(), menu().openEntries(item).toList().single().last())
        assertEquals(1, source.loads, "a known membership loads nothing")
    }

    @Test
    fun aMembershipThatFailedToLoadOffersAdd() = runTest(scheduler) {
        val entries = menu().openEntries(source.item("Matrix")).toList()
        assertEquals(CatalogMenuEntry(T.explore.addToWatchlist, CatalogMenuAction.Watchlist(add = true)), entries.last().last())
    }

    @Test
    fun aPickEndsAsItAsksWhateverTheMembershipBecame() = runTest(scheduler) {
        val menu = menu()
        val item = source.item("Matrix")
        source.membership = true
        assertEquals(T.explore.addedToWatchlist, menu.run(item, CatalogMenuAction.Watchlist(add = true)))
        assertEquals(emptyList(), source.changes, "already on it")
        source.membership = null
        assertEquals(T.explore.addedToWatchlist, menu.run(item, CatalogMenuAction.Watchlist(add = true)))
        assertEquals(1, source.loads, "an unknown membership loads first")
        assertEquals(listOf("add:${item.ids.tmdb}"), source.changes, "still unknown: sent as asked")
    }

    @Test
    fun aPickDuringTheTitlesChangeDoesNothingAndAFailureSaysSo() = runTest(scheduler) {
        val menu = menu()
        val matrix = source.item("Matrix")
        val other = source.item("Other")
        source.membership = false
        val gate = CompletableDeferred<Unit>()
        source.gate = gate
        val first = backgroundScope.async { menu.run(matrix, CatalogMenuAction.Watchlist(add = true)) }
        runCurrent()
        assertNull(menu.run(matrix, CatalogMenuAction.Watchlist(add = false)), "nothing while the change runs")
        val second = backgroundScope.async { menu.run(other, CatalogMenuAction.Watchlist(add = true)) }
        runCurrent()
        assertEquals(listOf("add:${matrix.ids.tmdb}", "add:${other.ids.tmdb}"), source.changes, "other titles don't wait")
        source.gate = null
        gate.complete(Unit)
        assertEquals(T.explore.addedToWatchlist, first.await())
        assertEquals(T.explore.addedToWatchlist, second.await())
        assertEquals(2, source.changes.size)

        source.fails = true
        assertEquals(T.explore.watchlistUpdateFailed, menu.run(matrix, CatalogMenuAction.Watchlist(add = false)))
        assertEquals(3, source.changes.size, "the title is free again once its change ended")
    }

    /** A host that records whether each read of [hasBrowser] ran on [main]. */
    private class MainHost(private val main: MainProbe) : CatalogDetailHost {
        val browserReadsOnMain = mutableListOf<Boolean>()
        override val hasBrowser get() = true.also { browserReadsOnMain += main.running }
        override val use24HourClock = true

        override suspend fun youTubeAppInstalled() = true

        override suspend fun openUrl(url: String) = true

        override fun playTrailer(trailer: MediaItem) = true
    }

    @Test
    fun entriesAndAPickAskedOffTheMainThreadRunOnIt() = runTest(scheduler) {
        val main = MainProbe(StandardTestDispatcher(testScheduler))
        MainSwitch.use(main)
        val host = MainHost(main)
        val menu = menu(host)
        val item = source.item("Matrix")
        source.membership = false
        source.main = main

        val entries = withContext(Dispatchers.Default) { menu.entries(item, loaded = true) }
        assertEquals(CatalogMenuAction.Watchlist(add = true), entries.last().action)
        assertEquals(setOf(true), host.browserReadsOnMain.toSet(), "the entries are read on the main thread")

        assertEquals(T.explore.addedToWatchlist, withContext(Dispatchers.Default) { menu.run(item, CatalogMenuAction.Watchlist(add = true)) })
        assertEquals(listOf(true), source.changesOnMain, "the watchlist change runs on the main thread")
    }

    private class BrowserHost(override val hasBrowser: Boolean, private val youTube: Boolean) : CatalogDetailHost {
        override val use24HourClock = true

        override suspend fun youTubeAppInstalled() = youTube

        override suspend fun openUrl(url: String) = true

        override fun playTrailer(trailer: MediaItem) = true
    }

    @Test
    fun entriesComeInOrderAndSkipLinksWithoutAWebUrlOrAName() = runTest(scheduler) {
        source.membership = false
        val item = source.item("Matrix").copy(
            trailerUrl = "https://www.youtube.com/watch?v=abc",
            links = listOf(
                CatalogLink("IMDb", "https://imdb.com/title/tt1"),
                CatalogLink("Ftp", "ftp://example.com/x"),
                CatalogLink("", "https://example.com/nameless"),
                CatalogLink("TMDB", "http://themoviedb.org/movie/1"),
            ),
        )

        assertEquals(
            listOf(
                CatalogMenuEntry(T.mediaMenu.viewDetails, CatalogMenuAction.ViewDetails),
                CatalogMenuEntry(T.explore.detail.watchTrailer, CatalogMenuAction.Trailer("https://www.youtube.com/watch?v=abc")),
                CatalogMenuEntry(T.explore.detail.openOn("IMDb"), CatalogMenuAction.Link("https://imdb.com/title/tt1")),
                CatalogMenuEntry(T.explore.detail.openOn("TMDB"), CatalogMenuAction.Link("http://themoviedb.org/movie/1")),
                CatalogMenuEntry(T.explore.addToWatchlist, CatalogMenuAction.Watchlist(add = true)),
            ),
            menu().entries(item, loaded = true),
        )
    }

    @Test
    fun withoutABrowserThereAreNoLinksAndNoTrailerUnlessTheYoutubeAppIsInstalled() = runTest(scheduler) {
        source.membership = true
        val state = MutableStateFlow(CatalogSourcesState(connected = listOf(source)))
        val item = source.item("Matrix").copy(
            trailerUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            links = listOf(CatalogLink("IMDb", "https://imdb.com/title/tt1")),
        )

        val noApp = CatalogItemMenu(state, candidates, BrowserHost(hasBrowser = false, youTube = false), backgroundScope).entries(item, loaded = true)
        assertEquals(listOf(CatalogMenuAction.ViewDetails, CatalogMenuAction.Watchlist(add = false)), noApp.map { it.action })

        val withApp = CatalogItemMenu(state, candidates, BrowserHost(hasBrowser = false, youTube = true), backgroundScope).entries(item, loaded = true)
        assertEquals(
            listOf(CatalogMenuAction.ViewDetails, CatalogMenuAction.Trailer("youtube://www.youtube.com/watch?v=dQw4w9WgXcQ"), CatalogMenuAction.Watchlist(add = false)),
            withApp.map { it.action },
        )
    }
}
