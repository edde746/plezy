package com.edde746.plezy.presentation.browse

import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.servers.DeletionEvent
import com.edde746.plezy.servers.RemovalEvent
import com.edde746.plezy.servers.RemovedFrom

/**
 * What a screen leaves out of the lists it holds: the items the user is removing, until the server refuses, and the
 * deleted ones. The lists themselves keep them, so a refused one shows again where it stood without asking the server.
 * [removes]: whether a removal takes an item out of this screen.
 */
internal class RemovedItems(
    private val removes: (RemovalEvent, MediaItem) -> Boolean = { event, item -> event.from == RemovedFrom.Server && event.isOrHolds(item) },
) {
    private val underWay = mutableSetOf<RemovalEvent>()
    private val deleted = mutableSetOf<DeletionEvent>()

    operator fun contains(item: MediaItem): Boolean = underWay.any { removes(it, item) } || isDeleted(item)

    /** Whether [item] is gone from its server, not only being removed. */
    fun isDeleted(item: MediaItem): Boolean = deleted.any { it.isOrHolds(item) }

    /** [items] without the removed ones. */
    fun shown(items: List<MediaItem>): List<MediaItem> = if (underWay.isEmpty() && deleted.isEmpty()) items else items.filterNot { it in this }

    fun onRemoval(event: RemovalEvent) {
        if (event.refused) underWay -= event.copy(refused = false) else underWay += event
    }

    fun onDeletion(event: DeletionEvent) {
        deleted += event
    }

    /** The removals out of [from] are done, so an item put back into it shows again. */
    fun settle(from: RemovedFrom) {
        underWay.removeAll { it.from == from }
    }
}
