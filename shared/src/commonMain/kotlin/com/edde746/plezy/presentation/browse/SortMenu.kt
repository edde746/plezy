package com.edde746.plezy.presentation.browse

import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.strings.T

/**
 * A sort menu: the one model of every sort control (Libraries' Browse, a hub's View all, an Explore shelf's View all),
 * so each reads, checks and picks alike.
 *
 * The page lists its items in [sort]'s order ([descending]), or in its own order while [sort] is null: [own] where that
 * order is one of [sorts] ([ownDescending]: Plex's `default` sort, a Recently Added hub's Date Added), else unknown.
 * The order shown ([shown]) is the one in effect, which the chip names and the menu checks.
 *
 * The menu's [rows], in order: Clear while a sort is picked (the page's own order again); Ascending and Descending,
 * always, the direction shown checked (none while the page's order is unknown); then under Sort By each of [sorts], the
 * one shown checked. A pick ([pick]): Ascending or Descending turns the order shown, else the first of [sorts] while
 * none is; an order takes its own direction from the page's own order ([MediaSort.pickedDescending]), else keeps the
 * direction; a pick of what is already shown changes nothing.
 */
data class SortMenu(
    val sorts: List<MediaSort>,
    val sort: MediaSort? = null,
    val descending: Boolean = false,
    val own: MediaSort? = null,
    val ownDescending: Boolean = false,
) {
    /** The order the items are in: the picked sort, else the page's own where known. */
    val shown: MediaSort? get() = sort ?: own

    /** Whether [shown] runs descending. */
    val shownDescending: Boolean get() = if (sort != null) descending else own != null && ownDescending

    /** The chip's text: the order shown, else Sort. */
    val label: String get() = shown?.title ?: T.libraries.sort

    /** The chip as a screen reader hears it: "Sort By: Title, Ascending", else Sort. */
    val spoken: String
        get() = shown?.let { "${T.libraries.sortBy}: ${it.title}, ${if (shownDescending) T.libraries.descending else T.libraries.ascending}" }
            ?: T.libraries.sort

    val rows: List<SortRow> = buildList {
        if (sort != null) add(SortRow(CLEAR, T.common.clear, MenuIcon.CLOSE))
        if (sorts.isEmpty()) return@buildList
        val shown = shown
        for (down in listOf(false, true)) {
            add(
                SortRow(
                    if (down) DESCENDING else ASCENDING,
                    if (down) T.libraries.descending else T.libraries.ascending,
                    if (down) MenuIcon.ARROW_DOWN else MenuIcon.ARROW_UP,
                    selected = shown != null && down == shownDescending,
                    // After Clear, a group of their own.
                    heading = "".takeIf { !down && sort != null },
                ),
            )
        }
        sorts.forEachIndexed { index, it ->
            add(SortRow(it.key, it.title, selected = it.key == shown?.key, heading = T.libraries.sortBy.takeIf { index == 0 }))
        }
    }

    /** What picking [rows]' [index] sets; null where it changes nothing. */
    fun pick(index: Int): SortPick? {
        val row = rows.getOrNull(index) ?: return null
        val shown = shown
        return when (row.name) {
            CLEAR -> SortPick(null, false)
            ASCENDING, DESCENDING -> {
                val down = row.name == DESCENDING
                if (shown != null && down == shownDescending) null else SortPick(shown ?: sorts.first(), down)
            }
            else -> {
                val picked = sorts.first { it.key == row.name }
                if (picked.key == shown?.key) null else SortPick(picked, picked.pickedDescending(sort, descending))
            }
        }
    }

    companion object {
        const val CLEAR = "clear"
        const val ASCENDING = "ascending"
        const val DESCENDING = "descending"
    }
}

/**
 * One row of a [SortMenu]: its [name] (its harness name: `clear`, `ascending`, `descending` or the order's key), its
 * [label] and [icon], whether it is [selected], and the [heading] of the group it starts (empty: after a divider alone).
 */
data class SortRow(
    val name: String,
    val label: String,
    val icon: MenuIcon? = null,
    val selected: Boolean = false,
    val heading: String? = null,
)

/** A [SortMenu] pick: [sort] (null: the page's own order) in [descending]. */
data class SortPick(val sort: MediaSort?, val descending: Boolean)
