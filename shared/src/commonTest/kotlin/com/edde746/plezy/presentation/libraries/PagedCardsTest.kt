package com.edde746.plezy.presentation.libraries

import com.edde746.plezy.presentation.browse.LoadState
import com.edde746.plezy.presentation.browse.PlaceholderKind
import com.edde746.plezy.presentation.browse.MediaCardUi
import com.edde746.plezy.presentation.browse.PagedCards
import com.edde746.plezy.presentation.layout.CardShape
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PagedCardsTest {
    private val made = mutableListOf<String>()

    private fun card(item: String): MediaCardUi {
        made += item
        return MediaCardUi(id = item, title = item, caption = null, shape = CardShape.POSTER, placeholder = PlaceholderKind.MOVIE, artwork = null)
    }

    @Test
    fun `a page that lands makes cards for its own items alone`() {
        val cards = PagedCards<String, MediaCardUi>()
        val first = cards.cards(mapOf(0 to "a", 1 to "b"), "key") { _, it -> card(it) }
        val second = cards.cards(mapOf(0 to "a", 1 to "b", 2 to "c"), "key") { _, it -> card(it) }
        assertEquals(listOf("a", "b", "c"), made)
        assertSame(first[0], second[0])
        assertSame(first[1], second[1])
    }

    @Test
    fun `a replaced item and new card settings make the cards anew`() {
        val cards = PagedCards<String, MediaCardUi>()
        val first = cards.cards(mapOf(0 to "a"), "key") { _, it -> card(it) }
        val replaced = cards.cards(mapOf(0 to charArrayOf('a').concatToString()), "key") { _, it -> card(it) }
        assertNotSame(first[0], replaced[0])
        val resettled = cards.cards(mapOf(0 to "a"), "other") { _, it -> card(it) }
        assertEquals(3, made.size)
        assertNotSame(replaced[0], resettled[0])
    }

    @Test
    fun `a list keeps the cards of the slots whose items stayed`() {
        val cards = PagedCards<String, MediaCardUi>()
        val first = cards.cards(listOf("a", "b"), "key") { _, it -> card(it) }
        val grown = cards.cards(listOf("a", "b", "c"), "key") { _, it -> card(it) }
        assertEquals(listOf("a", "b", "c"), made)
        assertEquals(first, grown.take(2))
        assertSame(first[1], grown[1])
        val moved = cards.cards(listOf("b", "a", "c"), "key") { _, it -> card(it) }
        assertEquals(listOf("a", "b", "c", "b", "a"), made)
        assertEquals(listOf("b", "a", "c"), moved.map { it.id })
        assertSame(grown[2], moved[2])
    }

    @Test
    fun `a grid state holds the same cards only with its slots and its cards map unchanged`() {
        val cards = PagedCards<String, MediaCardUi>().cards(mapOf(0 to "a", 2 to "c"), "key") { _, it -> card(it) }
        val state = PagedGridUiState(LoadState.CONTENT, total = 3, cards = cards, shape = CardShape.POSTER, error = null)
        assertTrue(state.hasSameCards(state.copy(load = LoadState.LOADING)))
        assertFalse(state.hasSameCards(state.copy(total = 4)))
        val visited = mutableListOf<Pair<Int, String>>()
        state.forEachCard { index, card -> visited += index to card.id }
        assertEquals(listOf(0 to "a", 2 to "c"), visited.sortedBy { it.first })
    }
}
