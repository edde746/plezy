package com.edde746.plezy.ui.downloads

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.app.openDownloaded
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.navigation.TopLevelDestination
import com.edde746.plezy.ui.components.LocalScrollToTop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map

/**
 * The Downloads destination ([DownloadsScreen]); what a title opens is [openDownloaded]'s.
 */
@Composable
fun DownloadsDestination(app: AppSession, modifier: Modifier = Modifier) {
    val store = app.downloadsStore() ?: return
    // Downloads picked again while it shows: its lists go back to their tops.
    val toTop = remember(app) { app.navigator.reselected.filter { it == TopLevelDestination.DOWNLOADS }.map { } }
    CompositionLocalProvider(LocalScrollToTop provides toTop) {
        DownloadsScreen(
            store,
            onSyncRules = { app.navigator.navigate(Route.SyncRules) },
            onOpen = app::openDownloaded,
            modifier = modifier,
            onPlayTracks = app.musicScreens::playDownloaded,
        )
    }
}
