package com.edde746.plezy.jellyfin

import com.edde746.plezy.backend.MediaServerTimeouts
import com.edde746.plezy.lang.LanguageTags
import com.edde746.plezy.log.Log
import com.edde746.plezy.model.MediaBrowserDialect
import com.edde746.plezy.model.MediaKind
import com.edde746.plezy.playback.session.SubtitleDownloadOutcome
import com.edde746.plezy.playback.session.SubtitleSearchHit
import com.edde746.plezy.playback.tracks.FoundSubtitle
import com.edde746.plezy.playback.tracks.SourceSwitchOutcome
import com.edde746.plezy.playback.tracks.SubtitleSearchVideo
import com.edde746.plezy.playback.tracks.subtitleDownloadOutcomeFor
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject

/**
 * Subtitle search through the server's subtitle fetchers (`/Items/{id}/RemoteSearch/Subtitles`), on Jellyfin only: Emby
 * keeps those routes for Premiere. Every call names the playing version's item ([itemIdOf]).
 */
internal class JellyfinSubtitleSearch(
    private val core: JellyfinCore,
    private val timeSource: TimeSource = TimeSource.Monotonic,
    /** [id]'s detail row straight from the server, written where playback reads it; any failure throws. */
    private val fetchItemRow: suspend (id: String) -> JsonObject,
) {
    /** Whether this user may search ([probe]). */
    @Volatile
    var available = false
        private set

    /** Counts [probe]s, which run on [JellyfinCore.onRequests]: only the latest one answers. */
    private var probes = 0

    /**
     * Follows the user's [policy], read at each health check: subtitle management (always an admin's) and a subtitle
     * fetcher in `/Libraries/AvailableOptions`, readable by any user. Capped like the user probe; a failure keeps the
     * last answer. A refusal isn't reported: the health check verifying it would probe again.
     */
    suspend fun probe(policy: JsonObject) {
        if (core.dialect != MediaBrowserDialect.JELLYFIN) return
        val probe = ++probes
        if (policy.bool("IsAdministrator") != true && policy.bool("EnableSubtitleManagement") != true) {
            available = false
            return
        }
        try {
            val timeout = MediaServerTimeouts.JELLYFIN_PROBE
            val options = withTimeoutOrNull(timeout) { core.transport.get("/Libraries/AvailableOptions", timeout = timeout, allowEndpointFailover = false, reportRefusal = false) } ?: return
            if (probe != probes || options.statusCode !in 200..299) return
            available = (options.data as? JsonObject)?.objects("SubtitleFetchers").orEmpty().isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, e) { "subtitle fetcher probe failed" }
        }
    }

    /** Jellyfin searches films and episodes only; a stacked film's later parts are plain videos to it. */
    fun searchesFor(video: SubtitleSearchVideo): Boolean = video.part == 0 && (video.item.kind == MediaKind.MOVIE || video.item.kind == MediaKind.EPISODE)

    /**
     * The search takes no title ([JellyfinClient.subtitleTitleFiltersByReleaseName]). A regional variant is searched as
     * its language, which the Open Subtitles plugin reads as European Portuguese or Simplified Chinese: it splits its
     * subtitle ids on dashes.
     */
    suspend fun find(video: SubtitleSearchVideo, language: String): List<FoundSubtitle> {
        val id = itemIdOf(video)
        val code = LanguageTags.primary(language)
        val response = core.get("/Items/${JellyfinCore.segment(id)}/RemoteSearch/Subtitles/${JellyfinCore.segment(code)}").throwIfError()
        return (response.data as? JsonArray).orEmpty().filterIsInstance<JsonObject>().mapNotNull { row ->
            val subtitleId = row.str("Id") ?: return@mapNotNull null
            // The downloaded file is known by its format's extension ([JellyfinFoundSubtitle.matches]): no format, no
            // file.
            val format = row.str("Format") ?: return@mapNotNull null
            val detail = listOfNotNull(row.str("ProviderName"), format.uppercase(), "SDH".takeIf { row.bool("HearingImpaired") == true })
            JellyfinFoundSubtitle(SubtitleSearchHit(subtitleId, row.str("Name") ?: subtitleId, detail.joinToString(" · ")), subtitleId, code, format, row.bool("Forced") == true)
        }
    }

    /**
     * The server saves the provider's file, answers 204 even when the provider failed, then rescans the item, which
     * lists external files first and renumbers every stream. So the download is the one new file, by path against the
     * listing read before it, in its language, format and forced flag: two decline it at once, none within 30 s of it
     * (polled every 2 s) times out. The files already there move too: [switchToSource] gets their new indexes, by path.
     */
    suspend fun download(
        video: SubtitleSearchVideo,
        found: FoundSubtitle,
        isCurrent: () -> Boolean,
        switchToSource: suspend (Int, Map<Int, Int>) -> SourceSwitchOutcome,
    ): SubtitleDownloadOutcome {
        val result = found as? JellyfinFoundSubtitle ?: error("not a Jellyfin search result")
        val id = itemIdOf(video)
        val before = externalSubtitles(fetchItemRow(id), id)
        core.onRequests { core.post("/Items/${JellyfinCore.segment(id)}/RemoteSearch/Subtitles/${JellyfinCore.segment(result.id)}").throwIfError() }
        val deadline = timeSource.markNow() + POLL_TIMEOUT
        while (deadline.hasNotPassedNow()) {
            delay(POLL_INTERVAL)
            if (!isCurrent()) return SubtitleDownloadOutcome.NOT_APPLIED
            var listing = emptyMap<String, JsonObject>()
            val added = try {
                listing = externalSubtitles(fetchItemRow(id), id)
                val new = listing.filter { (path, stream) -> path !in before && result.matches(path, stream) }
                // Playback reads the playing item's row, which lists a merged version's streams too: the file's index
                // is taken there, by its path. A failed refresh retries.
                if (new.size == 1 && video.item.id != id) listing = externalSubtitles(fetchItemRow(video.item.id), id)
                listing.filterKeys { it in new }.values
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "subtitle download poll failed" }
                emptyList()
            }
            if (!isCurrent() || added.size > 1) return SubtitleDownloadOutcome.NOT_APPLIED
            added.singleOrNull()?.int("Index")?.let { return subtitleDownloadOutcomeFor(switchToSource(it, renumbered(before, listing))) }
        }
        return SubtitleDownloadOutcome.TIMED_OUT
    }

    /** The index each file listed [before] the download has [after] it: the rescan renumbered them all. */
    private fun renumbered(before: Map<String, JsonObject>, after: Map<String, JsonObject>): Map<Int, Int> = buildMap {
        for ((path, old) in before) {
            val from = old.int("Index") ?: continue
            val to = after[path]?.int("Index") ?: continue
            put(from, to)
        }
    }

    /**
     * The external subtitle streams of [row]'s source [sourceId], by file path. A row without that source, its streams
     * or a file's path throws: a file it leaves out would pass for a new one.
     */
    private fun externalSubtitles(row: JsonObject, sourceId: String): Map<String, JsonObject> {
        val source = row.objects("MediaSources").firstOrNull { it.str("Id") == sourceId } ?: error("no media source $sourceId")
        val streams = source.array("MediaStreams") ?: error("no streams in media source $sourceId")
        return streams.filterIsInstance<JsonObject>().filter { it.str("Type") == "Subtitle" && it.bool("IsExternal") == true }
            .associateBy { it.str("Path") ?: error("an external subtitle without a path") }
    }

    private companion object {
        const val TAG = "JellyfinSubtitleSearch"
        val POLL_INTERVAL = 2.seconds
        val POLL_TIMEOUT = 30.seconds

        /** A merged alternate version's source is an item of its own: its id is that item's. */
        fun itemIdOf(video: SubtitleSearchVideo): String = video.mediaSourceId ?: video.item.id
    }
}

/** A row of a Jellyfin subtitle search: the fetcher's subtitle [id], searched in [language]. */
internal class JellyfinFoundSubtitle(override val hit: SubtitleSearchHit, val id: String, val language: String, val format: String, val forced: Boolean) : FoundSubtitle {
    /**
     * Whether the external file at [path] is this subtitle. Jellyfin 10.11 to 12.4 keep a language whose name has a
     * dash ("Greek, Modern (1453-)") as that name; the file name still carries the searched code.
     */
    fun matches(path: String, stream: JsonObject): Boolean {
        val have = LanguageTags.canonical(stream.str("Language"))
        val wanted = LanguageTags.canonical(language)
        val inLanguage = if (have != null) wanted != null && LanguageTags.primary(have) == LanguageTags.primary(wanted)
        else ".${language.lowercase()}." in path.substringAfterLast('/').lowercase()
        return inLanguage && (stream.bool("IsForced") == true) == forced && path.lowercase().endsWith(".${format.lowercase()}")
    }
}
