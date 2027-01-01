package com.edde746.plezy.jellyfin

import com.edde746.plezy.model.ArtistDiscographyGroup
import com.edde746.plezy.model.DiscographyGroupKind
import com.edde746.plezy.model.LibraryPage
import com.edde746.plezy.model.LyricLine
import com.edde746.plezy.model.Lyrics
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.drainPages
import com.edde746.plezy.model.fallbackPageTotal
import kotlinx.serialization.json.JsonObject

/** Artist albums, album tracks, instant mixes and lyrics. */
internal class JellyfinMusic(private val core: JellyfinCore) {
    /**
     * Newest first. By `AlbumArtistIds`: albums link to artists by tag, rarely as folder children. An artist without
     * albums of their own has those they perform on (compilations).
     */
    suspend fun fetchArtistAlbums(artist: MediaItem): List<MediaItem> =
        artistAlbums("AlbumArtistIds", artist.id).ifEmpty { artistAlbums("ContributingArtistIds", artist.id) }

    private suspend fun artistAlbums(creditedBy: String, artistId: String): List<MediaItem> = items(
        "/Items",
        listOf(
            "userId" to core.userId,
            creditedBy to artistId,
            "IncludeItemTypes" to "MusicAlbum",
            "Recursive" to "true",
            "SortBy" to "PremiereDate,ProductionYear,SortName",
            "SortOrder" to "Descending",
            "Fields" to core.musicAlbumRowFields,
            "EnableUserData" to "false",
        ),
    )

    /** One albums group: MediaBrowser items carry no single/EP/live/compilation taxonomy. */
    suspend fun fetchArtistDiscography(artist: MediaItem): List<ArtistDiscographyGroup> {
        val albums = fetchArtistAlbums(artist)
        return if (albums.isEmpty()) emptyList() else listOf(ArtistDiscographyGroup(DiscographyGroupKind.ALBUMS, albums))
    }

    /**
     * Disc then track order. Emby's albums are made of tags and go by `AlbumIds`. Jellyfin's are folders: up to 10.11
     * its `AlbumIds` matches every album of the same title, and 12 leaves out tracks in disc folders, so the tracks are
     * those below the album that name it as theirs. A track without an album has its library's folder as parent, with
     * the whole library below: the first page with another album's track is the last.
     */
    suspend fun fetchAlbumTracks(albumId: String): List<MediaItem> {
        fun query(albumFilter: String) = listOf(
            "userId" to core.userId,
            albumFilter to albumId,
            "IncludeItemTypes" to "Audio",
            "Recursive" to "true",
            "SortBy" to "ParentIndexNumber,IndexNumber,SortName",
            "SortOrder" to "Ascending",
            "Fields" to core.musicTrackRowFields,
        )
        if (core.dialect == MediaBrowserDialect.EMBY) return items("/Items", query("AlbumIds"))
        val rows = drainPages(ALBUM_PAGE_SIZE) { start, size ->
            val page = listOf("StartIndex" to "$start", "Limit" to "$size") + JellyfinCore.IMAGE_PARAMS
            val own = core.itemsArray(core.get("/Items", query("ParentId") + page).throwIfError().data).filter { it.str("AlbumId") == albumId }
            LibraryPage(own, fallbackPageTotal(start, own.size, size), start)
        }
        return core.mapItems(rows)
    }

    suspend fun fetchInstantMix(itemId: String, limit: Int = 100): List<MediaItem> = items(
        "/Items/${JellyfinCore.segment(itemId)}/InstantMix",
        listOf("userId" to core.userId, "Limit" to limit.toString(), "Fields" to core.browseFields),
    )

    /**
     * Jellyfin only: Emby binds `Lyrics` as an audio container and starts a failing transcode. Synced when any line
     * has a `Start` (`IsSynced` is missing on some versions); a 404 means no lyrics.
     */
    suspend fun fetchLyrics(track: MediaItem): Lyrics? {
        if (!core.dialect.supportsLyrics) return null
        val response = core.get("/Audio/${JellyfinCore.segment(track.id)}/Lyrics")
        if (response.status == 404) return null
        response.throwIfError()
        val lines = response.obj?.array("Lyrics")?.filterIsInstance<JsonObject>()?.map {
            LyricLine(it.str("Text") ?: "", JellyfinTime.ticksToMs(it.long("Start")))
        }
        if (lines.isNullOrEmpty()) return null
        return Lyrics(synced = lines.any { it.startMs != null }, lines = lines)
    }

    private suspend fun items(path: String, query: List<Pair<String, String?>>): List<MediaItem> {
        val response = core.get(path, query + JellyfinCore.IMAGE_PARAMS).throwIfError()
        return core.mapItems(core.itemsArray(response.data))
    }

    private companion object {
        const val ALBUM_PAGE_SIZE = 200
    }
}
