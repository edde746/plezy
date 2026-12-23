package com.edde746.plezy.catalog

import dev.edde746.trackers.ApiFailureCategory
import dev.edde746.trackers.ApiResponse
import dev.edde746.trackers.TrackerException
import dev.edde746.trackers.TrackerService
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/*
 * Lenient readers for tracker answers: services disagree on whether an id is a number or
 * a numeric string (Simkl sends every external id as a string), and a field of the wrong type reads as absent.
 */

internal val JsonElement?.obj: JsonObject? get() = this as? JsonObject

internal val JsonElement?.arr: JsonArray? get() = this as? JsonArray

/** The objects of an array; anything else in it is skipped. */
internal val JsonElement?.objects: List<JsonObject> get() = arr?.mapNotNull { it as? JsonObject }.orEmpty()

/** A string, or `null` for any other value. */
internal val JsonElement?.string: String?
    get() = (this as? JsonPrimitive)?.takeIf { it.isString }?.content

/** A whole number from a JSON number or a numeric string (`12`, `"12"`, `12.0`). */
internal val JsonElement?.flexibleLong: Long?
    get() {
        val p = this as? JsonPrimitive ?: return null
        if (p is JsonNull) return null
        return p.longOrNull ?: p.doubleOrNull?.takeIf { it == kotlin.math.floor(it) }?.toLong() ?: p.content.trim().toLongOrNull()
    }

internal val JsonElement?.flexibleInt: Int? get() = flexibleLong?.takeIf { it in Int.MIN_VALUE..Int.MAX_VALUE }?.toInt()

internal val JsonElement?.flexibleDouble: Double?
    get() = (this as? JsonPrimitive)?.takeUnless { it is JsonNull }?.let { it.doubleOrNull ?: it.content.trim().toDoubleOrNull() }

/** `true`, `"true"`, `1`; anything else is false. */
internal val JsonElement?.flexibleBool: Boolean
    get() {
        val p = this as? JsonPrimitive ?: return false
        return p.booleanOrNull ?: (p.content == "1" || p.content.equals("true", ignoreCase = true))
    }

internal fun JsonObjectBuilder.putIfNotNull(key: String, value: String?) {
    if (value != null) put(key, value)
}

internal fun JsonObjectBuilder.putIfNotNull(key: String, value: Number?) {
    if (value != null) put(key, value)
}

/**
 * The body of a tracker's answer to [service]'s catalog call as JSON.
 *
 * @throws TrackerException.Api ([ApiFailureCategory.UNREADABLE]) when it is empty or isn't JSON.
 */
internal fun ApiResponse.body(service: TrackerService): JsonElement = json ?: throw TrackerException.Api(service, status, ApiFailureCategory.UNREADABLE)

/**
 * The body of a tracker's answer to [service]'s catalog call as a JSON object.
 *
 * @throws TrackerException.Api ([ApiFailureCategory.UNREADABLE]) when it isn't one.
 */
internal fun ApiResponse.bodyObject(service: TrackerService): JsonObject =
    json as? JsonObject ?: throw TrackerException.Api(service, status, ApiFailureCategory.UNREADABLE)

/** The fields of an answer's body; none when it isn't a JSON object. */
internal val ApiResponse.fields: JsonObject get() = json as? JsonObject ?: JsonObject(emptyMap())

/**
 * Fails a watchlist add whose answer says [service] doesn't know the title: a `not_found` group listing it (Trakt,
 * Simkl) or counting it (MDBList).
 */
internal fun ApiResponse.requireFound(service: TrackerService) {
    val missing = fields["not_found"].obj?.values.orEmpty().any { !it.arr.isNullOrEmpty() || (it.flexibleLong ?: 0) > 0 }
    if (missing) throw TrackerException.Unsupported(service, "watchlist add of a title ${service.id} doesn't know")
}
