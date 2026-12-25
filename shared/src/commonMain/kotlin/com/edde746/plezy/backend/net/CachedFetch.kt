package com.edde746.plezy.backend.net

import com.edde746.plezy.backend.ApiCacheStore
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.log.Log
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject

/**
 * Network first with the cache as fallback: the response must pass [throwIfHttpError], is parsed, then stored. On a
 * failure, [shouldFallback] (every failure but the server's refusal, [refused]) decides whether the cached row may
 * answer instead: a rejected failure rethrows without reading the cache; an accepted one serves the cached row, or
 * rethrows on a miss. A response that fails to parse is never cached.
 */
suspend fun <T> fetchWithCacheFallback(
    cache: ApiCacheStore,
    cacheServerId: String,
    cacheKey: String,
    networkCall: suspend () -> MediaServerResponse,
    parseCache: suspend (JsonObject) -> T?,
    parseResponse: suspend (MediaServerResponse) -> T?,
    shouldFallback: (Throwable) -> Boolean = { !refused(it) },
): T? {
    try {
        val response = networkCall()
        throwIfHttpError(response)
        val parsed = parseResponse(response)
        putCacheResponse(cache, cacheServerId, cacheKey, response)
        return parsed
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!shouldFallback(e)) throw e
        Log.w(TAG, e) { "Network request failed for $cacheKey, trying cache" }
        val cached = cache.get(cacheServerId, cacheKey) ?: throw e
        return parseCache(cached)
    }
}

/** The server answered that it won't give this (a 401 or 403) or no longer has it (a 404): what was cached is not for now. */
private fun refused(error: Throwable): Boolean {
    val status = (error as? MediaServerHttpException)?.statusCode ?: return false
    return status in 400..499 && status != 408 && status != 429
}

/**
 * Cache first: a cached row answers without touching the network or [parseResponse]. On a miss: the network, validated
 * by [throwIfHttpError], parsed, then stored.
 */
suspend fun <T> fetchWithCacheFirst(
    cache: ApiCacheStore,
    cacheServerId: String,
    cacheKey: String,
    networkCall: suspend () -> MediaServerResponse,
    parseCache: suspend (JsonObject) -> T?,
    parseResponse: suspend (MediaServerResponse) -> T?,
): T? {
    cache.get(cacheServerId, cacheKey)?.let { return parseCache(it) }
    val response = networkCall()
    throwIfHttpError(response)
    val parsed = parseResponse(response)
    putCacheResponse(cache, cacheServerId, cacheKey, response)
    return parsed
}

/** Stores a JSON object body; any other body is logged, not stored. A failed write is logged, never thrown. */
private suspend fun putCacheResponse(cache: ApiCacheStore, cacheServerId: String, cacheKey: String, response: MediaServerResponse) {
    val data = response.data
    try {
        when {
            data is JsonObject -> cache.put(cacheServerId, cacheKey, data)
            data != null || response.text != null -> Log.w(TAG) { "Unexpected response type for $cacheKey" }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "Cache write failed for $cacheKey" }
    }
}

private const val TAG = "CachedFetch"
