package com.edde746.plezy.playback.mpv

import com.edde746.plezy.net.isCredentialHeader

/**
 * The [headers] mpv gets with a file ([dev.edde746.mpv.engine.LoadRequest.headers],
 * [dev.edde746.mpv.engine.AudioMedia.headers]): none that carries a credential ([isCredentialHeader]). FFmpeg resends
 * its headers to every host a redirect leads to, https to http included; a server's stream URL carries its token in its
 * query, which a redirect doesn't take along (Plex's `X-Plex-Token`, Jellyfin's and Emby's `api_key`), and the segments
 * of a Plex transcode need none.
 */
fun mpvHeaders(headers: Map<String, String>): Map<String, String> = headers.filterKeys { !isCredentialHeader(it) }
