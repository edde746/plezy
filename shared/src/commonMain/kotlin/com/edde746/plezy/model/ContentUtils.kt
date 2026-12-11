package com.edde746.plezy.model

/** Library and item type strings as servers send them. */
object ContentTypes {
    const val MOVIE = "movie"
    const val SHOW = "show"
    const val SEASON = "season"
    const val EPISODE = "episode"
    const val ARTIST = "artist"
    const val ALBUM = "album"
    const val TRACK = "track"
    const val COLLECTION = "collection"
    const val PLAYLIST = "playlist"
    const val CLIP = "clip"
}

private val COUNTRY_PREFIX = Regex("^[a-z]{2,3}/(.+)$", RegexOption.IGNORE_CASE)

/** A content rating without its country prefix (`gb/15` → `15`, `deu/16` → `16`); empty for null or empty. */
fun formatContentRating(contentRating: String?): String {
    if (contentRating.isNullOrEmpty()) return ""
    return COUNTRY_PREFIX.find(contentRating)?.groupValues?.get(1) ?: contentRating
}
