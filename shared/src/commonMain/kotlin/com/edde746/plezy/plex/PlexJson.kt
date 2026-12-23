package com.edde746.plezy.plex

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/*
 * Readers for Plex JSON beside the flags and lists of model/Json.kt. Plex (and plex.tv) send the same field as a number, a
 * numeric string or a boolean depending on server version and the XML-to-JSON path, and a one-element list as a bare
 * object.
 */

/** A number (truncated) or a decimal string, never a padded one; anything else is null. */
internal fun JsonElement?.flexInt(): Int? = flexLong()?.toInt()

internal fun JsonElement?.flexLong(): Long? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    if (p.isString) return p.content.toLongOrNull()
    p.longOrNull?.let { return it }
    return p.doubleOrNull?.toLong()
}

internal fun JsonElement?.flexDouble(): Double? {
    val p = this as? JsonPrimitive ?: return null
    if (p is JsonNull) return null
    if (p.isString) return p.content.toDoubleOrNull()
    return p.doubleOrNull
}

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
