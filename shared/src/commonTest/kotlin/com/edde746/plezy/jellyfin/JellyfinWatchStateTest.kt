package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.MediaServerHttpException
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.WatchedRule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class JellyfinWatchStateTest {
    private val item = MediaItem("item-1", BackendKind.JELLYFIN, MediaKind.MOVIE)
    private fun JellyfinTestServer.log() = requests.map { "${it.method} ${it.path}?${it.url.encodedQuery}" }

    private fun withPosition(ticks: Long) = JellyfinTestServer { req ->
        if (req.path.endsWith("/UserData")) FakeResponse(204, "") else FakeResponse(body = """{"ItemId":"item-1","Played":true,"PlaybackPositionTicks":$ticks}""")
    }

    @Test
    fun jellyfinMarkWatchedClearsSurvivingPositionThroughUnprefixedRoute() = runTest {
        val server = withPosition(12_000_000_000)
        JellyfinWatchState(server.core()).markWatched(item)
        assertEquals(listOf("POST /UserPlayedItems/item-1?userId=user-1", "POST /UserItems/item-1/UserData?userId=user-1"), server.log())
        assertEquals("""{"PlaybackPositionTicks":0,"Played":true}""", server.requests.last().body)
    }

    @Test
    fun embyMarkWatchedClearsSurvivingPositionThroughUserScopedRoute() = runTest {
        val server = withPosition(12_000_000_000)
        JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).markWatched(item)
        assertEquals(
            listOf("POST /Users/user-1/PlayedItems/item-1?userId=user-1", "POST /Users/user-1/Items/item-1/UserData?userId=user-1"),
            server.log(),
        )
        assertEquals("""{"PlaybackPositionTicks":0,"Played":true}""", server.requests.last().body, "Emby marks an item unplayed when Played is left out")
    }

    @Test
    fun markThatZeroedThePositionIssuesNoFollowUp() = runTest {
        val server = withPosition(0)
        JellyfinWatchState(server.core()).markWatched(item)
        assertEquals(listOf("POST /UserPlayedItems/item-1?userId=user-1"), server.log())
    }

    /** Emby answers any other form of the date with a 500. */
    @Test
    fun aFinishedPlaybackIsMarkedPlayedAtItsTime() = runTest {
        for (at in listOf("2026-12-01T09:05:07Z", "2026-12-01T09:05:07.123Z")) {
            val server = withPosition(0)
            JellyfinWatchState(server.core()).markWatched(item, Instant.parse(at))
            JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).markWatched(item, Instant.parse(at))
            assertEquals(
                listOf(
                    "POST /UserPlayedItems/item-1?userId=user-1&DatePlayed=20261201090507",
                    "POST /Users/user-1/PlayedItems/item-1?userId=user-1&DatePlayed=20261201090507",
                ),
                server.log(),
            )
        }
    }

    @Test
    fun aCountedPlaybackWhosePositionCannotBeClearedIsNotRefused() = runTest {
        val server = JellyfinTestServer { req ->
            if (req.path.endsWith("/UserData")) FakeResponse(500) else FakeResponse(body = """{"ItemId":"item-1","Played":true,"PlaybackPositionTicks":12000000000}""")
        }
        JellyfinWatchState(server.core()).markWatched(item, Instant.parse("2026-12-01T09:05:07Z"))
        assertEquals(2, server.requests.size)
        assertFailsWith<MediaServerHttpException> { JellyfinWatchState(server.core()).markWatched(item) }
    }

    @Test
    fun bodyWithoutUserDataIsLeftAlone() = runTest {
        val server = JellyfinTestServer { FakeResponse(204, "") }
        JellyfinWatchState(server.core()).markWatched(item)
        assertEquals(listOf("POST /UserPlayedItems/item-1?userId=user-1"), server.log())
    }

    @Test
    fun failedClearThrows() = runTest {
        val server = JellyfinTestServer { req ->
            if (req.path.endsWith("/UserData")) FakeResponse(500, "nope") else FakeResponse(body = """{"PlaybackPositionTicks":12000000000}""")
        }
        assertFailsWith<MediaServerHttpException> { JellyfinWatchState(server.core()).markWatched(item) }
    }

    @Test
    fun markWatchedStatusFailuresKeepTheirStatus() = runTest {
        for (status in listOf(400, 500)) {
            val server = JellyfinTestServer { FakeResponse(status, "{}") }
            val error = assertFailsWith<MediaServerHttpException> { JellyfinWatchState(server.core()).markWatched(item) }
            assertEquals(status, error.statusCode)
        }
    }

    @Test
    fun embyHidesFromContinueWatching() = runTest {
        val server = JellyfinTestServer { FakeResponse(204, "") }
        JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).removeFromContinueWatching(item)
        assertEquals(listOf("POST /Users/user-1/Items/item-1/HideFromResume?Hide=true"), server.log())
    }

    @Test
    fun jellyfinRefusesContinueWatchingRemovalWithoutRequest() = runTest {
        val server = JellyfinTestServer { FakeResponse(204, "") }
        assertFailsWith<UnsupportedOperationException> { JellyfinWatchState(server.core()).removeFromContinueWatching(item) }
        assertEquals(emptyList(), server.requests)
    }

    @Test
    fun watchStateRoutesPathEncodeReservedIds() = runTest {
        val server = JellyfinTestServer()
        val state = JellyfinWatchState(server.core())
        val reserved = item.copy(id = "folder/item #1?x")
        state.markUnwatched(reserved)
        state.rate(reserved, 7.0)
        state.rate(reserved, -1.0)
        state.rate(reserved, 5.9)
        assertEquals(
            listOf(
                "DELETE /UserPlayedItems/folder%2Fitem%20%231%3Fx?userId=user-1",
                "POST /UserItems/folder%2Fitem%20%231%3Fx/Rating?userId=user-1&Likes=true",
                "DELETE /UserItems/folder%2Fitem%20%231%3Fx/Rating?userId=user-1",
                "POST /UserItems/folder%2Fitem%20%231%3Fx/Rating?userId=user-1&Likes=false",
            ),
            server.log(),
        )
    }

    @Test
    fun favoriteTogglesPostAndDelete() = runTest {
        val server = JellyfinTestServer()
        JellyfinWatchState(server.core()).setFavorite(item, true)
        JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).setFavorite(item, false)
        assertEquals(
            listOf("POST /UserFavoriteItems/item-1?userId=user-1", "DELETE /Users/user-1/FavoriteItems/item-1?userId=user-1"),
            server.log(),
        )
    }

    // Response shapes of Jellyfin 10.11 (read as a non-administrator) and Emby 4.10.
    private val jellyfinConfiguration = """{"MinResumePct":5,"MaxResumePct":95,"MinResumeDurationSeconds":600,"MinAudiobookResume":5,"MaxAudiobookResume":5,"ServerName":"Plezy Test Jellyfin"}"""

    private fun embyFolder(id: String, name: String, min: Int, max: Int, seconds: Int) =
        """{"Name":"$name","CollectionType":"movies","ItemId":"$id","Id":"$id","LibraryOptions":{"EnableAudioResume":false,"MinResumePct":$min,"MaxResumePct":$max,"MinResumeDurationSeconds":$seconds}}"""

    @Test
    fun jellyfinReadsItsServerWideResumeRulesOnce() = runTest {
        val server = JellyfinTestServer { req -> if (req.path == "/System/Configuration") FakeResponse(body = jellyfinConfiguration) else FakeResponse(404) }
        val state = JellyfinWatchState(server.core())

        assertEquals(WatchedRule.MediaBrowser(5, 95, 600), state.watchedRule("item-1"))
        assertEquals(WatchedRule.MediaBrowser(5, 95, 600), state.watchedRule("item-2"))
        assertEquals(listOf("GET /System/Configuration?"), server.log())
    }

    @Test
    fun aConfigurationThatCantBeReadLeavesTheDefaultsAndIsAskedAgain() = runTest {
        val server = JellyfinTestServer { FakeResponse(500, "nope") }
        val state = JellyfinWatchState(server.core())

        assertEquals(WatchedRule.MediaBrowser.JELLYFIN, state.watchedRule("item-1"))
        val asked = server.requests.size
        assertEquals(WatchedRule.MediaBrowser.JELLYFIN, state.watchedRule("item-1"))
        assertTrue(server.requests.size > asked)
    }

    @Test
    fun embyLibrariesThatAgreeNeedNoLookupOfTheItem() = runTest {
        val server = JellyfinTestServer { req ->
            if (req.path == "/Library/VirtualFolders/Query") {
                FakeResponse(body = """{"Items":[${embyFolder("3", "Movies", 2, 90, 120)},${embyFolder("7", "Shows", 2, 90, 120)}],"TotalRecordCount":2}""")
            } else {
                FakeResponse(404)
            }
        }

        assertEquals(WatchedRule.MediaBrowser.EMBY, JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).watchedRule("50"))
        assertEquals(listOf("GET /Library/VirtualFolders/Query?"), server.log())
    }

    @Test
    fun embyLibrariesThatDisagreeUseTheItemsOwnLibrary() = runTest {
        val server = JellyfinTestServer { req ->
            when (req.path) {
                "/Library/VirtualFolders/Query" ->
                    FakeResponse(body = """{"Items":[${embyFolder("3", "Movies", 2, 90, 120)},${embyFolder("5", "Guest Movies", 10, 80, 0)}],"TotalRecordCount":2}""")
                "/Items/50/Ancestors" -> FakeResponse(
                    body = """[{"Id":"49","Name":"Guest Galaxy (2026)","Type":"Folder"},{"Id":"5","Name":"Guest Movies","Type":"CollectionFolder","CollectionType":"movies"},{"Id":"2","Name":"Media Folders","Type":"UserRootFolder"}]""",
                )
                else -> FakeResponse(404)
            }
        }

        assertEquals(WatchedRule.MediaBrowser(10, 80, 0), JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).watchedRule("50"))
    }

    @Test
    fun aPlayStateIsWrittenWithoutASessionAndAlwaysNamesPlayed() = runTest {
        val server = JellyfinTestServer { FakeResponse(204, "") }
        val at = Instant.parse("2026-12-01T10:00:00Z")

        JellyfinWatchState(server.core(MediaBrowserDialect.EMBY)).writePlayState(item, 12.seconds, played = false, lastPlayedAt = at)
        JellyfinWatchState(server.core()).writePlayState(item, 12.seconds, played = true, lastPlayedAt = at)

        assertEquals(
            listOf("POST /Users/user-1/Items/item-1/UserData?userId=user-1", "POST /UserItems/item-1/UserData?userId=user-1"),
            server.log(),
        )
        assertEquals(
            listOf(
                """{"PlaybackPositionTicks":120000000,"Played":false,"LastPlayedDate":"2026-12-01T10:00:00Z"}""",
                """{"PlaybackPositionTicks":120000000,"Played":true,"LastPlayedDate":"2026-12-01T10:00:00Z"}""",
            ),
            server.requests.map { it.body },
            "a watched item played again in part keeps where it was left",
        )
    }
}
