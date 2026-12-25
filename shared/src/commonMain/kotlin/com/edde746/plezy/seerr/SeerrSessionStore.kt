package com.edde746.plezy.seerr

import com.edde746.plezy.log.Log
import com.edde746.plezy.log.LogRedaction
import com.edde746.plezy.profiles.profileUserScope
import com.edde746.plezy.secrets.SecretDeletes
import com.edde746.plezy.secrets.SecretStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** The `SecretStore` key prefix of a profile scope's Seerr session ([SeerrSessionStore]). */
internal const val SEERR_SESSION_SECRET_PREFIX = "seerr_session."

/**
 * Each profile's Seerr session, kept as its JSON ([SeerrSession.encode], password included) in the secret store under
 * `seerr_session.<scope>`, the scope being [profileUserScope]: a Plex Home user's profiles share one session.
 *
 * Every operation runs in call order across the process ([lock]), so an account store made after another was closed
 * can't read before, or write under, the closed one's pending save. The secret store's own failures propagate, but a
 * clear goes through [deletes] where there is one: a session the store refused to delete reads as none and goes at the
 * next start. A stored value that doesn't decode reads as no session.
 *
 * @param onChange called with a session's key before it is saved or cleared.
 */
class SeerrSessionStore(
    private val secrets: SecretStore,
    private val deletes: SecretDeletes? = null,
    private val onChange: suspend (key: String) -> Unit = {},
) {
    suspend fun load(profileId: String): SeerrSession? {
        lock.withLock {
            val key = key(profileUserScope(profileId))
            if (deletes?.isListed(key) == true) return null
            val bytes = secrets.get(key) ?: return null
            val session = try {
                SeerrSession.decode(bytes.decodeToString())
            } catch (e: IllegalArgumentException) {
                // SerializationException included.
                Log.w(TAG) { "stored Seerr session unreadable: ${e::class.simpleName}" }
                return null
            }
            registerSecrets(session)
            return session
        }
    }

    suspend fun save(profileId: String, session: SeerrSession) = lock.withLock {
        registerSecrets(session)
        val key = key(profileUserScope(profileId))
        onChange(key)
        secrets.put(key, session.encode().encodeToByteArray())
        deletes?.kept(key)
    }

    suspend fun clear(profileId: String) = clearScope(profileUserScope(profileId))

    /** Clears the session of the profile scope [scope] ([profileUserScope]) itself. */
    suspend fun clearScope(scope: String) = lock.withLock {
        val key = key(scope)
        onChange(key)
        delete(key)
    }

    /** Deletes the sessions an earlier start removed while the store refused to, in order with every other call. */
    suspend fun retryDeletes() = lock.withLock { deletes?.retry() }

    /** The key of [scope]'s session: under the data's generation after a reset the store refused ([SecretDeletes.generation]). */
    private suspend fun key(scope: String): String =
        deletes?.generation()?.let { "$SEERR_SESSION_SECRET_PREFIX$it.$scope" } ?: (SEERR_SESSION_SECRET_PREFIX + scope)

    private suspend fun delete(key: String) {
        if (deletes != null) deletes.delete(key) else secrets.delete(key)
    }

    private fun registerSecrets(session: SeerrSession) {
        LogRedaction.registerCustomValue(session.cookie)
        LogRedaction.registerCustomValue(session.secret)
    }

    private companion object {
        const val TAG = "seerr"

        /** Process-wide: every store instance's operations queue on it, in call order. */
        val lock = Mutex()
    }
}
