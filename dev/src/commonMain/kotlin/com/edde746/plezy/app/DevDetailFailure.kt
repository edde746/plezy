package com.edde746.plezy.app

import com.edde746.plezy.backend.ItemWithOnDeck
import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.backend.MediaServerException
import com.edde746.plezy.model.MediaItem

/** How `--dev-fail-detail` fails a detail page's item: an unreachable server, an expired sign-in, or a removed item. */
enum class DevDetailFailure { UNREACHABLE, EXPIRED, GONE }

/**
 * Detail pages' clients with the session's first fetch of a detail item failing as [failure]; every later one goes
 * through, so Retry loads.
 */
class DevDetailFailures(private val failure: DevDetailFailure) {
    private var failed = false

    fun wrap(backend: MediaBackend): MediaBackend = object : MediaBackend by backend {
        override suspend fun fetchItemWithOnDeck(id: String, backgroundRefresh: Boolean, onItemReady: ((MediaItem) -> Unit)?): ItemWithOnDeck {
            if (!failed) {
                failed = true
                throw exception()
            }
            return backend.fetchItemWithOnDeck(id, backgroundRefresh, onItemReady)
        }
    }

    private fun exception(): MediaServerException = when (failure) {
        DevDetailFailure.UNREACHABLE -> MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "Development failure")
        DevDetailFailure.EXPIRED -> MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "Development failure", statusCode = 401)
        DevDetailFailure.GONE -> MediaServerHttpException(MediaServerHttpErrorType.UNKNOWN, "Development failure", statusCode = 404)
    }
}
