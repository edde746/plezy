package com.edde746.plezy.secrets

/**
 * The platform's secure storage: Keychain on Apple, an Android Keystore-wrapped store on Android,
 * Windows Credential Manager and libsecret on desktop. It holds the connections' and profiles' tokens and the
 * trackers' tokens, none of which may ever reach SQLite, logs or backups.
 *
 * Keys are short ASCII names chosen by the callers; values are opaque bytes of at most 4 KiB.
 * Implementations scope entries to this app and this OS user, and exclude them from device backups/migration where
 * the platform allows it, so a restored backup never carries a session to another device.
 *
 * Calls may block on platform services, so they suspend; implementations are safe to call from any thread.
 */
interface SecretStore {
    /** The value stored under [key], or null if there is none. */
    suspend fun get(key: String): ByteArray?

    /**
     * [get] for a caller that drops something when the secret is gone: null only when there is none for certain, and a
     * throw where the store can't tell for now (Linux, whose Secret Service may be locked or not running yet). Where
     * [get] already throws then, it is [get].
     */
    suspend fun getCertain(key: String): ByteArray? = get(key)

    /** Stores [value] under [key], replacing any previous value. */
    suspend fun put(key: String, value: ByteArray)

    /** Removes [key]; removing a missing key is not an error. */
    suspend fun delete(key: String)

    /**
     * Removes every key that starts with [prefix]: all of this store's keys for an empty one (the app data reset). None
     * matching is not an error.
     */
    suspend fun deleteAll(prefix: String)

    /**
     * The file this store has had to keep secrets in unencrypted, readable by every program of this OS user (Linux
     * without a Secret Service), which Settings → About names; null while they are in the platform's protected storage.
     */
    val unprotectedFile: String? get() = null

    /**
     * Whether the store can refuse a delete for a while (Linux's Secret Service with its keyring locked): a secret the
     * app can't tell from its database is then listed to be deleted later ([SecretDeletes]).
     */
    val lockable: Boolean get() = false
}
