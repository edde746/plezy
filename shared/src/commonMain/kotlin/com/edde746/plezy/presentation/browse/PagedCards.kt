package com.edde746.plezy.presentation.browse

/**
 * The cards (or rows) of a list's loaded items, each made once and kept while its slot holds the same item and the
 * cards are made under the same [cards] key (the client, the card settings, the shape): a page that lands makes cards
 * for its own items alone, and an unchanged list gives back equal cards, which a state flow doesn't emit again.
 */
internal class PagedCards<T, C> {
    private var key: Any? = null
    private var made = HashMap<Int, Pair<T, C>>()

    /** The cards of [items], by their slots. */
    fun cards(items: Map<Int, T>, key: Any?, make: (index: Int, item: T) -> C): Map<Int, C> {
        val next = start(key, items.size)
        val cards = HashMap<Int, C>(items.size)
        for ((index, item) in items) cards[index] = card(index, item, next, make)
        made = next
        return cards
    }

    /** The cards of [items], in their order. */
    fun cards(items: List<T>, key: Any?, make: (index: Int, item: T) -> C): List<C> {
        val next = start(key, items.size)
        val cards = items.mapIndexed { index, item -> card(index, item, next, make) }
        made = next
        return cards
    }

    private fun start(key: Any?, size: Int): HashMap<Int, Pair<T, C>> {
        if (key != this.key) {
            made = HashMap()
            this.key = key
        }
        return HashMap(size)
    }

    private fun card(index: Int, item: T, next: HashMap<Int, Pair<T, C>>, make: (index: Int, item: T) -> C): C {
        val card = made[index]?.takeIf { it.first === item }?.second ?: make(index, item)
        next[index] = item to card
        return card
    }
}
