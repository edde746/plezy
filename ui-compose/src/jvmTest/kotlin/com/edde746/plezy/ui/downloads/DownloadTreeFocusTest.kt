package com.edde746.plezy.ui.downloads

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runComposeUiTest
import com.edde746.plezy.data.downloads.DownloadedMediaStatus
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.COMPLETED
import com.edde746.plezy.data.downloads.DownloadedMediaStatus.DOWNLOADING
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.downloads.DownloadNodeType
import com.edde746.plezy.presentation.downloads.DownloadRowAction
import com.edde746.plezy.presentation.downloads.DownloadTreeNode
import com.edde746.plezy.presentation.downloads.DownloadTreeRow
import com.edde746.plezy.ui.TvFrame
import com.edde746.plezy.ui.components.PlezyButton
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import kotlin.test.Test

/**
 * Manage's tree under a remote: focus comes back to the row whose page opened, and stays on a row whose button it was
 * on as that button goes, rather than jumping to the tab.
 */
@OptIn(ExperimentalTestApi::class)
class DownloadTreeFocusTest {
    private val movie = MediaItem(id = "movie", backend = BackendKind.PLEX, kind = MediaKind.MOVIE, title = "Credits Movie", serverId = "server")
    private val row = hasText("Credits Movie") and hasClickAction()

    private fun rows(status: DownloadedMediaStatus) = listOf(
        DownloadTreeRow(DownloadTreeNode("other", "Another Movie", DownloadNodeType.MOVIE, COMPLETED, metadata = movie.copy(id = "other", title = "Another Movie")), 0),
        DownloadTreeRow(DownloadTreeNode("movie", "Credits Movie", DownloadNodeType.MOVIE, status, progress = 0.5, metadata = movie), 0),
    )

    @Test
    fun aDownloadFinishingWhileItsCancelHasFocusKeepsFocusOnItsRow() = runComposeUiTest {
        var status by mutableStateOf(DOWNLOADING)
        setContent { TvFrame { Manage(rows(status)) } }
        waitForIdle()
        onNode(hasContentDescription(DownloadRowAction.CANCEL.label) and hasClickAction()).requestFocus().assertIsFocused()
        status = COMPLETED
        waitForIdle()
        onNode(row).assertIsFocused()
    }

    @Test
    fun backFromAPageOpenedFromARowFocusesThatRow() = runComposeUiTest {
        var shown by mutableStateOf(true)
        setContent {
            TvFrame {
                // The screen leaves for the title's page and comes back, as the navigator keeps it.
                val saved = rememberSaveableStateHolder()
                if (shown) saved.SaveableStateProvider("downloads") { Manage(rows(COMPLETED)) }
            }
        }
        waitForIdle()
        onNode(row).requestFocus().assertIsFocused()
        shown = false
        waitForIdle()
        shown = true
        waitForIdle()
        onNode(row).assertIsFocused()
    }

    /** The tab above the tree, where focus falls back, and the tree. */
    @Composable
    private fun Manage(rows: List<DownloadTreeRow>) {
        val memory = rememberFocusMemory()
        RestoreFocus(memory, ready = true, fallback = "tab")
        Column {
            PlezyButton("Manage", {}, Modifier.rememberFocus(memory, "tab"))
            DownloadTreeView(rows, onToggle = {}, onOpen = {}, onAction = { _, _ -> }, memory = memory)
        }
    }
}
