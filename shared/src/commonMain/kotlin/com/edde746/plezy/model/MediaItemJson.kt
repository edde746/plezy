package com.edde746.plezy.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

// The persisted JSON of items and their parts: offline caches and download rows store it, and rows written by earlier
// app versions must keep reading. `backend` carries the server kind; null fields are omitted; Plex-only fields are
// written for Plex items only.

private fun <T> objectsOrNull(raw: JsonElement?, fromJson: (JsonObject) -> T?): List<T>? =
    (raw as? JsonArray)?.mapNotNull { (it as? JsonObject)?.let(fromJson) }

private fun JsonObject.string(key: String): String? = this[key].asStringOrNull

private fun JsonObject.strings(key: String): List<String>? = stringListFromRaw(this[key])

private fun JsonObject.stringifiedStrings(key: String): List<String>? = stringListFromRaw(this[key], stringify = true)

fun MediaItem.toJson(): JsonObject {
    val plex = backend == BackendKind.PLEX
    return buildJsonObject {
        put("backend", backend.id)
        put("id", id)
        put("kind", kind.id)
        putOpt("guid", guid)
        putOpt("title", title)
        putOpt("titleSort", titleSort)
        putOpt("summary", summary)
        putOpt("tagline", tagline)
        putOpt("originalTitle", originalTitle)
        if (plex) putOpt("editionTitle", editionTitle)
        putOpt("studio", studio)
        putOpt("year", year)
        putOpt("originallyAvailableAt", originallyAvailableAt)
        putOpt("contentRating", contentRating)
        putOpt("parentId", parentId)
        putOpt("parentTitle", parentTitle)
        putOpt("parentThumbPath", parentThumbPath)
        putOpt("parentIndex", parentIndex)
        putOpt("index", index)
        putOpt("indexEnd", indexEnd)
        putOpt("grandparentId", grandparentId)
        putOpt("grandparentTitle", grandparentTitle)
        putOpt("grandparentThumbPath", grandparentThumbPath)
        putOpt("grandparentArtPath", grandparentArtPath)
        putStrings("grandparentBackdropPaths", grandparentBackdropPaths)
        putOpt("trackArtist", trackArtist?.toJson())
        putOpt("thumbPath", thumbPath)
        putOpt("artPath", artPath)
        putStrings("backdropPaths", backdropPaths)
        putOpt("clearLogoPath", clearLogoPath)
        putOpt("backgroundSquarePath", backgroundSquarePath)
        putOpt("durationMs", durationMs)
        putOpt("viewOffsetMs", viewOffsetMs)
        putOpt("viewCount", viewCount)
        putOpt("lastViewedAt", lastViewedAt)
        putOpt("leafCount", leafCount)
        putOpt("viewedLeafCount", viewedLeafCount)
        putOpt("childCount", childCount)
        putOpt("addedAt", addedAt)
        putOpt("updatedAt", updatedAt)
        putOpt("rating", rating)
        putOpt("userRating", userRating)
        putObjects("ratings", ratings) { it.toJson() }
        putOpt("isFavorite", isFavorite)
        putStrings("genres", genres)
        // The names alone under the key versions before the credits read; the credits beside them.
        putStrings("directors", directors?.map { it.tag })
        putObjects("directorCredits", directors) { it.toJson() }
        putStrings("writers", writers)
        putStrings("producers", producers)
        putStrings("countries", countries)
        putStrings("collections", collections)
        putStrings("labels", labels)
        putStrings("styles", styles)
        putStrings("moods", moods)
        putObjects("roles", roles) { it.toJson() }
        putObjects("mediaVersions", mediaVersions) { it.toJson() }
        putOpt("libraryId", libraryId)
        putOpt("libraryTitle", libraryTitle)
        if (plex) {
            putOpt("trailerKey", trailerKey)
            // Plex's playlist entry id is numeric on the wire.
            val numericPlaylistItemId = playlistItemId?.toLongOrNull()
            if (numericPlaylistItemId != null) put("playlistItemId", numericPlaylistItemId) else putOpt("playlistItemId", playlistItemId)
            putOpt("playQueueItemId", playQueueItemId)
            putOpt("subtype", subtype)
        } else {
            putOpt("playlistItemId", playlistItemId)
        }
        putOpt("serverId", serverId)
        putOpt("serverName", serverName)
        putOpt("backendFolderKey", backendFolderKey)
        putOpt("raw", raw)
    }
}

/** Reads [toJson]'s output. A missing or unknown `backend` reads as Plex, as rows from before Jellyfin support do. */
fun MediaItem.Companion.fromJson(json: JsonObject): MediaItem {
    val backend = BackendKind.fromString(json.string("backend"))
    val plex = backend == BackendKind.PLEX
    return MediaItem(
        id = readStringField(json, "id") ?: "",
        backend = backend,
        kind = MediaKind.fromString(json.string("kind")),
        guid = json.string("guid"),
        title = json.string("title"),
        titleSort = json.string("titleSort"),
        summary = json.string("summary"),
        tagline = json.string("tagline"),
        originalTitle = json.string("originalTitle"),
        editionTitle = if (plex) json.string("editionTitle") else null,
        studio = json.string("studio"),
        year = json["year"].flexibleInt(),
        originallyAvailableAt = json.string("originallyAvailableAt"),
        contentRating = json.string("contentRating"),
        parentId = json.string("parentId"),
        parentTitle = json.string("parentTitle"),
        parentThumbPath = json.string("parentThumbPath"),
        parentIndex = json["parentIndex"].flexibleInt(),
        index = json["index"].flexibleInt(),
        indexEnd = json["indexEnd"].flexibleInt(),
        grandparentId = json.string("grandparentId"),
        grandparentTitle = json.string("grandparentTitle"),
        grandparentThumbPath = json.string("grandparentThumbPath"),
        grandparentArtPath = json.string("grandparentArtPath"),
        grandparentBackdropPaths = json.strings("grandparentBackdropPaths"),
        trackArtist = (json["trackArtist"] as? JsonObject)?.let { MediaRole.fromJson(it) },
        thumbPath = json.string("thumbPath"),
        artPath = json.string("artPath"),
        backdropPaths = json.strings("backdropPaths"),
        clearLogoPath = json.string("clearLogoPath"),
        backgroundSquarePath = json.string("backgroundSquarePath"),
        durationMs = json["durationMs"].flexibleLong(),
        viewOffsetMs = json["viewOffsetMs"].flexibleLong(),
        viewCount = json["viewCount"].flexibleInt(),
        lastViewedAt = json["lastViewedAt"].flexibleLong(),
        leafCount = json["leafCount"].flexibleInt(),
        viewedLeafCount = json["viewedLeafCount"].flexibleInt(),
        childCount = json["childCount"].flexibleInt(),
        addedAt = json["addedAt"].flexibleLong(),
        updatedAt = json["updatedAt"].flexibleLong(),
        rating = json["rating"].flexibleDouble(),
        userRating = json["userRating"].flexibleDouble(),
        ratings = objectsOrNull(json["ratings"]) { MediaRatingSource.fromJson(it) },
        isFavorite = json["isFavorite"].asBooleanOrNull,
        genres = json.stringifiedStrings("genres"),
        directors = objectsOrNull(json["directorCredits"]) { MediaRole.fromJson(it) }
            ?: json.stringifiedStrings("directors")?.map { MediaRole(tag = it) },
        writers = json.stringifiedStrings("writers"),
        producers = json.stringifiedStrings("producers"),
        countries = json.stringifiedStrings("countries"),
        collections = json.stringifiedStrings("collections"),
        labels = json.stringifiedStrings("labels"),
        styles = json.stringifiedStrings("styles"),
        moods = json.stringifiedStrings("moods"),
        roles = objectsOrNull(json["roles"]) { MediaRole.fromJson(it) },
        mediaVersions = objectsOrNull(json["mediaVersions"]) { MediaVersion.fromJson(it) },
        libraryId = json.string("libraryId"),
        libraryTitle = json.string("libraryTitle"),
        trailerKey = if (plex) json.string("trailerKey") else null,
        playlistItemId = if (plex) json["playlistItemId"].flexibleLong()?.toString() else json.string("playlistItemId"),
        playQueueItemId = if (plex) json["playQueueItemId"].flexibleInt() else null,
        subtype = if (plex) json.string("subtype") else null,
        serverId = json.string("serverId"),
        serverName = json.string("serverName"),
        backendFolderKey = json.string("backendFolderKey"),
        raw = json["raw"] as? JsonObject,
    )
}

fun MediaVersion.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    putOpt("width", width)
    putOpt("height", height)
    putOpt("videoResolution", videoResolution)
    putOpt("videoCodec", videoCodec)
    putOpt("bitrate", bitrate)
    putOpt("container", container)
    put("parts", JsonArray(parts.map { it.toJson() }))
    putOpt("name", name)
}

fun MediaVersion.Companion.fromJson(json: JsonObject): MediaVersion = MediaVersion(
    id = stringOrEmpty(json["id"]),
    width = json["width"].flexibleInt(),
    height = json["height"].flexibleInt(),
    videoResolution = json.string("videoResolution"),
    videoCodec = json.string("videoCodec"),
    bitrate = json["bitrate"].flexibleInt(),
    container = json.string("container"),
    parts = objectsOrNull(json["parts"]) { MediaPart.fromJson(it) }.orEmpty(),
    name = json.string("name"),
)

/** Streams are not persisted. */
fun MediaPart.toJson(): JsonObject = buildJsonObject {
    put("id", id)
    putOpt("streamPath", streamPath)
    putOpt("file", file)
    putOpt("sizeBytes", sizeBytes)
    putOpt("container", container)
    putOpt("durationMs", durationMs)
    putOpt("accessible", accessible)
    putOpt("exists", exists)
}

fun MediaPart.Companion.fromJson(json: JsonObject): MediaPart = MediaPart(
    id = stringOrEmpty(json["id"]),
    streamPath = json.string("streamPath"),
    file = json.string("file"),
    sizeBytes = json["sizeBytes"].flexibleLong(),
    container = json.string("container"),
    durationMs = json["durationMs"].flexibleLong(),
    accessible = json["accessible"].asBooleanOrNull,
    exists = json["exists"].asBooleanOrNull,
)

fun MediaRole.toJson(): JsonObject = buildJsonObject {
    putOpt("id", id)
    put("tag", tag)
    putOpt("role", role)
    putOpt("thumbPath", thumbPath)
}

fun MediaRole.Companion.fromJson(json: JsonObject): MediaRole = MediaRole(
    id = json.string("id"),
    tag = stringOrEmpty(json["tag"]),
    role = json.string("role"),
    thumbPath = json.string("thumbPath"),
)

/** `{source, value, votes?}`. */
fun MediaRatingSource.toJson(): JsonObject = buildJsonObject {
    put("source", source)
    put("value", value)
    putOpt("votes", votes)
}

/** Null without a string `source` and a numeric `value`. */
fun MediaRatingSource.Companion.fromJson(json: JsonObject): MediaRatingSource? {
    val source = json.string("source") ?: return null
    val value = json["value"].takeIf { it.asStringOrNull == null }.flexibleDouble() ?: return null
    val votes = json["votes"].takeIf { it.asStringOrNull == null }.flexibleInt()
    return MediaRatingSource(source, value, votes)
}

/** The filter's unit and operators are not persisted; reading restores the defaults. */
fun MediaFilter.toJson(): JsonObject = buildJsonObject {
    put("filter", filter)
    put("filterType", filterType)
    put("key", key)
    put("title", title)
    put("type", type)
}

fun MediaFilter.Companion.fromJson(json: JsonObject): MediaFilter = MediaFilter(
    filter = json.string("filter") ?: "",
    filterType = json.string("filterType") ?: MediaFilterType.STRING,
    key = json.string("key") ?: "",
    title = json.string("title") ?: "",
    type = json.string("type") ?: "filter",
)

fun MediaFilterValue.toJson(): JsonObject = buildJsonObject {
    put("key", key)
    put("title", title)
    putOpt("type", type)
}

fun MediaFilterValue.Companion.fromJson(json: JsonObject): MediaFilterValue = MediaFilterValue(
    key = json.string("key") ?: "",
    title = json.string("title") ?: "",
    type = json.string("type"),
)

/** Writes every field, nulls included. */
fun MediaSort.toJson(): JsonObject = buildJsonObject {
    put("key", key)
    put("descKey", descKey)
    put("title", title)
    put("defaultDirection", defaultDirection)
    put("unsortedDirection", unsortedDirection)
}

/** Throws [IllegalArgumentException] without a string `key` and `title`. */
fun MediaSort.Companion.fromJson(json: JsonObject): MediaSort = MediaSort(
    key = requireNotNull(json.string("key")) { "MediaSort JSON has no key" },
    title = requireNotNull(json.string("title")) { "MediaSort JSON has no title" },
    descKey = json.string("descKey"),
    defaultDirection = json.string("defaultDirection"),
    unsortedDirection = json.string("unsortedDirection"),
)
