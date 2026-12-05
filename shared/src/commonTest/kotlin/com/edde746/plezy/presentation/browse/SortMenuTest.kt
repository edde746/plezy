package com.edde746.plezy.presentation.browse

import com.edde746.plezy.model.MediaSort
import com.edde746.plezy.strings.T
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val title = MediaSort("titleSort", "Title", defaultDirection = "asc")
private val added = MediaSort("addedAt", "Date Added", defaultDirection = "desc")
private val sorts = listOf(title, added)

private fun SortMenu.index(name: String) = rows.indexOfFirst { it.name == name }

private fun SortMenu.checked() = rows.filter { it.selected }.map { it.name }

class SortMenuTest {
    @Test
    fun `the directions show from the first open whatever the pages own order`() {
        val unknown = SortMenu(sorts)
        assertEquals(listOf(SortMenu.ASCENDING, SortMenu.DESCENDING, "titleSort", "addedAt"), unknown.rows.map { it.name })
        assertEquals(emptyList(), unknown.checked(), "an unknown order checks nothing")
        assertEquals(T.libraries.sort, unknown.label)

        val known = SortMenu(sorts, own = added, ownDescending = true)
        assertEquals(listOf(SortMenu.ASCENDING, SortMenu.DESCENDING, "titleSort", "addedAt"), known.rows.map { it.name }, "no Clear: nothing is picked")
        assertEquals(listOf(SortMenu.DESCENDING, "addedAt"), known.checked())
        assertEquals("Date Added", known.label)
        assertEquals("${T.libraries.sortBy}: Date Added, ${T.libraries.descending}", known.spoken)
    }

    @Test
    fun `a picked sort leads with clear and groups the directions and the orders`() {
        val menu = SortMenu(sorts, sort = title, descending = true)
        assertEquals(listOf(SortMenu.CLEAR, SortMenu.ASCENDING, SortMenu.DESCENDING, "titleSort", "addedAt"), menu.rows.map { it.name })
        assertEquals(listOf(null, "", null, T.libraries.sortBy, null), menu.rows.map { it.heading })
        assertEquals(listOf(MenuIcon.CLOSE, MenuIcon.ARROW_UP, MenuIcon.ARROW_DOWN, null, null), menu.rows.map { it.icon })
        assertEquals(listOf(SortMenu.DESCENDING, "titleSort"), menu.checked())
        assertEquals(SortPick(null, false), menu.pick(menu.index(SortMenu.CLEAR)))
    }

    @Test
    fun `a direction turns the order shown and from an unknown order sorts by the first`() {
        val unknown = SortMenu(sorts)
        assertEquals(SortPick(title, true), unknown.pick(unknown.index(SortMenu.DESCENDING)))
        assertEquals(SortPick(title, false), unknown.pick(unknown.index(SortMenu.ASCENDING)))

        val known = SortMenu(sorts, own = added, ownDescending = true)
        assertEquals(SortPick(added, false), known.pick(known.index(SortMenu.ASCENDING)))
        assertNull(known.pick(known.index(SortMenu.DESCENDING)), "the direction shown changes nothing")
    }

    @Test
    fun `an order takes its own direction from the pages order then keeps the one in effect`() {
        assertEquals(SortPick(added, true), SortMenu(sorts).pick(SortMenu(sorts).index("addedAt")), "Date Added newest first")
        val picked = SortMenu(sorts, sort = added, descending = false)
        assertEquals(SortPick(title, false), picked.pick(picked.index("titleSort")), "another order keeps ascending")
        assertNull(picked.pick(picked.index("addedAt")), "the order shown changes nothing")
        val own = SortMenu(sorts, own = added, ownDescending = true)
        assertNull(own.pick(own.index("addedAt")), "the page's own order shown changes nothing")
    }

    @Test
    fun `no orders no rows`() {
        assertEquals(emptyList(), SortMenu(emptyList()).rows)
    }
}
