package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.DiscographyGroupKind
import com.edde746.plezy.model.LyricLine
import com.edde746.plezy.model.Lyrics
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

class JellyfinMusicTest {
    private val artist = MediaItem("artist-1", BackendKind.JELLYFIN, MediaKind.ARTIST)
    private val track = MediaItem("item-1", BackendKind.JELLYFIN, MediaKind.TRACK)

    @Test
    fun artistAlbumsAndAlbumTracksUseLeafFields() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = """{"Items":[{"Id":"item-1","Type":"MusicAlbum"}],"TotalRecordCount":1}""") }
        val music = JellyfinMusic(server.core())
        music.fetchArtistAlbums(artist)
        music.fetchAlbumTracks("album-1")
        assertEquals(
            mapOf(
                "userId" to "user-1",
                "AlbumArtistIds" to "artist-1",
                "IncludeItemTypes" to "MusicAlbum",
                "Recursive" to "true",
                "SortBy" to "PremiereDate,ProductionYear,SortName",
                "SortOrder" to "Descending",
                "Fields" to "PremiereDate,OriginalTitle,SortName,DateCreated",
                "EnableUserData" to "false",
                "EnableImageTypes" to "Primary,Backdrop,Logo",
                "ImageTypeLimit" to "3",
            ),
            server.requests[0].query,
        )
        assertEquals(
            mapOf(
                "userId" to "user-1",
                "ParentId" to "album-1",
                "IncludeItemTypes" to "Audio",
                "Recursive" to "true",
                "SortBy" to "ParentIndexNumber,IndexNumber,SortName",
                "SortOrder" to "Ascending",
                "Fields" to "UserData,PremiereDate,OriginalTitle,SortName",
                "StartIndex" to "0",
                "Limit" to "200",
                "EnableImageTypes" to "Primary,Backdrop,Logo",
                "ImageTypeLimit" to "3",
            ),
            server.requests[1].query,
        )
    }

    /** Jellyfin 10.11's `AlbumIds` matches by title, 12's only the album folder's own files; below a library folder is everything. */
    @Test
    fun anAlbumHasItsOwnTracksAlone() = runTest {
        fun track(id: String, album: String?) = """{"Id":"$id","Type":"Audio","Album":"Greatest Hits"${album?.let { ""","AlbumId":"$it"""" } ?: ""}}"""
        val cocker = listOf(track("cocker-cd1", "cocker"), track("cocker-cd2", "cocker"))
        val petty = listOf(track("petty-1", "petty"))
        val loose = track("loose", null)
        fun answer(rows: List<String>) = FakeResponse(body = """{"Items":[${rows.joinToString(",")}]}""")
        val jellyfin = JellyfinTestServer { request ->
            when (request.query["ParentId"]) {
                "cocker" -> answer(cocker)
                "petty" -> answer(petty)
                "library" -> answer(cocker + petty + loose)
                else -> answer(cocker + petty)
            }
        }
        val music = JellyfinMusic(jellyfin.core())
        assertEquals(listOf("cocker-cd1", "cocker-cd2"), music.fetchAlbumTracks("cocker").map { it.id })
        assertEquals(listOf("petty-1"), music.fetchAlbumTracks("petty").map { it.id })
        assertEquals(emptyList(), music.fetchAlbumTracks("library"))

        // A long album comes page by page; a big library folder costs one page.
        val long = JellyfinTestServer { request ->
            val album = request.query.getValue("ParentId")
            val rows = List(450) { track("t$it", if (album == "library" && it % 2 == 0) "other" else "long") }
            answer(rows.drop(request.query.getValue("StartIndex").toInt()).take(request.query.getValue("Limit").toInt()))
        }
        assertEquals(List(450) { "t$it" }, JellyfinMusic(long.core()).fetchAlbumTracks("long").map { it.id })
        assertEquals(3, long.requests.size)
        assertEquals(emptyList(), JellyfinMusic(long.core()).fetchAlbumTracks("library"))
        assertEquals(4, long.requests.size)

        val emby = JellyfinTestServer { answer(petty) }
        assertEquals(listOf("petty-1"), JellyfinMusic(emby.core(MediaBrowserDialect.EMBY)).fetchAlbumTracks("petty").map { it.id })
        assertEquals("petty", emby.requests.single().query["AlbumIds"])
        assertFalse("ParentId" in emby.requests.single().query)
    }

    @Test
    fun anArtistOnlyOnOthersAlbumsHasThose() = runTest {
        val server = JellyfinTestServer { request ->
            FakeResponse(body = if ("ContributingArtistIds" in request.query) """{"Items":[{"Id":"compilation","Type":"MusicAlbum"}]}""" else """{"Items":[]}""")
        }
        assertEquals(listOf("compilation"), JellyfinMusic(server.core()).fetchArtistAlbums(artist).map { it.id })
        assertEquals("artist-1", server.requests.last().query["ContributingArtistIds"])
        assertFalse("AlbumArtistIds" in server.requests.last().query)
    }

    @Test
    fun discographyIsOneAlbumsGroup() = runTest {
        val server = JellyfinTestServer {
            FakeResponse(body = """{"Items":[{"Id":"album-1","Type":"MusicAlbum"},{"Id":"album-2","Type":"MusicAlbum"}],"TotalRecordCount":2}""")
        }
        val groups = JellyfinMusic(server.core()).fetchArtistDiscography(artist)
        assertEquals(DiscographyGroupKind.ALBUMS, groups.single().kind)
        assertEquals(listOf("album-1", "album-2"), groups.single().items.map { it.id })

        val empty = JellyfinTestServer { FakeResponse(body = """{"Items":[]}""") }
        assertEquals(emptyList(), JellyfinMusic(empty.core()).fetchArtistDiscography(artist))
    }

    @Test
    fun instantMixRoute() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = """{"Items":[{"Id":"t","Type":"Audio"}]}""") }
        assertEquals(listOf("t"), JellyfinMusic(server.core()).fetchInstantMix("seed 1").map { it.id })
        assertEquals(
            mapOf(
                "userId" to "user-1",
                "Limit" to "100",
                "Fields" to "RecursiveItemCount,ChildCount,OriginalTitle,SortName,Overview,DateCreated,CanDelete",
                "EnableImageTypes" to "Primary,Backdrop,Logo",
                "ImageTypeLimit" to "3",
            ),
            server.single("/Items/seed%201/InstantMix").query,
        )
    }

    @Test
    fun embyReturnsNoLyricsWithoutRequestWhileJellyfinUsesItsRoute() = runTest {
        val emby = JellyfinTestServer { FakeResponse(500, "harmful request") }
        assertNull(JellyfinMusic(emby.core(MediaBrowserDialect.EMBY)).fetchLyrics(track))
        assertEquals(emptyList(), emby.requests)

        val jellyfin = JellyfinTestServer { FakeResponse(body = """{"Lyrics":[{"Text":"Line one"}]}""") }
        assertEquals(Lyrics(false, listOf(LyricLine("Line one"))), JellyfinMusic(jellyfin.core()).fetchLyrics(track))
        assertEquals("/Audio/item-1/Lyrics", jellyfin.requests.single().path)
        assertEquals("", jellyfin.requests.single().url.encodedQuery)
    }

    @Test
    fun lyricsAreSyncedWhenAnyLineHasAStart() = runTest {
        val server = JellyfinTestServer { FakeResponse(body = """{"Lyrics":[{"Text":"a","Start":15000000},{"Text":"b"}]}""") }
        assertEquals(Lyrics(true, listOf(LyricLine("a", 1500), LyricLine("b"))), JellyfinMusic(server.core()).fetchLyrics(track))
    }

    @Test
    fun missingOrEmptyLyricsAreNullAndOtherFailuresThrow() = runTest {
        assertNull(JellyfinMusic(JellyfinTestServer { FakeResponse(404, "") }.core()).fetchLyrics(track))
        assertNull(JellyfinMusic(JellyfinTestServer { FakeResponse(body = """{"Lyrics":[]}""") }.core()).fetchLyrics(track))
        val error = assertFailsWith<MediaServerHttpException> { JellyfinMusic(JellyfinTestServer { FakeResponse(500, "") }.core()).fetchLyrics(track) }
        assertEquals(500, error.statusCode)
    }
}
