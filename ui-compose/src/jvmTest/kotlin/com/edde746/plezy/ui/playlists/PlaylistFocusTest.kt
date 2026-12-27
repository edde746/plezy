package com.edde746.plezy.ui.playlists

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.navigationevent.DirectNavigationEventInput
import androidx.compose.runtime.getValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.presentation.browse.CardOptions
import com.edde746.plezy.presentation.playlists.PlaylistDetailStore
import com.edde746.plezy.strings.T
import com.edde746.plezy.strings.isolate
import com.edde746.plezy.ui.TvFrame
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocusMemory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import java.lang.reflect.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * A playlist on TV under the remote: the page opens with focus on Play. In Edit mode focus starts on the first row
 * (Down from Done goes there too, never to a ✕); from a row Right goes to its ✕, then to its ↑ and ↓ (no drag handle),
 * and ↓ moves the row a place with focus staying on it; Back leaves Edit mode before the page. Outside Edit mode the
 * rows have neither ✕ nor arrows, and Done leaves Edit mode.
 */
@OptIn(ExperimentalTestApi::class)
class PlaylistFocusTest {
    private val store = storeOf("First", "Second", "Third")
    private val back = DirectNavigationEventInput()

    @Test
    fun focusStartsOnTheFirstRow() = runComposeUiTest {
        playlist()
        onNodeWithText("First").assertIsFocused()
    }

    @Test
    fun thePageOpensWithFocusOnPlay() = runComposeUiTest {
        page()
        onNode(hasText(T.common.play) and hasClickAction()).assertIsFocused()
    }

    /** Up from the first entry goes back to Play, never to the actions after it (Delete playlist, one OK from asking). */
    @Test
    fun upFromTheFirstEntryGoesToPlay() = runComposeUiTest {
        page()
        key(Key.DirectionDown)
        onNodeWithText("First").assertIsFocused()
        key(Key.DirectionUp)
        onNode(hasText(T.common.play) and hasClickAction()).assertIsFocused()
    }

    @Test
    fun downFromDoneGoesToTheFirstRow() = runComposeUiTest {
        page()
        store.edit(true)
        waitForIdle()
        onNode(hasText(T.common.doneEditing) and hasClickAction()).assertIsFocused()
        key(Key.DirectionDown)
        onNodeWithText("First").assertIsFocused()
    }

    @Test
    fun rightFromARowGoesToItsRemoveButtonThenToTheArrowThatCanMoveIt() = runComposeUiTest {
        playlist()
        onAllNodes(handle("First")).assertCountEquals(0)
        key(Key.DirectionRight)
        onAllNodes(hasContentDescription(T.playlists.removeItem))[0].assertIsFocused()
        // The first row can't go up: its ↑ is off and focus passes it.
        key(Key.DirectionRight)
        onNode(down("First")).assertIsFocused()
    }

    @Test
    fun theDownArrowMovesTheRowWithFocusStayingOnIt() = runComposeUiTest {
        playlist()
        key(Key.DirectionRight)
        key(Key.DirectionRight)
        key(Key.DirectionCenter)
        assertEquals(listOf("Second", "First", "Third"), store.state.value.rows.map { it.card.title })
        onNode(down("First")).assertIsFocused()
    }

    @Test
    fun anEpisodesArrowsNameTheEpisodeNotItsShow() = runComposeUiTest {
        val episodes = listOf("Pilot", "Finale").mapIndexed { index, title ->
            MediaItem(id = "e$index", backend = BackendKind.JELLYFIN, kind = MediaKind.EPISODE, title = title, grandparentTitle = "Show", parentIndex = 1, index = index + 1, serverId = SERVER)
        }
        playlist(storeOver(playlistServer(episodes)))
        onNode(down("Pilot")).assertExists()
        onNode(hasContentDescription(T.libraries.moveUpNamed(isolate("Finale")))).assertExists()
        onAllNodes(down("Show")).assertCountEquals(0)
    }

    @Test
    fun backLeavesEditModeBeforeThePage() = runComposeUiTest {
        var left = false
        page { left = true }
        store.edit(true)
        waitForIdle()
        runOnIdle { back.backCompleted() }
        waitForIdle()
        assertEquals(false, store.state.value.editing)
        assertEquals(false, left)
    }

    private fun ComposeUiTest.key(key: Key) {
        onRoot().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    @Test
    fun removeButtonsAndArrowsShowOnlyInEditModeWhichDoneHoldsTheFocusOfAndLeaves() = runComposeUiTest {
        page()
        waitForIdle()
        onAllNodes(hasContentDescription(T.playlists.removeItem)).assertCountEquals(0)
        onAllNodes(down("First")).assertCountEquals(0)

        store.edit(true)
        waitForIdle()
        onAllNodes(hasContentDescription(T.playlists.removeItem)).assertCountEquals(3)
        onNode(down("First")).assertExists()
        onNode(hasText(T.common.doneEditing) and hasClickAction()).assertIsFocused()
        onAllNodes(hasContentDescription(T.playlists.delete) and isEnabled()).assertCountEquals(0)

        onNode(hasText(T.common.doneEditing) and hasClickAction()).performClick()
        waitForIdle()
        assertEquals(false, store.state.value.editing)
        onAllNodes(hasContentDescription(T.playlists.removeItem)).assertCountEquals(0)
        onNode(hasText(T.common.play) and hasClickAction()).assertIsFocused()
    }

    /** [store]'s page, its system Back through [back]; [onBack] leaves it. */
    private fun ComposeUiTest.page(store: PlaylistDetailStore = this@PlaylistFocusTest.store, onBack: () -> Unit = {}) {
        setContent { TvFrame(back) { PlaylistPage(store, onBack = onBack) } }
        waitForIdle()
    }

    /** A store over an editable video playlist of movies titled [titles]. */
    private fun storeOf(vararg titles: String) = storeOver(playlistServer(titles.map { movie(it.lowercase(), it) }))

    /** A store over [client]'s editable video playlist. */
    private fun storeOver(client: MediaBackend) = PlaylistDetailStore(
        client = { client },
        serverId = ServerId(SERVER),
        playlistId = PLAYLIST,
        cardOptions = { CardOptions() },
        play = { _, _, _ -> },
        delete = { _, _ -> },
        openMenu = {},
        back = {},
        message = { _, _ -> },
        parentScope = CoroutineScope(Dispatchers.Unconfined),
    )

    /** [store]'s rows in Edit mode as its screen composes them, with the screen's focus placement. */
    private fun ComposeUiTest.playlist(store: PlaylistDetailStore = this@PlaylistFocusTest.store) {
        store.edit(true)
        setContent {
            TvFrame {
                val memory = rememberFocusMemory()
                val state by store.state.collectAsState()
                PlaylistRows(state.rows, state.editing, state.editable, state.moving, store, memory, state.loadingMore, state.moreError, remember { EditHandles() })
                RestoreFocus(memory, ready = state.rows.isNotEmpty(), fallback = state.rows.firstOrNull()?.key)
            }
        }
    }

    /** The move handle of the row titled [title], labelled for what it does. */
    private fun handle(title: String): SemanticsMatcher = hasContentDescription(T.libraries.dragToReorderNamed(title)) and hasClickAction()

    private fun down(title: String): SemanticsMatcher = hasContentDescription(T.libraries.moveDownNamed(isolate(title)))

    internal companion object {
        const val SERVER = "server-1"
        const val PLAYLIST = "playlist-1"

        fun movie(id: String, title: String) = MediaItem(id = id, backend = BackendKind.JELLYFIN, kind = MediaKind.MOVIE, title = title, serverId = SERVER)

        /** A server holding one editable video playlist of [items]; it accepts every move, telling [moved] the item and its new index. */
        fun playlistServer(items: List<MediaItem>, moved: (MediaItem, Int) -> Unit = { _, _ -> }): MediaBackend =
            Proxy.newProxyInstance(MediaBackend::class.java.classLoader, arrayOf(MediaBackend::class.java)) { proxy, method, args ->
                when (method.name) {
                    "fetchPlaylistMetadata" -> MediaPlaylist(id = PLAYLIST, backend = BackendKind.JELLYFIN, title = "Binge", playlistType = "video")
                    "fetchPlaylistPage" -> LibraryPage(items, totalCount = items.size)
                    "movePlaylistItem" -> true.also { moved(args[1] as MediaItem, args[2] as Int) }
                    "getServerId" -> SERVER
                    "toString" -> "PlaylistServer"
                    "hashCode" -> 0
                    "equals" -> proxy === args[0]
                    else -> null
                }
            } as MediaBackend
    }
}
