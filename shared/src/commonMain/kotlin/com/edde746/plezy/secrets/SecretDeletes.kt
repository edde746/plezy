package com.edde746.plezy.secrets

import com.edde746.plezy.data.settings.DeviceSetting
import com.edde746.plezy.data.settings.DeviceSettingsRepository
import com.edde746.plezy.log.Log
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString

/**
 * Deletes of secrets no database row names, which a store that can refuse them ([SecretStore.lockable]) may leave
 * behind: the key is listed in the device's settings ([DeviceSetting.SecretsToDelete]) before the delete and taken off
 * after it, reads as gone while listed ([isListed]), and the next start deletes it again ([retry]). A delete the store
 * refuses is logged, never thrown: what the user removed is gone for the app all the same.
 *
 * A data reset whose deletes the store refused leaves no database to list them in: a secret no row names, created
 * before the reset ([resetMarker], the reset's mark), is gone for the app as well ([predatesReset]).
 */
class SecretDeletes(
    private val secrets: SecretStore,
    private val settings: DeviceSettingsRepository,
    private val resetMarker: Path? = null,
) {
    /** Whether a secret created at [epochSeconds] was there before the app's data was last reset. */
    suspend fun predatesReset(epochSeconds: Long): Boolean {
        if (!secrets.lockable || resetMarker == null) return false
        val resetAt = withContext(Dispatchers.IO) {
            if (!SystemFileSystem.exists(resetMarker)) return@withContext null
            try {
                Instant.parse(SystemFileSystem.source(resetMarker).buffered().use { it.readString() }.trim())
            } catch (e: Exception) {
                Log.w(TAG, e) { "the reset's mark doesn't read" }
                null
            }
        } ?: return false
        return epochSeconds < resetAt.epochSeconds
    }

    suspend fun delete(key: String) {
        if (secrets.lockable) settings.update(DeviceSetting.SecretsToDelete) { if (key in it) it else it + key }
        if (attempt(key) && secrets.lockable) settings.update(DeviceSetting.SecretsToDelete) { it - key }
    }

    /** Whether [key] was deleted for the app but may still be in the store. */
    suspend fun isListed(key: String): Boolean = secrets.lockable && key in settings.value(DeviceSetting.SecretsToDelete)

    /** [key] is written anew: no longer one to delete. */
    suspend fun kept(key: String) {
        if (isListed(key)) settings.update(DeviceSetting.SecretsToDelete) { it - key }
    }

    /** Deletes the listed keys again, once a start. */
    suspend fun retry() {
        if (!secrets.lockable) return
        val deleted = settings.value(DeviceSetting.SecretsToDelete).filter { attempt(it) }
        if (deleted.isNotEmpty()) settings.update(DeviceSetting.SecretsToDelete) { it - deleted.toSet() }
    }

    private suspend fun attempt(key: String): Boolean = try {
        secrets.delete(key)
        true
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w(TAG, e) { "a secret not deleted for now, tried again at the next start" }
        false
    }

    private companion object {
        const val TAG = "secrets"
    }
}
