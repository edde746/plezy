package com.edde746.plezy.catalog

import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaKind
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.withContext

/**
 * [source] with its requests on [dispatcher], one step at a time: an answer of hundreds of titles is read and mapped
 * there, not on the main thread its callers run on.
 */
internal class ConfinedCatalogSource(private val source: CatalogSource, dispatcher: CoroutineDispatcher) : CatalogSource by source {
    private val confined = dispatcher.limitedParallelism(1)

    override suspend fun fetchRow(row: CatalogRowId, page: Int, limit: Int): CatalogPage = withContext(confined) { source.fetchRow(row, page, limit) }

    override suspend fun search(query: String, limit: Int): List<CatalogItem> = withContext(confined) { source.search(query, limit) }

    override suspend fun fetchDetail(item: CatalogItem, castLimit: Int, relatedLimit: Int): CatalogDetail =
        withContext(confined) { source.fetchDetail(item, castLimit, relatedLimit) }

    override suspend fun ensureWatchlistLoaded() = withContext(confined) { source.ensureWatchlistLoaded() }

    override suspend fun resolveItemIds(kind: MediaKind, external: ExternalIds): CatalogItemIds? = withContext(confined) { source.resolveItemIds(kind, external) }

    override suspend fun addToWatchlist(kind: MediaKind, ids: CatalogItemIds) = withContext(confined) { source.addToWatchlist(kind, ids) }

    override suspend fun removeFromWatchlist(kind: MediaKind, ids: CatalogItemIds) = withContext(confined) { source.removeFromWatchlist(kind, ids) }

    /** In turn with a request's steps, whose caches it empties. */
    override fun dispose() = confined.dispatch(EmptyCoroutineContext, Runnable { source.dispose() })
}
