package com.edde746.plezy.data.connections

import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.db.Connections
import com.edde746.plezy.log.Log
import kotlin.concurrent.Volatile
import kotlin.coroutines.cancellation.CancellationException
import kotlin.uuid.Uuid
import com.edde746.plezy.model.BackendKind
import com.edde746.plezy.plex.plexServerName
import com.edde746.plezy.profiles.mediaBrowser
import com.edde746.plezy.profiles.plexAccount
import com.edde746.plezy.profiles.repairMissingDefaults
import com.edde746.plezy.profiles.secretKey
import com.edde746.plezy.secrets.SecretStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject

/**
 * A media-server connection the user added: a Plex account with its servers, or a Jellyfin/Emby server and user.
 * [config] is the connection's configuration in Plezy's connection format, tokens included (the account's
 * `accountToken` and each `servers[].accessToken` for Plex, `accessToken` for Jellyfin/Emby). Times are epoch
 * milliseconds.
 */
data class StoredConnection(
    val id: String,
    val kind: BackendKind,
    val config: JsonObject,
    val createdAt: Long,
    val lastAuthenticatedAt: Long? = null,
)

/**
 * What a stored connection says without its tokens: its [id], [kind] and the names of its servers by server id (a Plex
 * server's client identifier, a Jellyfin/Emby server's machine id), and a Jellyfin/Emby server's [addresses].
 */
data class ConnectionSummary(
    val id: String,
    val kind: BackendKind,
    val serverNames: Map<String, String>,
    val addresses: List<String> = emptyList(),
)

/**
 * The connections (`connections`). Their tokens are taken out of the configuration into [secrets] as they're stored
 * (under a new secret version each time, [IdentitySecrets]) and put back as they're read, so none reaches the database.
 * Changes run one at a time, in the order they're asked for.
 */
class ConnectionStore(localData: LocalData, private val secrets: SecretStore) {
    private val db = localData.db
    private val identity = IdentitySecrets(db, secrets)
    private val mutations = Mutex()

    /** [SecretStore.lockable]. */
    internal val lockable: Boolean get() = secrets.lockable

    /** The connections [observe] last showed, for a read the secret store refuses. */
    @Volatile private var shown = emptyList<StoredConnection>()

    /** The connections by creation; one whose row doesn't read is left out (and logged). */
    suspend fun list(): List<StoredConnection> = db.read { connectionQueries.selectAll().executeAsList() }.mapNotNull { it.toConnection() }

    /**
     * [list] for removals: a token the secret store can't read for now is left out of its connection (logged) instead
     * of failing the read, so a sign-out goes on; signing out at a server then skips the connection.
     */
    internal suspend fun listForRemoval(): List<StoredConnection> =
        db.read { connectionQueries.selectAll().executeAsList() }.mapNotNull { it.toConnection(skipUnreadable = true) }

    /**
     * [list] now and after every change, for the screens. One a secret store that can be locked can't read for now stays
     * as last shown.
     */
    fun observe(): Flow<List<StoredConnection>> = db.observeList(db.database.connectionQueries.selectAll()).map { rows ->
        val last = shown.associateBy { it.id }
        rows.mapNotNull { row ->
            try {
                row.toConnection(certain = true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!secrets.lockable) throw e
                Log.w(TAG, e) { "connection ${row.id} can't be read for now" }
                // Never shown yet: as the rest of the app reads it, signed out where that finds no token.
                last[row.id] ?: try {
                    row.toConnection()
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        }.also { shown = it }
    }

    /**
     * The connections' summaries by creation, now and after every change, read without a secret. A row whose kind or
     * JSON doesn't read is left out (and logged); one whose backend model doesn't read is still there.
     */
    fun observeSummaries(): Flow<List<ConnectionSummary>> =
        db.observeList(db.database.connectionQueries.selectAll()).map { rows -> rows.mapNotNull { it.toSummary() } }

    suspend fun get(id: String): StoredConnection? = db.read { connectionQueries.selectById(id).executeAsOneOrNull() }?.toConnection()

    /** [get] that throws where the store can't tell whether it holds a token ([SecretStore.getCertain]). */
    internal suspend fun getCertain(id: String): StoredConnection? =
        db.read { connectionQueries.selectById(id).executeAsOneOrNull() }?.toConnection(certain = true)

    /**
     * Fails where the secret store can't say what it holds of any stored sign-in: a keyring that is locked, or not
     * running (Linux). What would be done with them waits until it can: a token read as absent passes for signed out.
     * One connection read whole shows the store works, so a keyring that is gone for good holds nothing up once one
     * server is signed in to anew. Reading may ask the user to unlock the store.
     */
    internal suspend fun checkReadable() {
        if (!secrets.lockable) return
        var failure: Exception? = null
        for (row in db.read { connectionQueries.selectAll().executeAsList() }) {
            try {
                row.secretKeys().forEach { secrets.getCertain(it) }
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = e
            }
        }
        failure?.let { throw it }
    }

    /**
     * Fails unless the store keeps a new secret, before a sign-in: its token must not be lost, and a Jellyfin or Emby
     * server drops the one it held for this device. A locked keyring refuses; without one the store's file takes it.
     */
    internal suspend fun checkWritable() {
        // A key never used before: the file would take one it already holds while the keyring refuses.
        val key = WRITE_CHECK_PREFIX + Uuid.random().toHexString()
        secrets.put(key, byteArrayOf(0))
        secrets.delete(key)
    }

    /**
     * Stores [connection]. A connection stored before keeps its creation time: it orders the connections list and picks
     * the connection a profile takes its picture from, and signing in again rebuilds the connection with a new one.
     *
     * With [expected] (the connection as it was validated), throws [ConnectionChangedException] when the stored
     * configuration, tokens included, is no longer [expected]'s.
     */
    suspend fun upsert(connection: StoredConnection, expected: StoredConnection? = null): Unit = mutations.withLock {
        val before = if (expected == null) null else db.read { connectionQueries.selectById(connection.id).executeAsOneOrNull() }
        if (expected != null) {
            val current = before?.toConnection()
            if (current == null || current.config != expected.config) throw ConnectionChangedException()
        }
        val staged = connection.staged()
        identity.write(staged.secrets) {
            if (expected != null) {
                // The same secret version holds the same tokens: they never change under it.
                val existing = tx.q.connectionQueries.selectById(connection.id).executeAsOneOrNull()
                if (existing == null || existing.config_json != before?.config_json || existing.secret_version != before.secret_version) {
                    throw ConnectionChangedException()
                }
            }
            putConnection(staged)
        }
    }

    /**
     * Removes the connection [id], its profile bindings with it; a profile left without a default binding gets its
     * lowest connection id as one. Its tokens and its bindings' tokens go too.
     */
    suspend fun remove(id: String): Unit = mutations.withLock {
        identity.write(emptyMap()) { removeConnection(id) }
    }

    /** Removes every connection, its bindings and their tokens. */
    suspend fun clear(): Unit = mutations.withLock {
        identity.write(emptyMap()) {
            val queries = tx.q
            queries.connectionQueries.selectAll().executeAsList().forEach { unreference(it.secretKeys()) }
            queries.profileQueries.selectAllBindings().executeAsList().forEach { unreference(listOf(it.secretKey())) }
            queries.connectionQueries.deleteAll()
        }
    }

    /**
     * Deletes the tokens a change interrupted by the app's end left behind. Runs at start, before any connection or
     * binding changes.
     */
    suspend fun sweepUnreferencedSecrets() = identity.sweep()

    /** This row's kind and stored configuration, or null (logged) when either won't read. */
    private fun Connections.decode(): Pair<BackendKind, JsonObject>? = try {
        BackendKind.fromId(kind) to Json.parseToJsonElement(config_json).jsonObject
    } catch (e: IllegalArgumentException) {
        // SerializationException is one too.
        Log.e(TAG, e) { "connection $id doesn't decode; it's left out" }
        null
    }

    private fun Connections.toSummary(): ConnectionSummary? {
        val (kind, stored) = decode() ?: return null
        val addresses = (stored["baseUrls"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
        val serverNames = when (kind) {
            BackendKind.PLEX -> (stored["servers"] as? JsonArray).orEmpty().mapNotNull { server ->
                val obj = server as? JsonObject ?: return@mapNotNull null
                val clientId = obj.stringOrNull("clientIdentifier") ?: return@mapNotNull null
                clientId to plexServerName(obj)
            }.toMap()
            BackendKind.JELLYFIN, BackendKind.EMBY -> {
                val machineId = stored.stringOrNull("serverMachineId")
                val name = stored.stringOrNull("serverName")
                if (machineId == null || name == null) emptyMap() else mapOf(machineId to name)
            }
        }
        return ConnectionSummary(id, kind, serverNames, listOfNotNull(stored.stringOrNull("baseUrl")).union(addresses).toList())
    }

    /** This row's connection, its tokens put back, or null (logged) when its kind, JSON or backend model won't read. */
    private suspend fun Connections.toConnection(skipUnreadable: Boolean = false, certain: Boolean = false): StoredConnection? {
        val (kind, stored) = decode() ?: return null
        val config = when (kind) {
            BackendKind.PLEX -> {
                val withServers = stored["servers"].let { servers ->
                    if (servers !is JsonArray) return@let stored
                    val revealed = servers.map { server ->
                        val obj = server as? JsonObject ?: return@map server
                        val clientId = obj.stringOrNull("clientIdentifier") ?: return@map server
                        val token = token(serverTokenKey(id, secret_version, clientId), skipUnreadable, certain) ?: return@map server
                        JsonObject(obj + (ACCESS_TOKEN to JsonPrimitive(token)))
                    }
                    JsonObject(stored + ("servers" to JsonArray(revealed)))
                }
                withServers.withSecret(ACCOUNT_TOKEN, connectionTokenKey(id, secret_version), skipUnreadable, certain)
            }
            BackendKind.JELLYFIN, BackendKind.EMBY -> stored.withSecret(ACCESS_TOKEN, connectionTokenKey(id, secret_version), skipUnreadable, certain)
        }
        val connection = StoredConnection(id, kind, config, created_at, last_authenticated_at)
        try {
            connection.plexAccount() ?: connection.mediaBrowser()
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, e) { "connection $id doesn't read as a ${kind.id} connection; it's left out" }
            return null
        }
        return connection
    }

    private suspend fun JsonObject.withSecret(field: String, key: String, skipUnreadable: Boolean, certain: Boolean): JsonObject {
        val token = token(key, skipUnreadable, certain) ?: return this
        return JsonObject(this + (field to JsonPrimitive(token)))
    }

    /**
     * The token under [key]; with [skipUnreadable], null (logged) where the store can't read it for now; with [certain],
     * it throws there instead of reading as absent.
     */
    private suspend fun token(key: String, skipUnreadable: Boolean, certain: Boolean): String? = try {
        (if (certain) secrets.getCertain(key) else secrets.get(key))?.decodeToString()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        if (!skipUnreadable) throw e
        Log.w(TAG, e) { "a connection token not read for a removal; skipped" }
        null
    }

    private companion object {
        const val TAG = "connections"

        /** Starts the key [checkWritable] writes and deletes again. */
        const val WRITE_CHECK_PREFIX = "connection.write_check."
    }
}

/** The stored connection isn't the one a change was made from: it was removed, edited or signed in again. */
class ConnectionChangedException : IllegalStateException("The connection changed after validation.")

/** A connection ready to store: its configuration without tokens, and the tokens under a new secret [version]. */
internal class StagedConnection(val connection: StoredConnection, val version: String, val config: JsonObject, val secrets: Map<String, String>)

internal fun StoredConnection.staged(): StagedConnection {
    val version = newSecretVersion()
    val stripped = kind.strip(id, version, config)
    return StagedConnection(this, version, stripped.config, stripped.secrets)
}

/** Stores [staged]'s row, naming its secret version; the keys of the row it replaces are unreferenced. */
internal fun IdentityTx.putConnection(staged: StagedConnection) {
    val queries = tx.q.connectionQueries
    val connection = staged.connection
    val configJson = staged.config.toString()
    val existing = queries.selectById(connection.id).executeAsOneOrNull()
    if (existing == null) {
        queries.insertRow(Connections(connection.id, connection.kind.id, configJson, connection.createdAt, connection.lastAuthenticatedAt, staged.version))
    } else {
        unreference(existing.secretKeys())
        queries.update(connection.kind.id, configJson, connection.lastAuthenticatedAt, staged.version, connection.id)
    }
}

/** Removes the connection [id] and its bindings, unreferencing their keys; profiles left without a default get one. */
internal fun IdentityTx.removeConnection(id: String) {
    val queries = tx.q
    queries.connectionQueries.selectById(id).executeAsOneOrNull()?.let { unreference(it.secretKeys()) }
    queries.profileQueries.selectBindingsForConnection(id).executeAsList().forEach { unreference(listOf(it.secretKey())) }
    queries.connectionQueries.deleteById(id)
    tx.repairMissingDefaults()
}

private const val ACCOUNT_TOKEN = "accountToken"
private const val ACCESS_TOKEN = "accessToken"

/** The key of connection [id]'s account or access token under secret [version] (null: unversioned). */
private fun connectionTokenKey(id: String, version: String?) = if (version == null) "connection.$id.token" else "connection.$id.v$version.token"

private fun serverTokenKey(id: String, version: String?, serverClientId: String) =
    if (version == null) "connection.$id.server.$serverClientId.token" else "connection.$id.v$version.server.$serverClientId.token"

/** A configuration with its tokens taken out, and the tokens by SecretStore key. */
internal class Stripped(val config: JsonObject, val secrets: Map<String, String>)

/**
 * [config] of the connection [id] without its tokens, which are keyed under secret [version] (null: unversioned, as an
 * earlier release's import writes them); empty tokens are dropped, not kept.
 */
internal fun BackendKind.strip(id: String, version: String?, config: JsonObject): Stripped {
    val secrets = LinkedHashMap<String, String>()
    fun JsonObject.take(field: String, key: String): JsonObject {
        stringOrNull(field)?.takeIf { it.isNotEmpty() }?.let { secrets[key] = it }
        return JsonObject(this - field)
    }
    val stripped = when (this) {
        BackendKind.PLEX -> {
            val account = config.take(ACCOUNT_TOKEN, connectionTokenKey(id, version))
            val servers = account["servers"] as? JsonArray
            if (servers == null) {
                account
            } else {
                val strippedServers = servers.map { server ->
                    if (server !is JsonObject) return@map server
                    val clientId = server.stringOrNull("clientIdentifier")
                    if (clientId == null) JsonObject(server - ACCESS_TOKEN) else server.take(ACCESS_TOKEN, serverTokenKey(id, version, clientId))
                }
                JsonObject(account + ("servers" to JsonArray(strippedServers)))
            }
        }
        BackendKind.JELLYFIN, BackendKind.EMBY -> config.take(ACCESS_TOKEN, connectionTokenKey(id, version))
    }
    return Stripped(stripped, secrets)
}

/** The SecretStore keys this row's tokens are kept under. */
internal fun Connections.secretKeys(): Set<String> {
    val keys = mutableSetOf(connectionTokenKey(id, secret_version))
    val config = try {
        Json.parseToJsonElement(config_json).jsonObject
    } catch (e: IllegalArgumentException) {
        Log.w("connections", e) { "connection $id doesn't decode; only its account token is cleared" }
        return keys
    }
    (config["servers"] as? JsonArray)?.forEach { server ->
        (server as? JsonObject)?.stringOrNull("clientIdentifier")?.let { keys += serverTokenKey(id, secret_version, it) }
    }
    return keys
}

private fun JsonObject.stringOrNull(field: String): String? = (this[field] as? JsonPrimitive)?.takeIf { it.isString }?.content
