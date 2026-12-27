package com.edde746.plezy.livetv

import com.edde746.plezy.backend.MediaBackend
import com.edde746.plezy.servers.LiveTvServerEntry

/**
 * [client]'s Live TV sources: with DVRs (Plex), one entry per DVR; otherwise one entry keyed by the backend's id (`jellyfin`, `emby`) when
 * [LiveTvSupport.isAvailable]; else none. A failed DVR list throws.
 */
suspend fun liveTvServerEntries(client: MediaBackend): List<LiveTvServerEntry> {
    val dvrs = client.liveTvDvr?.fetchDvrs().orEmpty()
    if (dvrs.isNotEmpty()) return dvrs.map { LiveTvServerEntry(client.serverId, it.key, it.lineup, dvrs) }
    if (!client.liveTv.isAvailable()) return emptyList()
    return listOf(LiveTvServerEntry(client.serverId, client.backend.id))
}

/**
 * The channels [client] tunes through [entry], each stamped with the server and DVR it tunes on: those the DVR has
 * enabled (Plex maps them; Jellyfin and Emby list subscribed channels only). A failed request throws.
 */
suspend fun liveTvEntryChannels(client: MediaBackend, entry: LiveTvServerEntry): List<LiveTvChannel> {
    val dvrs = entry.dvrs.filter { it.key == entry.dvrKey }.ifEmpty { entry.dvrs }
    val enabled = if (dvrs.none { it.channelMappings.isNotEmpty() }) {
        null
    } else {
        dvrs.flatMap { dvr -> dvr.channelMappings.filter { it.enabled == true }.mapNotNull { it.channelKey } }.toSet()
    }
    return client.liveTv.fetchChannels(entry.lineup)
        .filter { enabled == null || it.key in enabled }
        .map { it.copy(serverId = entry.serverId.value, liveDvrKey = entry.dvrKey) }
}

/** The channels as the guide lists them and a zap steps through them: each once, by number, those without one last. */
fun List<LiveTvChannel>.inChannelOrder(): List<LiveTvChannel> =
    distinctBy { it.scopeKey }.sortedWith(compareBy({ it.numberPart(0) ?: Int.MAX_VALUE }, { it.numberPart(1) ?: 0 }))

/** The channel number's major (0) or minor (1) part: 5.10 is the tenth of 5, after 5.2. */
private fun LiveTvChannel.numberPart(index: Int): Int? = number?.split('.', '-')?.getOrNull(index)?.trim()?.toIntOrNull()
