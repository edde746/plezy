package com.edde746.plezy.presentation.home

import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.model.MediaHub
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.presentation.browse.HubUi
import com.edde746.plezy.presentation.layout.CardShape
import kotlin.test.Test
import kotlin.test.assertEquals

class HomeHubOrderTest {
    private fun hubPair(
        id: String,
        type: String,
        kind: MediaKind,
        serverId: String,
        libraryId: String,
        title: String = id,
        identifier: String? = null,
    ): Pair<MediaHub, HubUi> {
        val item = MediaItem(
            id = "$id-1",
            backend = BackendKind.PLEX,
            kind = kind,
            title = title,
            serverId = serverId,
            libraryId = libraryId,
        )
        val raw = MediaHub(
            id = id,
            title = title,
            type = type,
            items = listOf(item),
            identifier = identifier,
            serverId = serverId,
            libraryId = libraryId,
        )
        val ui = HubUi(id = id, title = title, items = emptyList(), shape = CardShape.POSTER, more = true)
        return raw to ui
    }

    @Test
    fun baselinePlacesRecentlyAddedTvThenMoviesThenWatchlistAheadOfOtherHubsAndMusic() {
        val music1 = hubPair("music_recent", "album", MediaKind.ALBUM, "srv-music", "10", title = "Recently Added Music", identifier = "music.recent.added")
        val music2 = hubPair("music_artists", "artist", MediaKind.ARTIST, "srv-music", "10", title = "Top Artists")
        val popular = hubPair("popular", "mixed", MediaKind.MOVIE, "srv-video", "1", title = "Popular in Your Libraries", identifier = "home.popular")
        val recentlyReleased = hubPair("recent_released", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Recently Released Movies", identifier = "movie.recentlyreleased.1")
        val recentMovies = hubPair("recent_movies", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Recently Added Movies", identifier = "movie.recentlyAdded.1")
        val kidsMovies = hubPair("kids_recent", "movie", MediaKind.MOVIE, "srv-video", "3", title = "Recently Added Kids Movies", identifier = "movie.recentlyAdded.3")
        val recentTv = hubPair("recent_tv", "episode", MediaKind.EPISODE, "srv-video", "2", title = "Recently Added TV", identifier = "tv.recentlyAdded.2")
        val watchlist = HubUi(HomeStore.WATCHLIST_ID, "Watchlist", emptyList(), CardShape.POSTER, more = true)

        val ordered = HomeStore.orderHomeRows(
            continueWatching = null,
            serverHubPairs = listOf(music1, music2, popular, recentlyReleased, recentMovies, kidsMovies, recentTv),
            watchlistHub = watchlist,
        ).hubs

        assertEquals(
            listOf(
                "recent_tv",
                "recent_movies",
                "kids_recent",
                HomeStore.WATCHLIST_ID,
                "popular",
                "recent_released",
                "music_recent",
                "music_artists",
            ),
            ordered.map { it.id },
        )
    }

    @Test
    fun typeQueryParamHubsClassifyRecentlyAddedTvAndMoviesBeforeWatchlistAndOthers() {
        val music = hubPair("music_recent", "music", MediaKind.TRACK, "srv-music", "10", title = "Recently Added Music")
        val popular = hubPair("popular", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Popular Movies")
        val recentMovies = hubPair("/hubs/home/recentlyAdded?type=1", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Recently Added Movies")
        val recentTv = hubPair("/hubs/home/recentlyAdded?type=2", "show", MediaKind.SHOW, "srv-video", "2", title = "Recently Added TV")
        val watchlist = HubUi(HomeStore.WATCHLIST_ID, "Watchlist", emptyList(), CardShape.POSTER, more = true)

        val ordered = HomeStore.orderHomeRows(
            continueWatching = null,
            serverHubPairs = listOf(music, popular, recentMovies, recentTv),
            watchlistHub = watchlist,
        ).hubs

        assertEquals(
            listOf(
                "/hubs/home/recentlyAdded?type=2",
                "/hubs/home/recentlyAdded?type=1",
                HomeStore.WATCHLIST_ID,
                "popular",
                "music_recent",
            ),
            ordered.map { it.id },
        )
    }

    @Test
    fun customRowOrderAndHiddenRowsAreHonouredIncludingMovingContinueWatching() {
        val cw = HubUi(HomeStore.CONTINUE_WATCHING_ID, "Continue Watching", emptyList(), CardShape.POSTER, more = false, continueWatching = true)
        val music = hubPair("music_recent", "album", MediaKind.ALBUM, "srv-music", "10", title = "Recently Added Music", identifier = "music.recent.added")
        val popular = hubPair("popular", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Popular Movies")
        val recentMovies = hubPair("recent_movies", "movie", MediaKind.MOVIE, "srv-video", "1", title = "Recently Added Movies", identifier = "movie.recentlyAdded.1")
        val recentTv = hubPair("recent_tv", "episode", MediaKind.EPISODE, "srv-video", "2", title = "Recently Added TV", identifier = "tv.recentlyAdded.2")
        val watchlist = HubUi(HomeStore.WATCHLIST_ID, "Watchlist", emptyList(), CardShape.POSTER, more = true)

        val ordered = HomeStore.orderHomeRows(
            continueWatching = cw,
            serverHubPairs = listOf(music, popular, recentMovies, recentTv),
            watchlistHub = watchlist,
            rowOrder = listOf("watchlist", "recently_added_movies", "continue_watching", "recently_added_tv", "other_video", "music"),
            hiddenRowKeys = setOf("music", "other_video", "watchlist"),
        )

        assertEquals(null, ordered.continueWatching)
        // Watchlist visibility is governed by watchlistHub, not hiddenRowKeys.
        assertEquals(
            listOf(HomeStore.WATCHLIST_ID, "recent_movies", HomeStore.CONTINUE_WATCHING_ID, "recent_tv"),
            ordered.hubs.map { it.id },
        )
    }

    @Test
    fun typeParamBoundaryAndRecentReleasedAndHiddenRecentCategoriesAreHandledAccurately() {
        val trackHub = hubPair("/hubs/home/recentlyAdded?type=10", "mixed", MediaKind.TRACK, "srv-1", "10", title = "Recent Tracks", identifier = "home.music")
        val collectionHub = hubPair("/hubs/home/recentlyAdded?type=18", "mixed", MediaKind.COLLECTION, "srv-1", "11", title = "Collections")
        val recentlyReleased = hubPair("rel", "movie", MediaKind.MOVIE, "srv-1", "1", title = "Fresh Releases", identifier = "home.recent.released")
        val moviesPrimary = hubPair("movies_primary", "movie", MediaKind.MOVIE, "srv-1", "1", title = "Recently Added Movies", identifier = "movie.recentlyAdded.1")
        val movies4k = hubPair("movies_other", "movie", MediaKind.MOVIE, "srv-1", "2", title = "Recently Added 4K", identifier = "movie.recentlyAdded.2")

        assertEquals(true, HomeStore.isMusicHub(trackHub.first))
        assertEquals(false, HomeStore.isMovieHub(trackHub.first))
        assertEquals(false, HomeStore.isMovieHub(collectionHub.first))
        assertEquals(false, HomeStore.isRecentlyAddedHub(recentlyReleased.first))

        val hidden = HomeStore.orderHomeRows(
            continueWatching = null,
            serverHubPairs = listOf(trackHub, collectionHub, recentlyReleased, moviesPrimary, movies4k),
            watchlistHub = null,
            hiddenRowKeys = setOf("recently_added_movies"),
        )
        assertEquals(listOf("/hubs/home/recentlyAdded?type=18", "rel", "/hubs/home/recentlyAdded?type=10"), hidden.hubs.map { it.id })
    }
}
