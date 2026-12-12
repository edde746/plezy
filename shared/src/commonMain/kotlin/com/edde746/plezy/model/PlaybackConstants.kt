package com.edde746.plezy.model

/**
 * A play queue kept on the client, for Jellyfin, Emby and any backend without server-side queues. Plex's server play
 * queues never become one.
 */
data class LocalPlayQueue(val items: List<MediaItem>, val currentIndex: Int? = null, val shuffled: Boolean = false)
