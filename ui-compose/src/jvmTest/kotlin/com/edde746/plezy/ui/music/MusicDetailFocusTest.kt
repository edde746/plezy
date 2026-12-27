package com.edde746.plezy.ui.music

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.unit.dp
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.presentation.theme.Appearance
import com.edde746.plezy.presentation.theme.AppearanceSettings
import com.edde746.plezy.ui.adaptive.AdaptiveLayout
import com.edde746.plezy.ui.backOwner
import com.edde746.plezy.ui.components.OverlayHostBox
import com.edde746.plezy.ui.navigation.NavigationScaffold
import com.edde746.plezy.ui.theme.LocalAppearance
import com.edde746.plezy.ui.theme.PlezyTheme
import dev.edde746.focus.LocalScreenFocus
import dev.edde746.focus.ScreenFocus
import dev.edde746.focus.arrowKeyFocus
import dev.edde746.focus.focusGate
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.detail.DetailFixture
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.PLAYLIST
import com.edde746.plezy.ui.music.MusicPlaylistFocusTest.Companion.SERVER
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A long music page on TV: its header, scrolled off and back, takes no focus from the list, and the page the user comes
 * back to focuses what it was left from.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class MusicDetailFocusTest {
    private val tracks = (1..TRACKS).map { MediaItem(id = "t$it", backend = BackendKind.JELLYFIN, kind = MediaKind.TRACK, title = "Track $it", serverId = SERVER, index = it) }
    private val albums = (1..TRACKS).map { MediaItem(id = "a$it", backend = BackendKind.JELLYFIN, kind = MediaKind.ALBUM, title = "Album $it.", serverId = SERVER) }
    private val screens = MusicPlaylistFocusTest.musicScreens(tracks, albums)
    private val store = screens.playlist(Route.MusicPlaylist(SERVER, PLAYLIST)) { _, _ -> }
    private val menu = DetailFixture.movie(true).menu

    /** Whether the page shows, or another one over it. */
    private var shown by mutableStateOf(true)

    @Test
    fun goingUpAnAlbumStopsAtEveryTrackAsTheHeaderComesBack() = runComposeUiTest {
        val album = screens.album(Route.MusicAlbum(SERVER, "album"))
        page { CompositionLocalProvider(LocalBringIntoViewSpec provides Pivot) { AlbumScreen(album, menu, onBack = {}) } }
        downTo(track(TRACKS))
        onNode(play).assertDoesNotExist()
        for (track in TRACKS - 1 downTo 1) {
            key(Key.DirectionUp)
            onNode(track(track)).assertIsFocused()
        }
        onNode(play).assertExists()
    }

    /** Up from far down a playlist onto the header's buttons brings the page back to its top, the title where it opened. */
    @Test
    fun upOntoTheHeaderBringsThePlaylistBackToItsTop() = runComposeUiTest {
        page()
        val title = onNodeWithText("Plezy Mix").getBoundsInRoot()
        downTo(track(20))
        repeat(TRACKS) { key(Key.DirectionUp) }
        onNode(track(1) and isFocused()).assertDoesNotExist()
        assertEquals(title, onNodeWithText("Plezy Mix").getBoundsInRoot())
    }

    /** Up from far down an artist's albums onto the header's buttons, under a keyboard's scrolling, brings the page back to its top. */
    @Test
    fun upOntoTheHeaderBringsTheArtistBackToItsTop() = runComposeUiTest {
        val artist = screens.artist(Route.MusicArtist(SERVER, "artist"))
        page { ArtistScreen(artist, menu, onBack = {}) }
        // The store's one item stands for the artist too, so its name is "Album".
        val title = onNodeWithText("Album").getBoundsInRoot()
        repeat(5) { key(Key.DirectionDown) }
        onNode(play).assertDoesNotExist()
        repeat(5) { key(Key.DirectionUp) }
        onNode(isFocused() and (hasText(T.common.shuffle) or hasContentDescription(T.common.shuffle) or hasText(T.common.play))).assertExists()
        assertEquals(title, onNodeWithText("Album").getBoundsInRoot())
    }

    /**
     * Left from Play, the first of an artist's buttons, goes into the TV navigation column beside the page, never to an
     * album card further down that lies more to the left.
     */
    @Test
    fun leftFromAnArtistsPlayGoesToTheNavigationColumn() = towardTheColumn(LayoutDirection.Ltr)

    /** Right to left, the column on the right: Right from Play goes into it, Left to Shuffle. */
    @Test
    fun inARightToLeftLayoutRightFromAnArtistsPlayGoesToTheNavigationColumn() = towardTheColumn(LayoutDirection.Rtl)

    private fun towardTheColumn(direction: LayoutDirection) = runComposeUiTest {
        val artist = screens.artist(Route.MusicArtist(SERVER, "artist"))
        setContent {
            val owner = remember { backOwner() }
            CompositionLocalProvider(LocalNavigationEventDispatcherOwner provides owner, LocalLayoutDirection provides direction) {
                PlezyTheme {
                    Box(Modifier.size(960.dp, 540.dp)) {
                        AdaptiveLayout(FormFactor.TV, Modifier.arrowKeyFocus()) {
                            CompositionLocalProvider(LocalAppearance provides Appearance.of(AppearanceSettings(), FormFactor.TV, supporterUnlocked = false)) {
                                OverlayHostBox {
                                    NavigationScaffold(TopLevelDestination.entries, TopLevelDestination.LIBRARIES, onSelect = {}, showNavigation = true, atRoot = false) {
                                        val screen = remember { ScreenFocus { true } }
                                        Box(Modifier.fillMaxSize().then(screen.modifier).focusGate { true }) {
                                            CompositionLocalProvider(LocalScreenFocus provides screen) { ArtistScreen(artist, menu, onBack = {}) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
        val toColumn = if (direction == LayoutDirection.Ltr) Key.DirectionLeft else Key.DirectionRight
        val toShuffle = if (direction == LayoutDirection.Ltr) Key.DirectionRight else Key.DirectionLeft
        onNode(play).assertIsFocused()
        key(toShuffle)
        onNode((hasText(T.common.shuffle) or hasContentDescription(T.common.shuffle)) and hasClickAction()).assertIsFocused()
        key(toColumn)
        onNode(play).assertIsFocused()
        key(toColumn)
        val libraries = TopLevelDestination.LIBRARIES.label
        onNode(isFocused() and (hasText(libraries) or hasContentDescription(libraries))).assertExists()
    }

    @Test
    fun comingBackToAnArtistFocusesTheAlbumOpenedFromIt() = runComposeUiTest {
        val artist = screens.artist(Route.MusicArtist(SERVER, "artist"))
        page { ArtistScreen(artist, menu, onBack = {}) }
        repeat(5) { key(Key.DirectionDown) }
        val left = onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.ContentDescription]
        onNode(play).assertDoesNotExist()
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        assertEquals(left, onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription))
    }

    @Test
    fun leavingEditModeFocusesPlay() = runComposeUiTest {
        page()
        store.edit(true)
        waitForIdle()
        store.edit(false)
        waitForIdle()
        onNode(play).assertIsFocused()
    }

    /** With Play off the screen, leaving Edit mode keeps the focus in the list. */
    @Test
    fun leavingEditModeFarDownTheListKeepsFocusOnATrack() = runComposeUiTest {
        page()
        downTo(track(20))
        store.edit(true)
        waitForIdle()
        store.edit(false)
        waitForIdle()
        onNode(track(20)).assertIsFocused()
    }

    private val play = hasText(T.common.play) and hasClickAction()

    private fun track(number: Int) = hasText("Track $number") and hasClickAction()

    private fun ComposeUiTest.page(content: @Composable () -> Unit = { MusicPlaylistScreen(store, menu, onBack = {}) }) {
        setContent {
            TvFrame {
                val screens = rememberSaveableStateHolder()
                if (shown) screens.SaveableStateProvider("page") { content() }
            }
        }
        waitForIdle()
    }

    /** Presses Down until [target] has focus. */
    private fun ComposeUiTest.downTo(target: SemanticsMatcher) {
        // A few more than the tracks: the header's lines come first.
        repeat(TRACKS + 5) {
            if (onAllNodes(target and isFocused()).fetchSemanticsNodes().isEmpty()) key(Key.DirectionDown)
        }
        onNode(target).assertIsFocused()
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private companion object {
        const val TRACKS = 30

        /** Android TV's scrolling for focus: the focused row a third down the list, the rows before it in view above it. */
        val Pivot = object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - containerSize * 0.3f
        }
    }
}
