package com.edde746.plezy.links

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaItem
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.MediaPlaylist
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.compareEpisodesSpecialsLast
import com.edde746.plezy.model.firstUnwatchedEpisode
import com.edde746.plezy.servers.LibraryLookupResult
import com.edde746.plezy.servers.PlaylistLookupResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** What a [DeepLink.Play], or the title of a [DeepLink.Open], resolved to ([PlayLinkResolver]). */
sealed interface PlayLinkResolution {
    /**
     * Play [item], or show its page; [offline] takes its download because its server is away; [showPlay]: it plays as its
     * show's Play.
     */
    data class Item(val item: MediaItem, val offline: Boolean = false, val showPlay: Boolean = false) : PlayLinkResolution

    /** Play the show or season [item] as a shuffled queue. */
    data class Shuffle(val item: MediaItem) : PlayLinkResolution

    /** Play [playlist] from its top, or shuffled. */
    data class Playlist(val playlist: MediaPlaylist, val shuffle: Boolean) : PlayLinkResolution

    data class Failure(val reason: PlayLinkFailure) : PlayLinkResolution
}

enum class PlayLinkFailure {
    /** The server the link needs is not reachable, or a server that may hold the title failed to answer. */
    SERVER_UNAVAILABLE,

    /** No reachable server has the title. */
    NOT_FOUND,

    /** The link names something a link can't play (music, photos, collections). */
    UNSUPPORTED_ITEM,
}

/**
 * What resolving a link's title reads from the app's servers.
 *
 * @param serversChanged emits whenever servers connect or drop.
 * @param findCatalogCopies every copy of a catalogue target on the profile's servers, best first.
 * @param findPlaylists every playlist with a target's title on its server, or on the profile's.
 * @param downloadedItem the downloaded item of `serverId:itemId`, a show or season with a downloaded episode included, or
 *   null when it isn't downloaded.
 * @param resolvePlexHash the Plex GUID hash Plex Discover has for a target's catalogue ids, or null when it has none;
 *   null when no Plex account is signed in. Plex can't look a library up by catalogue id on its current agent, so a
 *   link without `plex=` finds the title on Plex through this.
 */
class PlayLinkSources(
    val clientFor: (ServerId) -> MediaBackend?,
    val isServerOnline: (ServerId) -> Boolean,
    val hasOnlineServers: () -> Boolean,
    val serversChanged: Flow<*>,
    val findCatalogCopies: suspend (PlayTarget.Catalog) -> LibraryLookupResult,
    val findPlaylists: suspend (PlayTarget.Playlist) -> PlaylistLookupResult,
    val downloadedItem: suspend (ServerId, String) -> MediaItem?,
    val resolvePlexHash: (suspend (PlayTarget.Catalog) -> String?)? = null,
)

/**
 * Turns a [DeepLink.Play] into what to play, on whichever backend has it.
 *
 * An item link plays a download at once when its server is away; otherwise it waits up to [serverWait] for the server
 * (none in an offline session), fetches the item and picks by kind: a movie, episode or clip plays as it is; a show or
 * season shuffles with [PlayMode.SHUFFLE]; a show plays its On Deck episode, else its first episode (specials last); a
 * season its first unwatched episode, else its first. A catalogue link waits for any server, finds every copy of the
 * title, and resumes the copy watched last. A playlist plays as [PlayMode] says; one named by its title is found the same
 * way, and a title several have finds none of them.
 *
 * [find] finds the title itself the same way, for its page.
 */
class PlayLinkResolver(private val sources: PlayLinkSources, private val serverWait: Duration = SERVER_WAIT) {
    suspend fun resolve(link: DeepLink.Play): PlayLinkResolution = when (val target = link.target) {
        is PlayTarget.Item -> resolveItem(target, link.mode)
        is PlayTarget.Catalog -> resolveCatalog(target, link.mode)
        is PlayTarget.Playlist -> resolvePlaylist(target, link.mode)
    }

    /**
     * The title [target] names, itself and not what it would play: a server's item whatever its kind, and of a catalogue
     * title's copies the one a play would take. Never a [PlayLinkResolution.Shuffle].
     */
    suspend fun find(target: PlayTarget): PlayLinkResolution = when (target) {
        is PlayTarget.Item -> resolveItem(target, mode = null)
        is PlayTarget.Catalog -> resolveCatalog(target, mode = null)
        is PlayTarget.Playlist -> PlayLinkResolution.Failure(PlayLinkFailure.UNSUPPORTED_ITEM)
    }

    /** Without a [mode] the item itself ([find]). */
    private suspend fun resolveItem(target: PlayTarget.Item, mode: PlayMode?): PlayLinkResolution {
        // A show or season has no file to play, but a page of its downloaded episodes.
        suspend fun download() = sources.downloadedItem(target.serverId, target.itemId)?.takeIf { mode == null || it.kind.isVideo }
            ?.let { PlayLinkResolution.Item(it, offline = true) }
        fun usable() = usable(target.serverId)
        // A download is taken at once instead of after waiting out an absent server. At the start of a profile the
        // downloads may still be loading: the server, once there, doesn't wait for them.
        if (!usable()) {
            val early = coroutineScope {
                val download = async { download() }
                val connected = async { waitFor(::usable) }
                val found = select {
                    download.onAwait { it }
                    connected.onAwait { if (it) null else download.await() }
                }
                (found ?: if (connected.await()) null else PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE))
                    .also { coroutineContext.cancelChildren() }
            }
            if (early != null) return early
        }
        val client = sources.clientFor(target.serverId) ?: return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        val item = try {
            client.fetchItem(target.itemId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Fetching ${target.itemId} on ${target.serverId} failed" }
            return download() ?: PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        } ?: return PlayLinkResolution.Failure(PlayLinkFailure.NOT_FOUND)
        val found = item.onServer(target.serverId)
        return if (mode == null) PlayLinkResolution.Item(found) else forItem(client, found, mode)
    }

    private fun usable(serverId: ServerId) = sources.isServerOnline(serverId) && sources.clientFor(serverId) != null

    private suspend fun resolvePlaylist(target: PlayTarget.Playlist, mode: PlayMode): PlayLinkResolution {
        if (!waitFor { target.serverId?.let(::usable) ?: sources.hasOnlineServers() }) return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        val found = sources.findPlaylists(target)
        if (found.playlists.isEmpty() && found.unansweredServerIds.isNotEmpty()) return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        val playlist = found.playlists.singleOrNull()
        if (playlist == null) {
            Log.w(TAG) { "${found.playlists.size} playlists have the link's title" }
            return PlayLinkResolution.Failure(PlayLinkFailure.NOT_FOUND)
        }
        val client = ServerId.tryParse(playlist.serverId)?.let(sources.clientFor) ?: return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        return playlist(client, playlist.id, mode)
    }

    /** The playlist [id] as its own page reads it: a server's list of them doesn't always tell music from video. */
    private suspend fun playlist(client: MediaBackend, id: String, mode: PlayMode): PlayLinkResolution {
        val playlist = try {
            client.fetchPlaylistMetadata(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Playlist $id on ${client.serverId} failed" }
            null
        } ?: return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        return PlayLinkResolution.Playlist(playlist, shuffle = mode == PlayMode.SHUFFLE)
    }

    /** Without a [mode] the movie or show itself ([find]). */
    private suspend fun resolveCatalog(target: PlayTarget.Catalog, mode: PlayMode?): PlayLinkResolution = coroutineScope {
        // Discover answers while the servers connect.
        val withPlexHash = async { withPlexHash(target) }
        if (!waitFor(sources.hasOnlineServers)) {
            withPlexHash.cancel()
            return@coroutineScope PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        }
        val lookup = try {
            sources.findCatalogCopies(withPlexHash.await())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Catalogue lookup failed" }
            return@coroutineScope PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        }
        val copies = lookup.items.mapNotNull { item ->
            if (item.kind != target.kind) return@mapNotNull null
            val client = ServerId.tryParse(item.serverId)?.let(sources.clientFor) ?: return@mapNotNull null
            Copy(client, item)
        }
        if (copies.isEmpty()) {
            // A server that failed to answer or is offline may hold the title; one that can't run this query (a Plex
            // GUID on Jellyfin) does not.
            val unanswered = lookup.failedServerIds.isNotEmpty() || lookup.cancelledServerIds.isNotEmpty() ||
                lookup.unqueriedServerIds.any { !sources.isServerOnline(it) }
            return@coroutineScope PlayLinkResolution.Failure(if (unanswered) PlayLinkFailure.SERVER_UNAVAILABLE else PlayLinkFailure.NOT_FOUND)
        }

        if (target.kind == MediaKind.MOVIE) {
            // Progress is per copy (a 4K and an HD library, two servers): resume the copy watched last. The full item
            // carries current watch state.
            val fresh = copies.map { async { refreshed(it) } }.awaitAll()
            return@coroutineScope PlayLinkResolution.Item(fresh.watchedLast { it })
        }
        if (mode == PlayMode.SHUFFLE) return@coroutineScope PlayLinkResolution.Shuffle(copies.first().item)

        // Next: the copy being watched, and of several the one watched last.
        val shows = copies.map { async { onDeck(it) } }.awaitAll()
        val watching = shows.filter { it.episode != null }
        if (mode == null) {
            val latest = watching.ifEmpty { shows }.watchedLast { it.show }
            return@coroutineScope PlayLinkResolution.Item(latest.show.onServer(latest.copy.serverId))
        }
        if (watching.isNotEmpty()) {
            val latest = watching.watchedLast { it.show }
            return@coroutineScope PlayLinkResolution.Item(latest.episode!!.onServer(latest.copy.serverId), showPlay = true)
        }
        val first = copies.first()
        firstEpisode(first.client, first.item, showPlay = true)
    }

    /** [target] with the Plex GUID hash Discover has for its catalogue ids, or [target] itself. */
    private suspend fun withPlexHash(target: PlayTarget.Catalog): PlayTarget.Catalog {
        val resolve = sources.resolvePlexHash
        if (target.plexHash != null || !target.ids.hasCatalogIds || resolve == null) return target
        return try {
            val hash = resolve(target)
            if (hash.isNullOrEmpty()) target else target.copy(plexHash = hash)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Best effort: the catalogue ids still find the title elsewhere.
            Log.w(TAG, e) { "Plex Discover lookup failed" }
            target
        }
    }

    private suspend fun refreshed(copy: Copy): MediaItem = try {
        copy.client.fetchItem(copy.item.id)?.onServer(copy.serverId) ?: copy.item
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "Refreshing ${copy.item.globalKey} failed" }
        copy.item
    }

    private suspend fun onDeck(copy: Copy): OnDeck = try {
        val result = copy.client.fetchItemWithOnDeck(copy.item.id)
        OnDeck(copy, result.item ?: copy.item, result.onDeckEpisode)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "On Deck lookup for ${copy.item.globalKey} failed" }
        OnDeck(copy, copy.item, null)
    }

    private suspend fun forItem(client: MediaBackend, item: MediaItem, mode: PlayMode): PlayLinkResolution = when (item.kind) {
        MediaKind.MOVIE, MediaKind.EPISODE, MediaKind.CLIP -> PlayLinkResolution.Item(item)
        MediaKind.SHOW, MediaKind.SEASON -> when {
            mode == PlayMode.SHUFFLE -> PlayLinkResolution.Shuffle(item)
            else -> {
                val onDeck = if (item.kind == MediaKind.SHOW) onDeck(Copy(client, item)).episode else null
                val showPlay = item.kind == MediaKind.SHOW
                if (onDeck != null) {
                    PlayLinkResolution.Item(onDeck.onServer(client.serverId), showPlay = true)
                } else {
                    firstEpisode(client, item, preferUnwatched = !showPlay, showPlay = showPlay)
                }
            }
        }
        MediaKind.PLAYLIST -> playlist(client, item.id, mode)
        else -> PlayLinkResolution.Failure(PlayLinkFailure.UNSUPPORTED_ITEM)
    }

    /**
     * The first episode of [container] (specials last), or with [preferUnwatched] the first not yet watched; [showPlay]
     * when it plays as the show's Play.
     */
    private suspend fun firstEpisode(client: MediaBackend, container: MediaItem, preferUnwatched: Boolean = false, showPlay: Boolean = false): PlayLinkResolution {
        val episodes = try {
            client.fetchPlayableDescendants(container.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "Episodes of ${container.globalKey} failed" }
            return PlayLinkResolution.Failure(PlayLinkFailure.SERVER_UNAVAILABLE)
        }
        val ordered = episodes.filter { it.kind == MediaKind.EPISODE }.sortedWith(Comparator(::compareEpisodesSpecialsLast))
        val episode = (if (preferUnwatched) firstUnwatchedEpisode(ordered) else null) ?: ordered.firstOrNull()
            ?: return PlayLinkResolution.Failure(PlayLinkFailure.NOT_FOUND)
        return PlayLinkResolution.Item(episode.onServer(client.serverId), showPlay = showPlay)
    }

    /** Waits up to [serverWait] for [ready], checking again whenever the servers change; whether it became true. */
    private suspend fun waitFor(ready: () -> Boolean): Boolean {
        if (ready()) return true
        if (serverWait <= Duration.ZERO) return false
        return withTimeoutOrNull(serverWait) { sources.serversChanged.first { ready() } } != null || ready()
    }

    private class Copy(val client: MediaBackend, val item: MediaItem) {
        val serverId: ServerId get() = ServerId.tryParse(item.serverId) ?: client.serverId
    }

    private class OnDeck(val copy: Copy, val show: MediaItem, val episode: MediaItem?)

    companion object {
        /** How long a link waits for the server it needs to come online, e.g. while the app reconnects after a wake. */
        val SERVER_WAIT: Duration = 20.seconds
        private const val TAG = "PlayLink"
    }
}

/** [this] item with its server stamped on, for rows a backend returns without one. */
private fun MediaItem.onServer(serverId: ServerId): MediaItem = if (this.serverId == null) copy(serverId = serverId.value) else this

/** The entry whose item was watched last; the first on a tie, so with nothing watched the first (best) copy. */
private fun <T> List<T>.watchedLast(item: (T) -> MediaItem): T =
    reduce { a, b -> if ((item(b).lastViewedAt ?: 0) > (item(a).lastViewedAt ?: 0)) b else a }
