package com.edde746.plezy.links

import com.edde746.plezy.livetv.LiveLink
import com.edde746.plezy.livetv.LiveTvStartPosition
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.ExternalIds
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.model.ServerId
import com.edde746.plezy.model.isWellFormedItemId
import com.edde746.plezy.net.UriComponent
import com.edde746.plezy.profiles.PlexHomeProfile
import com.edde746.plezy.profiles.Profile

/**
 * A `plezy://` link. The one grammar for every platform: the platforms hand the URL over unchanged
 * ([com.edde746.plezy.app.RootSession.openUrl]) and only this file reads it.
 *
 * ```text
 * plezy://open
 * plezy://open?server=<serverId>&id=<itemId>             (a title's page: named as `play` names it)
 * plezy://open?type=movie|show&tmdb=<n>|tvdb=<n>|imdb=tt<n>|plex=<hash>
 * plezy://play?server=<serverId>&id=<itemId>[&mode=next|shuffle]
 * plezy://play?type=movie|show&tmdb=<n>|tvdb=<n>|imdb=tt<n>|plex=<hash>[&mode=next|shuffle]
 * plezy://play?type=playlist&title=<title>[&server=<serverId>][&mode=next|shuffle]
 * plezy://play?content_id=plezy_<serverId>_<itemId>      (launcher shelf rows)
 * plezy://live?channel=<channel>[&server=<serverId>][&start=beginning|live]
 * plezy://search[?query=<text>]
 * plezy://external-player/<result>/<session>?...           (external player return links)
 * ```
 *
 * Every link except the external-player return link may add `profile=<profile>`, matched by [resolveLinkProfile]. The
 * app switches to that profile before acting on the link; a protected profile still asks for its PIN.
 *
 * Every parameter value is trimmed and a blank one counts as absent. Once a link is written onto an NFC tag or into a
 * home automation it is a contract: parameters may be added, never renamed.
 */
sealed interface DeepLink {
    /** The profile the link names, as written in the link. */
    val profile: String?

    /** This link as a URL. Parsing the result yields an equal link. */
    fun toUrl(): String

    /**
     * `plezy://open`: bring the app forward, as [profile] when the link names one, and with a [target] show that title's
     * page.
     */
    data class Open(override val profile: String? = null, val target: PlayTarget? = null) : DeepLink {
        override fun toUrl(): String = url(OPEN, target?.params().orEmpty() + profileParam(profile))
    }

    /**
     * `plezy://play`: play one title or playlist. [mode] is used when the target is a show, a season or a playlist;
     * movies and episodes ignore it.
     */
    data class Play(val target: PlayTarget, val mode: PlayMode = PlayMode.NEXT, override val profile: String? = null) : DeepLink {
        override fun toUrl(): String = url(
            PLAY,
            target.params() + listOfNotNull(if (mode == PlayMode.SHUFFLE) "mode" to "shuffle" else null) + profileParam(profile),
        )
    }

    /**
     * `plezy://live`: tune a live TV channel. [channel] is matched against the channel key, identifier, number and call
     * sign; [serverId] restricts the lookup to one server; [start] answers the "watch from start" prompt.
     */
    data class Live(
        val channel: String,
        val serverId: ServerId? = null,
        val start: LiveTvStartPosition = LiveTvStartPosition.ASK,
        override val profile: String? = null,
    ) : DeepLink {
        /** The channel and start Live TV tunes ([LiveLink.resolve]). */
        val channelLink: LiveLink get() = LiveLink(channel, serverId, start)

        override fun toUrl(): String = url(
            LIVE,
            buildList {
                add("channel" to channel)
                serverId?.let { add("server" to it.value) }
                when (start) {
                    LiveTvStartPosition.ASK -> Unit
                    LiveTvStartPosition.BEGINNING -> add("start" to "beginning")
                    LiveTvStartPosition.LIVE -> add("start" to "live")
                }
                addAll(profileParam(profile))
            },
        )
    }

    /**
     * `plezy://search`: show Search with [query] typed and searched, or empty and ready to type in without one. It only
     * searches: it opens and plays none of what it finds. [query] is one line, as the search field holds it
     * ([searchText]).
     */
    data class Search(val query: String? = null, override val profile: String? = null) : DeepLink {
        override fun toUrl(): String = url(SEARCH, listOfNotNull(query?.let { "query" to it }) + profileParam(profile))
    }

    /**
     * `plezy://external-player/<result>/<session>`: an external player handing control back (x-callback-url). The
     * player appends its own query parameters, so the whole [url] is kept. It never names a profile.
     */
    data class ExternalPlayerReturn(val url: String) : DeepLink {
        override val profile: String? get() = null

        override fun toUrl(): String = url
    }

    companion object {
        const val SCHEME = "plezy"
        private const val OPEN = "open"
        private const val PLAY = "play"
        private const val LIVE = "live"
        private const val SEARCH = "search"
        private const val EXTERNAL_PLAYER = "external-player"

        /** The longest text a search link may carry: every server is asked for it, and no title comes near it. */
        private const val MAX_QUERY_LENGTH = 200

        /** The parameters that name a title ([parseTarget]): an open link with any of them must name one whole. */
        private val TITLE_PARAMS = listOf("content_id", "server", "id", "type", "tmdb", "tvdb", "imdb", "plex")

        /** [link] as a Plezy link, or null when it is not a well-formed one. */
        fun parse(link: String): DeepLink? {
            val url = link.trim()
            val colon = url.indexOf(':')
            if (colon <= 0 || !url.substring(0, colon).equals(SCHEME, ignoreCase = true)) return null
            val rest = url.substring(colon + 1).substringBefore('#')
            if (!rest.startsWith("//")) return null
            val afterSlashes = rest.substring(2)
            val authorityEnd = afterSlashes.indexOfFirst { it == '/' || it == '?' }.let { if (it < 0) afterSlashes.length else it }
            val host = afterSlashes.substring(0, authorityEnd).substringAfterLast('@').substringBefore(':').lowercase()
            val query = afterSlashes.substring(authorityEnd).substringAfter('?', missingDelimiterValue = "")
            val params = QueryString.parse(query) ?: return null
            fun param(name: String): String? = params[name]?.trim()?.takeIf { it.isNotEmpty() }
            val profile = param("profile")
            return when (host) {
                OPEN -> parseOpen(::param, profile)
                PLAY -> parsePlay(::param, profile)
                LIVE -> parseLive(::param, profile)
                SEARCH -> parseSearch(::param, profile)
                EXTERNAL_PLAYER -> ExternalPlayerReturn(url)
                else -> null
            }
        }

        private fun parseOpen(param: (String) -> String?, profile: String?): Open? {
            if (TITLE_PARAMS.all { param(it) == null }) return Open(profile)
            return Open(profile, parseTarget(param) ?: return null)
        }

        private fun parsePlay(param: (String) -> String?, profile: String?): Play? {
            val mode = when (param("mode")?.lowercase()) {
                null, "next" -> PlayMode.NEXT
                "shuffle" -> PlayMode.SHUFFLE
                else -> return null
            }
            val target = parsePlaylist(param) ?: parseTarget(param) ?: return null
            return Play(target, mode, profile)
        }

        /** A playlist named by its title; with an `id` or without a title, null: [parseTarget] reads the rest. */
        private fun parsePlaylist(param: (String) -> String?): PlayTarget.Playlist? {
            if (param("type")?.lowercase() != "playlist" || param("id") != null) return null
            return PlayTarget.Playlist(param("title") ?: return null, param("server")?.let(::ServerId))
        }

        private fun parseTarget(param: (String) -> String?): PlayTarget? {
            param("content_id")?.let { contentId ->
                val (serverId, itemId) = ShelfContentId.parse(contentId) ?: return null
                return PlayTarget.Item(serverId, itemId)
            }
            val server = param("server")
            val id = param("id")
            if (server != null || id != null) {
                // Item ids are per server, so an id means nothing without its server. Its shape is checked here, as it
                // goes into the server's request paths.
                if (server == null || id == null || !isWellFormedItemId(id)) return null
                return PlayTarget.Item(ServerId(server), id)
            }
            val kind = when (param("type")?.lowercase()) {
                "movie" -> MediaKind.MOVIE
                "show" -> MediaKind.SHOW
                else -> return null
            }
            val tmdb = param("tmdb")
            val tvdb = param("tvdb")
            val imdb = param("imdb")
            val plex = param("plex")
            if (tmdb != null && !NUMBER.matches(tmdb)) return null
            if (tvdb != null && !NUMBER.matches(tvdb)) return null
            if (imdb != null && !IMDB_ID.matches(imdb)) return null
            if (plex != null && !PLEX_HASH.matches(plex)) return null
            val tmdbId = tmdb?.let { it.toIntOrNull() ?: return null }
            val tvdbId = tvdb?.let { it.toIntOrNull() ?: return null }
            val ids = ExternalIds(imdb = imdb?.lowercase(), tmdb = tmdbId, tvdb = tvdbId)
            if (!ids.hasCatalogIds && plex == null) return null
            return PlayTarget.Catalog(kind, ids, plex)
        }

        private fun parseLive(param: (String) -> String?, profile: String?): Live? {
            val channel = param("channel") ?: return null
            val start = when (param("start")?.lowercase()) {
                null -> LiveTvStartPosition.ASK
                "beginning", "start" -> LiveTvStartPosition.BEGINNING
                "live", "now" -> LiveTvStartPosition.LIVE
                else -> return null
            }
            return Live(channel, param("server")?.let(::ServerId), start, profile)
        }

        private fun parseSearch(param: (String) -> String?, profile: String?): Search? {
            val text = searchText(param("query").orEmpty())
            if (text.length > MAX_QUERY_LENGTH) return null
            return Search(text.ifEmpty { null }, profile)
        }

        /** [text] as a search field can hold it: each run of spaces, line breaks and control characters is one space. */
        private fun searchText(text: String): String =
            text.map { if (it.isWhitespace() || it.isISOControl()) ' ' else it }.joinToString("")
                .split(' ').filter { it.isNotEmpty() }.joinToString(" ")

        private fun profileParam(profile: String?): List<Pair<String, String>> = listOfNotNull(profile?.let { "profile" to it })

        private fun url(host: String, params: List<Pair<String, String>>): String =
            if (params.isEmpty()) "$SCHEME://$host" else "$SCHEME://$host?" + QueryString.encode(params)

        private val NUMBER = Regex("^[0-9]+$")
        private val IMDB_ID = Regex("^tt[0-9]+$", RegexOption.IGNORE_CASE)
        private val PLEX_HASH = Regex("^[0-9a-zA-Z]+$")
    }
}

/** How a link to a show, a season or a playlist picks what to play. */
enum class PlayMode {
    /** The episode the viewer is on: the On Deck/Next Up episode, otherwise the first episode; a playlist from its top. */
    NEXT,

    /** Every episode of the show, or the whole playlist, in random order. */
    SHUFFLE,
}

/** The title a [DeepLink.Play] plays or a [DeepLink.Open] shows. */
sealed interface PlayTarget {
    fun params(): List<Pair<String, String>>

    /** One item on one server, of any backend. */
    data class Item(val serverId: ServerId, val itemId: String) : PlayTarget {
        override fun params(): List<Pair<String, String>> = listOf("server" to serverId.value, "id" to itemId)
    }

    /** The one playlist with this [title], ignoring case, on [serverId] or on any server. Only a play link names one. */
    data class Playlist(val title: String, val serverId: ServerId? = null) : PlayTarget {
        override fun params(): List<Pair<String, String>> =
            listOfNotNull("type" to "playlist", "title" to title, serverId?.let { "server" to it.value })
    }

    /**
     * A movie or show ([kind]) by catalogue identity: every copy on every server of every backend that knows one of
     * the [ids]. [plexHash] is the Plex GUID after `plex://movie/` or `plex://show/`; only Plex servers can match it.
     */
    data class Catalog(val kind: MediaKind, val ids: ExternalIds = ExternalIds(), val plexHash: String? = null) : PlayTarget {
        init {
            require(kind == MediaKind.MOVIE || kind == MediaKind.SHOW) { "A catalogue link names a movie or a show" }
        }

        /** The full Plex GUID, or null when the link has none. */
        val plexGuid: String? get() = plexHash?.let { "plex://${kind.id}/$it" }

        override fun params(): List<Pair<String, String>> = buildList {
            add("type" to kind.id)
            ids.tmdb?.let { add("tmdb" to it.toString()) }
            ids.tvdb?.let { add("tvdb" to it.toString()) }
            ids.imdb?.let { add("imdb" to it) }
            plexHash?.let { add("plex" to it) }
        }
    }
}

/**
 * The id a launcher shelf row carries for an item (Android TV's Watch Next, the Apple TV's Top Shelf):
 * `plezy_<serverId>_<itemId>`, opened as `plezy://play?content_id=<id>`.
 */
object ShelfContentId {
    private const val PREFIX = "plezy_"

    fun build(serverId: ServerId, itemId: String): String = "$PREFIX${serverId.value}_$itemId"

    /** The link that opens [contentId]'s item. */
    fun playUrl(contentId: String): String = "${DeepLink.SCHEME}://play?" + QueryString.encode(listOf("content_id" to contentId))

    /**
     * [contentId]'s server and item, split at the first `_` after the prefix: the item id is the rest and may hold
     * `_`. Null without the prefix or a server, or when the item id isn't [isWellFormedItemId].
     */
    fun parse(contentId: String): Pair<ServerId, String>? {
        if (!contentId.startsWith(PREFIX)) return null
        val rest = contentId.substring(PREFIX.length)
        val split = rest.indexOf('_')
        if (split < 0) return null
        val serverId = ServerId.tryParse(rest.substring(0, split)) ?: return null
        val itemId = rest.substring(split + 1).takeIf(::isWellFormedItemId) ?: return null
        return serverId to itemId
    }
}

/**
 * The profile [ref] names: a profile id, else the one Plex Home user with that UUID, else the one profile with that
 * display name (both ignoring case and surrounding spaces). Null when nothing matches or a rule matches several
 * profiles.
 */
fun resolveLinkProfile(profiles: List<Profile>, ref: String): Profile? {
    profiles.firstOrNull { it.id == ref }?.let { return it }
    val wanted = ref.trim().lowercase()
    val rules = listOf<(Profile) -> Boolean>(
        { (it as? PlexHomeProfile)?.plexHomeUserUuid?.lowercase() == wanted },
        { it.displayName.trim().lowercase() == wanted },
    )
    for (rule in rules) {
        val matches = profiles.filter(rule)
        if (matches.size == 1) return matches.single()
        if (matches.size > 1) {
            Log.w(TAG) { "Profile \"$ref\" is ambiguous (${matches.size} matches)" }
            return null
        }
    }
    return null
}

/**
 * The `profile` value a generated link uses for [profile]: the Plex Home user UUID, which survives signing the account
 * in again, else the profile id.
 */
fun linkProfileRef(profile: Profile): String = (profile as? PlexHomeProfile)?.plexHomeUserUuid ?: profile.id

/**
 * A URL query as links write it: `name=value` pairs joined by `&`, a space as `+`, every byte but ASCII letters, digits
 * and `-._~` percent-encoded. Reading is strict: a `%` without two hex digits or bytes that aren't UTF-8 make the
 * query malformed. A name given twice keeps its last value.
 */
internal object QueryString {
    fun encode(params: List<Pair<String, String>>): String =
        params.joinToString("&") { (name, value) -> UriComponent.encodeForm(name) + "=" + UriComponent.encodeForm(value) }

    /** [query]'s parameters, or null when it is malformed. */
    fun parse(query: String): Map<String, String>? {
        val params = LinkedHashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val name = decode(if (eq < 0) pair else pair.substring(0, eq)) ?: return null
            val value = if (eq < 0) "" else decode(pair.substring(eq + 1)) ?: return null
            params[name] = value
        }
        return params
    }

    private fun decode(value: String): String? {
        if ('%' !in value && '+' !in value) return value
        val bytes = value.encodeToByteArray()
        val out = ByteArray(bytes.size)
        var i = 0
        var n = 0
        while (i < bytes.size) {
            val b = bytes[i]
            when (b) {
                '+'.code.toByte() -> {
                    out[n++] = ' '.code.toByte()
                    i++
                }
                '%'.code.toByte() -> {
                    if (i + 2 >= bytes.size) return null
                    val hi = hex(bytes[i + 1])
                    val lo = hex(bytes[i + 2])
                    if (hi < 0 || lo < 0) return null
                    out[n++] = ((hi shl 4) or lo).toByte()
                    i += 3
                }
                else -> {
                    out[n++] = b
                    i++
                }
            }
        }
        return try {
            out.decodeToString(0, n, throwOnInvalidSequence = true)
        } catch (_: CharacterCodingException) {
            null
        }
    }

    private fun hex(b: Byte): Int = when (val c = b.toInt().toChar()) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> -1
    }
}

private const val TAG = "DeepLink"
