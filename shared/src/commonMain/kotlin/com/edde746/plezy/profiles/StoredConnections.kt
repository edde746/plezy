package com.edde746.plezy.profiles

import com.edde746.plezy.backend.Connection
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.plex.tv.PlexAccountConnection

/** The Plex account this row stores, or null for a Jellyfin/Emby row. */
fun StoredConnection.plexAccount(): PlexAccountConnection? =
    if (kind == BackendKind.PLEX) PlexAccountConnection.fromConfigJson(id, config, createdAt, lastAuthenticatedAt) else null

/** The Jellyfin/Emby user this row stores (its dialect from the row's kind), or null for a Plex row. */
fun StoredConnection.mediaBrowser(): JellyfinConnection? =
    kind.dialect?.let { JellyfinConnection.fromConfigJson(id, config, createdAt, lastAuthenticatedAt, it) }

/** [this] as a row to store. */
fun Connection.stored(): StoredConnection = StoredConnection(id, kind, toConfigJson(), createdAt, lastAuthenticatedAt)

/**
 * Stores [connection] in place of [expected] while the stored row still reads as [expected] (its configuration, tokens
 * included); throws IllegalStateException, storing nothing, when the row was removed or changed meanwhile (signed out,
 * signed in again, edited).
 */
suspend fun ConnectionStore.replace(connection: Connection, expected: Connection) {
    val row = get(connection.id)
    val stored = row?.let { it.plexAccount() ?: it.mediaBrowser() }
    check(row != null && stored?.toConfigJson() == expected.toConfigJson()) { "The stored connection changed." }
    upsert(connection.stored(), expected = row)
}
