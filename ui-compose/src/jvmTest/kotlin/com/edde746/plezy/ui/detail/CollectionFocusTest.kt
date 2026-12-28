package com.edde746.plezy.ui.detail

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.unit.dp
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.navigationevent.DirectNavigationEventInput
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.detail.CollectionStore
import com.edde746.plezy.presentation.detail.OfflineCollectionSource
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.card
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

/**
 * A collection's page on TV under the remote: focus starts on its first title with the page at its top, Up from the
 * first row reaches Play, Back from a title goes to Play, and each card tells its row and column. An empty collection
 * says so. Until its first page is in, the page is its loading indicator alone.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class CollectionFocusTest {
    private val back = DirectNavigationEventInput()
    private val store = store((1..12).map { movie("m$it", "Movie $it") })

    private fun store(items: List<MediaItem>) = CollectionStore(
        Route.CollectionDetail(ServerId(SERVER), COLLECTION),
        collectionServer(items).let { server -> { server } },
        { CardOptions() },
        launchQueue = { _, _ -> error("not played") },
        collectionsChanged = emptyFlow(),
        parentScope = CoroutineScope(Dispatchers.Unconfined),
    )

    @Test
    fun focusStartsOnTheFirstTitleAndUpReachesPlay() = runComposeUiTest {
        collection()
        onNode(card("Movie 1")).assertIsFocused()
        key(Key.DirectionUp)
        onNode(play).assertIsFocused()
    }

    /**
     * Under Android TV's scrolling for focus the page opens at its top, its description under the heading, and a remote
     * that has been down the titles finds it there again on Play.
     */
    @Test
    fun thePageOpensAtItsTopAndUpBringsItBack() = runComposeUiTest {
        val described = store((1..24).map { movie("m$it", "Movie $it") })
        setContent {
            TvFrame(back) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides Pivot) {
                    CollectionPage(described, onBack = {}, onOpen = {}, onMenu = {})
                }
            }
        }
        waitForIdle()
        onNode(card("Movie 1")).assertIsFocused()
        fun top(matcher: SemanticsMatcher) = onNode(matcher).fetchSemanticsNode().positionInRoot.y
        val description = hasText(SUMMARY)
        val opened = top(description)
        val heading = onNode(hasText("Saga")).fetchSemanticsNode()
        assertTrue(opened >= heading.positionInRoot.y + heading.size.height, "the description starts under the heading")

        repeat(3) { key(Key.DirectionDown) }
        onNode(card("Movie 1")).assertDoesNotExist()
        repeat(4) { key(Key.DirectionUp) }
        onNode(play).assertIsFocused()
        assertEquals(opened, top(description))
    }

    /**
     * In a narrow window at the roomiest library density a music collection's square cover leaves no room beside it:
     * Play and Shuffle stand in a row of their own under it, both on screen.
     */
    @Test
    fun aNarrowWindowKeepsPlayAndShuffleUnderTheCover() = runComposeUiTest {
        val albums = store((1..3).map { movie("m$it", "Album $it").copy(kind = MediaKind.ALBUM) })
        setContent { NarrowFrame { CollectionPage(albums, onBack = {}, onOpen = {}, onMenu = {}) } }
        waitForIdle()
        // Here the cover takes the whole width, the description's too: the buttons under it have theirs.
        for (button in listOf(play, hasContentDescription(T.common.shuffle) and hasClickAction())) {
            onNode(button).assertIsDisplayed()
            val bounds = onNode(button).getBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 40.dp && bounds.right <= 320.dp, "$bounds within the page")
        }
    }

    /** A downloads folder's two buttons, its watched mark's in words, take that row too. */
    @Test
    fun aNarrowWindowKeepsADownloadsFoldersButtonsUnderTheCover() = runComposeUiTest {
        val folder = downloads((1..3).map { movie("m$it", "Movie $it") })
        setContent { NarrowFrame { CollectionPage(folder, onBack = {}, onOpen = {}, onMenu = {}) } }
        waitForIdle()
        val description = onNode(hasText(SUMMARY)).getBoundsInRoot()
        for (button in listOf(hasText(T.mediaMenu.markAsWatched), hasContentDescription(T.downloads.deleteCollectionDownloads)).map { it and hasClickAction() }) {
            onNode(button).assertIsDisplayed()
            val bounds = onNode(button).getBoundsInRoot()
            assertTrue(bounds.right - bounds.left >= 40.dp && bounds.top > description.bottom, "$bounds under $description")
        }
    }

    /** A collection's downloads folder holding [items], unwatched. */
    private fun downloads(items: List<MediaItem>) = CollectionStore(
        Route.CollectionDetail(ServerId(SERVER), COLLECTION, offline = true),
        { null },
        { CardOptions() },
        launchQueue = { _, _ -> error("not played") },
        collectionsChanged = emptyFlow(),
        parentScope = CoroutineScope(Dispatchers.Unconfined),
        offline = object : OfflineCollectionSource {
            override val changes = emptyFlow<Any?>()
            override suspend fun metadata(serverId: ServerId, collectionId: String) =
                MediaItem(id = COLLECTION, backend = BackendKind.JELLYFIN, kind = MediaKind.COLLECTION, title = "Saga", serverId = SERVER, summary = SUMMARY)
            override fun items(folder: MediaItem) = items
            override fun artwork(serverId: ServerId, path: String?): String? = null
            override suspend fun setWatched(folder: MediaItem, watched: Boolean) = error("not marked")
            override suspend fun delete(folder: MediaItem) = error("not deleted")
        },
    )

    /** A phone held upright, 320 dp wide, its library density the roomiest. */
    @Composable
    private fun NarrowFrame(content: @Composable () -> Unit) {
        val owner = remember { backOwner(NavigationEventDispatcher()) }
        CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner) {
            PlezyTheme {
                Box(Modifier.size(320.dp, 640.dp)) {
                    AdaptiveLayout(FormFactor.HANDHELD) {
                        val appearance = Appearance.of(AppearanceSettings(), FormFactor.HANDHELD, supporterUnlocked = false).copy(libraryDensity = 5)
                        CompositionLocalProvider(LocalAppearance provides appearance) { OverlayHostBox(content = content) }
                    }
                }
            }
        }
    }

    @Test
    fun backFromATitleGoesToPlay() = runComposeUiTest {
        collection()
        key(Key.DirectionRight)
        onNode(card("Movie 2")).assertIsFocused()
        runOnIdle { back.backCompleted() }
        waitForIdle()
        onNode(play).assertIsFocused()
    }

    @Test
    fun aCardTellsItsRowAndColumn() = runComposeUiTest {
        collection()
        val cards = onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription) and hasClickAction()).fetchSemanticsNodes()
        val columns = cards.count { it.boundsInRoot.top == cards.first().boundsInRoot.top }
        val rows = (12 + columns - 1) / columns
        val position = onNode(card("Movie 2")).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertEquals(T.accessibility.rowColumnPosition("1", "$rows", "2", "$columns"), position)
    }

    @Test
    fun anEmptyCollectionSaysItIsEmpty() = runComposeUiTest {
        val empty = store(emptyList())
        setContent { TvFrame(back) { CollectionPage(empty, onBack = {}, onOpen = {}, onMenu = {}) } }
        waitForIdle()
        onNode(hasText(T.collections.empty)).assertExists()
    }

    @Test
    fun theLoadingIndicatorShowsAloneUntilTheFirstPageIsIn() = runComposeUiTest {
        var pending: Continuation<Any?>? = null
        val items = (1..3).map { movie("m$it", "Movie $it") }
        val held = CollectionStore(
            Route.CollectionDetail(ServerId(SERVER), COLLECTION),
            collectionServer(items) { pending = it }.let { server -> { server } },
            { CardOptions() },
            launchQueue = { _, _ -> error("not played") },
            collectionsChanged = emptyFlow(),
            parentScope = CoroutineScope(Dispatchers.Unconfined),
        )
        setContent { TvFrame(back) { CollectionPage(held, onBack = {}, onOpen = {}, onMenu = {}) } }
        waitForIdle()
        onNode(loading).assertExists()
        onNode(play).assertDoesNotExist()
        onNode(card("Movie 1")).assertDoesNotExist()

        runOnIdle { checkNotNull(pending) { "the first page wasn't asked for" }.resume(LibraryPage(items, totalCount = items.size)) }
        waitForIdle()
        onNode(loading).assertDoesNotExist()
        onNode(play).assertExists()
        onNode(card("Movie 1")).assertExists()
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.collection() {
        setContent { TvFrame(back) { CollectionPage(store, onBack = {}, onOpen = {}, onMenu = {}) } }
        waitForIdle()
    }

    /** The Play button: its text, and a click action. */
    private val play: SemanticsMatcher = hasText(T.common.play) and hasClickAction()

    /** A loading indicator. */
    private val loading: SemanticsMatcher = SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo)

    private companion object {
        const val SERVER = "server-1"
        const val COLLECTION = "collection-1"
        const val SUMMARY = "Every film of the saga."

        /** Android TV's scrolling for focus: the focused element a third down the view. */
        @OptIn(ExperimentalFoundationApi::class)
        val Pivot = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - containerSize * 0.3f
        }

        fun movie(id: String, title: String) = MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = title, serverId = SERVER)

        /**
         * A server holding one collection of [items]; with [hold] its page request waits, handed over to resume with
         * the page.
         */
        fun collectionServer(items: List<MediaItem>, hold: ((Continuation<Any?>) -> Unit)? = null): MediaBackend =
            Proxy.newProxyInstance(MediaBackend::class.java.classLoader, arrayOf(MediaBackend::class.java)) { _, method, args ->
                when (method.name) {
                    "fetchItem" -> MediaItem(id = COLLECTION, backend = BackendKind.JELLYFIN, kind = MediaKind.COLLECTION, title = "Saga", serverId = SERVER, childCount = items.size, summary = SUMMARY)
                    "fetchCollectionPage" -> if (hold == null) {
                        LibraryPage(items, totalCount = items.size)
                    } else {
                        @Suppress("UNCHECKED_CAST")
                        hold(args.last() as Continuation<Any?>)
                        COROUTINE_SUSPENDED
                    }
                    "getServerId" -> SERVER
                    "toString" -> "CollectionServer"
                    "hashCode" -> 0
                    else -> null
                }
            } as MediaBackend
    }
}
