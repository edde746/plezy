package com.edde746.plezy.plex

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/*
 * Readers for Plex JSON beside the lenient ones of model/Json.kt. Plex (and plex.tv) send the same field as a number, a
 * numeric string or a boolean depending on server version and the XML-to-JSON path, and a one-element list as a bare
 * object.
 */

/** A string as is; a number or boolean as its text; anything else null. */
internal fun JsonElement?.scalarString(): String? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    return p.content
}

/** Only a JSON string. */
internal fun JsonElement?.stringOrNull(): String? {
    val p = this as? JsonPrimitive ?: return null
    return if (p.isString) p.content else null
}

/** `MediaContainer` of a Plex response body, or null when the body is not an object holding an object there. */
internal fun JsonElement?.mediaContainer(): JsonObject? = (this as? JsonObject)?.get("MediaContainer") as? JsonObject
