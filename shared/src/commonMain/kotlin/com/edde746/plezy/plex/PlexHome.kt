package com.edde746.plezy.plex

import com.edde746.plezy.model.flexInt
import com.edde746.plezy.model.objectList
import com.edde746.plezy.profiles.PlexHomeUser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A Plex Home: its id and members (missing `users` reads as none). */
data class PlexHome(val id: Int, val users: List<PlexHomeUser>) {
    fun toJson(): JsonObject = buildJsonObject {
        put("id", id)
        put("users", JsonArray(users.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JsonObject): PlexHome =
            PlexHome(id = json["id"].flexInt() ?: 0, users = json["users"].objectList().map(PlexHomeUser::fromJson))
    }
}

/**
 * The token of a `/home/users/{uuid}/switch` answer. Only `authToken` is read (the rest of the body drifts); it must be
 * a non-empty string.
 */
fun parsePlexSwitchAuthToken(json: JsonObject): String {
    val token = json["authToken"].stringOrNull()
    if (token.isNullOrEmpty()) throw IllegalArgumentException("Plex /switch response has no usable authToken")
    return token
}
