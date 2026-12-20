package com.edde746.plezy.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.edde746.plezy.app.AppSession
import com.edde746.plezy.model.FormFactor
import com.edde746.plezy.presentation.navigation.Route
import com.edde746.plezy.presentation.settings.HomeRowOrderItem
import com.edde746.plezy.presentation.settings.HomeRowOrderPage
import com.edde746.plezy.settings.HomeRowSlot
import com.edde746.plezy.strings.T
import com.edde746.plezy.ui.adaptive.LocalWindowLayout
import com.edde746.plezy.ui.components.GroupGap
import com.edde746.plezy.ui.components.GroupRow
import com.edde746.plezy.ui.components.ItemMenuEntry
import com.edde746.plezy.ui.components.OrderedRow
import com.edde746.plezy.ui.components.OrderedRowActions
import com.edde746.plezy.ui.components.PlezyToggleSurface
import com.edde746.plezy.ui.components.ReorderState
import com.edde746.plezy.ui.components.RowSwitch
import com.edde746.plezy.ui.components.rememberReorderState
import com.edde746.plezy.ui.components.reorderHandle
import com.edde746.plezy.ui.components.reorderItem
import com.edde746.plezy.ui.icons.PlezyIcons
import com.edde746.plezy.ui.probe.layoutProbe
import dev.edde746.focus.FocusMemory
import dev.edde746.focus.RestoreFocus
import dev.edde746.focus.rememberFocus
import dev.edde746.focus.rememberFocusMemory
import kotlinx.coroutines.launch

/**
 * Settings → Appearance → Home Screen Order ([com.edde746.plezy.presentation.settings.SettingsPageId.HOME_ROW_ORDER]):
 * lets the user reorder and show/hide Home screen row sections with TV ↑/↓ buttons or drag handles,
 * plus a one-click Reset to Default action.
 */
@Composable
internal fun HomeRowOrderScreen(app: AppSession, route: Route) {
    val store = retainedStore(app, route, "settings.homeRowOrder", { app.settings.homeRowOrder() }, HomeRowOrderPage::release) ?: return
    val state by store.state.collectAsState()
    val memory = rememberFocusMemory()
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val toasts = remember { SettingsToasts() }
    val tv = LocalWindowLayout.current.formFactor == FormFactor.TV
    val reorder = rememberReorderState(GroupGap)
    val rows = state.rows
    val currentRows by rememberUpdatedState(rows)

    SettingsPageFrame(T.settings.homeRowOrder, app, hub = false, toasts = toasts, scrolled = { list.canScrollBackward }) {
        SettingsList(state = list) {
            settingsGroup(
                "home_rows",
                null,
                rows.mapIndexed { index, item ->
                    SettingsItem(item.slot.key) { shape ->
                        HomeOrderRow(
                            item = item,
                            index = index,
                            count = rows.size,
                            shape = shape,
                            reorder = reorder,
                            memory = memory,
                            draggable = !tv && rows.size > 1,
                            tv = tv,
                            onMove = { toIndex -> store.move(item.slot, toIndex) },
                            onVisible = { visible -> store.setVisible(item.slot, visible) },
                        )
                    }
                },
            )
            settingsGroup(
                "home_rows_actions",
                null,
                listOf(
                    SettingsItem("reset_default") { shape ->
                        GroupRow(
                            title = T.settings.homeRowResetDefault,
                            onClick = {
                                store.resetToDefault()
                                scope.launch {
                                    list.scrollToItem(0)
                                    withFrameNanos { }
                                    val firstKey = currentRows.firstOrNull()?.slot?.key
                                    if (firstKey == null || !memory.focus(firstKey)) {
                                        val rowKeys = currentRows.mapTo(HashSet()) { it.slot.key }
                                        val visibleKey = list.layoutInfo.visibleItemsInfo
                                            .firstOrNull { it.key is String && it.key in rowKeys }
                                            ?.key as? String
                                        visibleKey?.let(memory::focus)
                                    }
                                }
                            },
                            modifier = Modifier
                                .rememberFocus(memory, "reset_default")
                                .layoutProbe("settings.homeOrder.reset"),
                            shape = shape,
                            subtitle = T.settings.homeRowResetDefaultDescription,
                            icon = PlezyIcons.Refresh,
                            enabled = state.isCustom,
                        )
                    },
                ),
            )
        }
    }
    RestoreFocus(memory, ready = rows.isNotEmpty(), fallback = rows.firstOrNull()?.slot?.key)
}

@Composable
private fun HomeOrderRow(
    item: HomeRowOrderItem,
    index: Int,
    count: Int,
    shape: Shape,
    reorder: ReorderState,
    memory: FocusMemory,
    draggable: Boolean,
    tv: Boolean,
    onMove: (toIndex: Int) -> Unit,
    onVisible: (Boolean) -> Unit,
) {
    val probe = "settings.homeOrder.row.$index"
    val key = item.slot.key
    val title = slotTitle(item.slot)
    val subtitle = slotDescription(item.slot)
    val actions = OrderedRowActions(
        moveUp = ItemMenuEntry(T.libraries.moveUp, "up", icon = PlezyIcons.ArrowUpward) { onMove(index - 1) },
        moveDown = ItemMenuEntry(T.libraries.moveDown, "down", icon = PlezyIcons.ArrowDownward) { onMove(index + 1) },
        moveUpName = T.libraries.moveUpNamed(title),
        moveDownName = T.libraries.moveDownNamed(title),
        canMoveUp = index > 0,
        canMoveDown = index < count - 1,
        more = emptyList(),
    )
    OrderedRow(
        actions = actions,
        title = title,
        moreLabel = T.libraries.moreActionsNamed(title),
        probe = probe,
        index = index,
        shape = shape,
        onClick = if (tv && item.canToggle) ({ onVisible(!item.visible) }) else null,
        modifier = Modifier.reorderItem(reorder, key, index),
        surfaceModifier = Modifier.rememberFocus(memory, key).layoutProbe(probe),
        contentTitle = false,
        trailing = {
            PlezyToggleSurface(
                item.visible,
                onVisible,
                Modifier
                    .layoutProbe("$probe.switch")
                    .semantics { contentDescription = title },
                shape = CircleShape,
                color = Color.Transparent,
                contentColor = LocalContentColor.current,
                enabled = item.canToggle,
            ) {
                Box(Modifier.padding(horizontal = 6.dp, vertical = 2.dp)) { RowSwitch(item.visible, enabled = item.canToggle) }
            }
        },
    ) {
        if (draggable) {
            DragHandleIcon(
                T.libraries.dragToReorderNamed(title),
                Modifier
                    .layoutProbe("$probe.handle")
                    .reorderHandle(reorder, key, index, count) { _, to -> onMove(to) },
            )
        }
        Row(
            Modifier.weight(1f).padding(start = if (draggable) 0.dp else 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                slotIcon(item.slot),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = LocalContentColor.current,
            )
            RowText(title, subtitle, Modifier.weight(1f, fill = false), contentTitle = false, contentSubtitle = false)
        }
    }
}

private fun slotTitle(slot: HomeRowSlot): String = when (slot) {
    HomeRowSlot.CONTINUE_WATCHING -> T.settings.homeRowContinueWatching
    HomeRowSlot.RECENTLY_ADDED_TV -> T.settings.homeRowRecentlyAddedTv
    HomeRowSlot.RECENTLY_ADDED_MOVIES -> T.settings.homeRowRecentlyAddedMovies
    HomeRowSlot.WATCHLIST -> T.settings.homeRowWatchlist
    HomeRowSlot.OTHER_VIDEO -> T.settings.homeRowOtherVideo
    HomeRowSlot.MUSIC -> T.settings.homeRowMusic
}

private fun slotDescription(slot: HomeRowSlot): String = when (slot) {
    HomeRowSlot.CONTINUE_WATCHING -> T.settings.homeRowContinueWatchingDescription
    HomeRowSlot.RECENTLY_ADDED_TV -> T.settings.homeRowRecentlyAddedTvDescription
    HomeRowSlot.RECENTLY_ADDED_MOVIES -> T.settings.homeRowRecentlyAddedMoviesDescription
    HomeRowSlot.WATCHLIST -> T.settings.homeRowWatchlistDescription
    HomeRowSlot.OTHER_VIDEO -> T.settings.homeRowOtherVideoDescription
    HomeRowSlot.MUSIC -> T.settings.homeRowMusicDescription
}

private fun slotIcon(slot: HomeRowSlot): ImageVector = when (slot) {
    HomeRowSlot.CONTINUE_WATCHING -> PlezyIcons.PlayCircle
    HomeRowSlot.RECENTLY_ADDED_TV -> PlezyIcons.Tv
    HomeRowSlot.RECENTLY_ADDED_MOVIES -> PlezyIcons.Movie
    HomeRowSlot.WATCHLIST -> PlezyIcons.Bookmark
    HomeRowSlot.OTHER_VIDEO -> PlezyIcons.AutoAwesome
    HomeRowSlot.MUSIC -> PlezyIcons.MusicNote
}
