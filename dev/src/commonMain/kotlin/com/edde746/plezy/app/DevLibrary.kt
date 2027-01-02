package com.edde746.plezy.app

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.backend.MediaServerHttpErrorType
import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.LibraryFilterResult
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.LibraryQuery
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPlaylist

/** Which Libraries load `--dev-fail-library` fails once: a page after the first, or the filter fields. */
enum class DevLibraryFailure { PAGES, FILTERS }

/**
 * Libraries' servers with each library's first request for any part of a page after the first, or for the filter fields,
 * failing as an unreachable server (Playlists count as one library). A request for parts that all failed before goes
 * through, so asking again for a failed range (Retry, or a scroll back over it) loads.
 */
class DevLibraryFailures(private val failure: DevLibraryFailure) {
    private val failed = HashMap<String, MutableSet<Int>>()

    fun wrap(backend: MediaBackend): MediaBackend = object : MediaBackend by backend {
        override suspend fun fetchLibraryPagedContent(libraryId: String, query: LibraryQuery, libraryKind: MediaKind?): LibraryPage<MediaItem> {
            failing(DevLibraryFailure.PAGES, libraryId, query.offset, query.limit)
            return backend.fetchLibraryPagedContent(libraryId, query, libraryKind)
        }

        override suspend fun fetchCollectionsPage(libraryId: String, start: Int?, size: Int?): LibraryPage<MediaItem> {
            failing(DevLibraryFailure.PAGES, libraryId, start ?: 0, size ?: 1)
            return backend.fetchCollectionsPage(libraryId, start, size)
        }

        override suspend fun fetchPlaylistsPage(playlistType: String, smart: Boolean?, start: Int?, size: Int?): LibraryPage<MediaPlaylist> {
            failing(DevLibraryFailure.PAGES, "playlists", start ?: 0, size ?: 1)
            return backend.fetchPlaylistsPage(playlistType, smart, start, size)
        }

        override suspend fun fetchSharedPlaylistsPage(start: Int?, size: Int?): LibraryPage<MediaPlaylist> {
            failing(DevLibraryFailure.PAGES, "sharedPlaylists", start ?: 0, size ?: 1)
            return backend.fetchSharedPlaylistsPage(start, size)
        }

        override suspend fun fetchLibraryFiltersWithValues(libraryId: String, libraryKind: MediaKind?): LibraryFilterResult {
            failing(DevLibraryFailure.FILTERS, libraryId, 1, 1)
            return backend.fetchLibraryFiltersWithValues(libraryId, libraryKind)
        }
    }

    /** Fails [library]'s request for [kind] past the first page ([start] over 0) unless each of its [size] slots failed before. */
    private fun failing(kind: DevLibraryFailure, library: String, start: Int, size: Int) {
        if (kind != failure || start == 0) return
        val slots = start until start + size
        val seen = failed.getOrPut(library) { HashSet() }
        if (slots.all { it in seen }) return
        seen += slots
        throw MediaServerHttpException(MediaServerHttpErrorType.CONNECTION_ERROR, "Development failure of ${failure.name.lowercase()}")
    }
}
