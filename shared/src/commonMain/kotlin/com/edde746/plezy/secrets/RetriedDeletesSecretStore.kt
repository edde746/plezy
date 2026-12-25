package com.edde746.plezy.secrets

import com.edde746.plezy.log.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.buffered
import kotlinx.io.files.FileSystem
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * [store] whose deletes never fail: a key (or, for [deleteAll], a prefix) the store refuses to delete for now (a
 * locked Linux keyring the user doesn't open) is listed in [file] and reads as gone from then on, so what the user
 * removed never comes back. The first call of a process deletes the listed ones again; one of them written anew is no
 * longer listed. Writing a key under a listed prefix first deletes the prefix's keys, and fails while that fails: a
 * key written after a reset is never taken for one of before it.
 */
internal class RetriedDeletesSecretStore(
    private val store: SecretStore,
    private val file: Path,
    private val fileSystem: FileSystem = SystemFileSystem,
) : SecretStore {
    private val lock = Mutex()
    private var pending: Pending? = null
    private var retried = false

    override suspend fun get(key: String): ByteArray? = if (listed(key)) null else store.get(key)

    override suspend fun getCertain(key: String): ByteArray? = if (listed(key)) null else store.getCertain(key)

    override suspend fun put(key: String, value: ByteArray) {
        lock.withLock {
            val blocking = load().prefixes.filter { key.startsWith(it) }
            if (blocking.isNotEmpty()) {
                // Throws while the store still refuses: nothing is written then.
                for (prefix in blocking) store.deleteAll(prefix)
                save(load().let { it.copy(prefixes = it.prefixes - blocking.toSet()) })
            }
            store.put(key, value)
            if (key in load().keys) save(load().let { it.copy(keys = it.keys - key) })
        }
    }

    override suspend fun delete(key: String) {
        lock.withLock {
            if (load().prefixes.any { key.startsWith(it) }) return
            try {
                store.delete(key)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "a secret not deleted for now, deleted at the next start" }
                save(load().let { it.copy(keys = it.keys + key) })
            }
        }
    }

    override suspend fun deleteAll(prefix: String) {
        lock.withLock {
            try {
                store.deleteAll(prefix)
                val now = load()
                if (now.keys.any { it.startsWith(prefix) }) save(now.copy(keys = now.keys.filterNot { it.startsWith(prefix) }.toSet()))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, e) { "secrets not deleted for now, deleted at the next start" }
                save(load().let { it.copy(prefixes = it.prefixes + prefix) })
            }
        }
    }

    override val unprotectedFile: String? get() = store.unprotectedFile

    /** Whether [key] was deleted for the app but not yet in [store]; the first call of a process retries those. */
    private suspend fun listed(key: String): Boolean = lock.withLock {
        retryOnce()
        val now = load()
        key in now.keys || now.prefixes.any { key.startsWith(it) }
    }

    private suspend fun retryOnce() {
        if (retried) return
        retried = true
        var now = load()
        if (now.keys.isEmpty() && now.prefixes.isEmpty()) return
        for (prefix in now.prefixes) {
            if (attempt { store.deleteAll(prefix) }) now = now.copy(prefixes = now.prefixes - prefix)
        }
        for (key in now.keys) {
            if (attempt { store.delete(key) }) now = now.copy(keys = now.keys - key)
        }
        save(now)
    }

    private suspend fun attempt(delete: suspend () -> Unit): Boolean = try {
        delete()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "a secret still not deleted, tried again at the next start" }
        false
    }

    private fun load(): Pending = pending ?: read().also { pending = it }

    private fun read(): Pending {
        if (!fileSystem.exists(file)) return Pending()
        return try {
            val lines = json.decodeFromString(ListSerializer(String.serializer()), fileSystem.source(file).buffered().use { it.readString() })
            Pending(
                keys = lines.filter { it.startsWith(KEY) }.map { it.removePrefix(KEY) }.toSet(),
                prefixes = lines.filter { it.startsWith(PREFIX) }.map { it.removePrefix(PREFIX) }.toSet(),
            )
        } catch (e: Exception) {
            Log.w(TAG, e) { "the list of secrets still to delete is unreadable" }
            Pending()
        }
    }

    private fun save(next: Pending) {
        pending = next
        if (next.keys.isEmpty() && next.prefixes.isEmpty()) {
            fileSystem.delete(file, mustExist = false)
            return
        }
        file.parent?.let(fileSystem::createDirectories)
        val lines = next.keys.map { KEY + it } + next.prefixes.map { PREFIX + it }
        fileSystem.sink(file).buffered().use { it.writeString(json.encodeToString(ListSerializer(String.serializer()), lines)) }
    }

    private data class Pending(val keys: Set<String> = emptySet(), val prefixes: Set<String> = emptySet())

    internal companion object {
        private const val TAG = "secrets"
        private const val KEY = "key:"
        private const val PREFIX = "prefix:"
        private val json = Json

        /** Where the secrets still to delete are listed, in the app's files directory. */
        fun file(filesDirectory: String): Path = Path(filesDirectory, "secrets-to-delete.json")
    }
}
