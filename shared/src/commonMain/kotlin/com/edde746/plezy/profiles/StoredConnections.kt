package com.edde746.plezy.profiles

import com.edde746.plezy.backend.Connection
import com.edde746.plezy.data.connections.ConnectionStore
import com.edde746.plezy.data.connections.StoredConnection
import com.edde746.plezy.jellyfin.JellyfinConnection
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.plex.tv.PlexAccountConnection
import kotlinx.coroutines.CancellationException

/** The Plex account this row stores, or null for a Jellyfin/Emby row. */
fun StoredConnection.plexAccount(): PlexAccountConnection? =
    if (kind == BackendKind.PLEX) PlexAccountConnection.fromConfigJson(id, config, createdAt, lastAuthenticatedAt) else null

/** The Jellyfin/Emby user this row stores (its dialect from the row's kind), or null for a Plex row. */
fun StoredConnection.mediaBrowser(): JellyfinConnection? =
    kind.dialect?.let { JellyfinConnection.fromConfigJson(id, config, createdAt, lastAuthenticatedAt, it) }

/** [this] as a row to store. */
fun Connection.stored(): StoredConnection = StoredConnection(id, kind, toConfigJson(), createdAt, lastAuthenticatedAt)

/**
 * Stores what a client learned of its connection as [connection], where the row still is what the client was made from
 * ([expected]'s sign-in and addresses). False, with nothing stored, when it was removed, edited or signed in again.
 */
suspend fun ConnectionStore.updateMediaBrowser(connection: JellyfinConnection, expected: JellyfinConnection): Boolean {
    val row = get(expected.id) ?: return false
    val stored = row.mediaBrowser()
    if (stored == null || !stored.connectsLike(expected)) return false
    if (stored == connection) return true
    return try {
        upsert(connection.stored(), expected = row)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: IllegalStateException) {
        // Changed or removed since it was read.
        false
    }
}
