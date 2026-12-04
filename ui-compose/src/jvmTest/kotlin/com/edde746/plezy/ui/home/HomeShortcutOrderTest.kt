package com.edde746.plezy.ui.home

import com.edde746.plezy.ui.home.HomeShortcut.DOWNLOADS
import com.edde746.plezy.ui.home.HomeShortcut.LIBRARIES
import com.edde746.plezy.ui.home.HomeShortcut.LIVE_TV
import com.edde746.plezy.ui.home.HomeShortcut.REFRESH
import com.edde746.plezy.ui.home.HomeShortcut.SERVER_TASKS
import com.edde746.plezy.ui.home.HomeShortcut.WATCH_TOGETHER
import kotlin.test.Test
import kotlin.test.assertEquals

/** Home's shortcut row: Live TV and Watch Together lead, then the libraries; Refresh ends it on TV. */
class HomeShortcutOrderTest {
    @Test
    fun onTvLiveTvAndWatchTogetherLeadAndRefreshEndsTheRow() {
        assertEquals(
            listOf(LIVE_TV, WATCH_TOGETHER, LIBRARIES, DOWNLOADS, SERVER_TASKS, REFRESH),
            homeShortcutOrder(tv = true, liveTv = true, downloads = true),
        )
        assertEquals(
            listOf(WATCH_TOGETHER, LIBRARIES, SERVER_TASKS, REFRESH),
            homeShortcutOrder(tv = true, liveTv = false, downloads = false),
        )
    }

    @Test
    fun offTvThereIsNoRefresh() {
        assertEquals(
            listOf(LIVE_TV, WATCH_TOGETHER, LIBRARIES, DOWNLOADS, SERVER_TASKS),
            homeShortcutOrder(tv = false, liveTv = true, downloads = true),
        )
        assertEquals(
            listOf(WATCH_TOGETHER, LIBRARIES, DOWNLOADS, SERVER_TASKS),
            homeShortcutOrder(tv = false, liveTv = false, downloads = true),
        )
    }
}
