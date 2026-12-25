package com.edde746.plezy.desktop.secrets

import com.edde746.plezy.desktop.desktopLog
import com.edde746.plezy.secrets.SecretStore
import dev.edde746.desktop.secrets.LibsecretStore
import dev.edde746.desktop.secrets.LinuxSecretStore
import dev.edde746.desktop.secrets.WindowsCredentialStore
import java.nio.file.Path
import dev.edde746.desktop.secrets.SecretStore as KitSecretStore

/**
 * The [SecretStore] of the OS the app runs on (kmp-kit's desktop-platform): Windows Credential Manager or, on Linux,
 * the freedesktop Secret Service through libsecret with [SECRETS_FILE] in [directory] (the app's data folder) where the
 * session has none. Nothing native is loaded until the first call. The names the secrets are stored under are Plezy's
 * own, as earlier versions stored them.
 */
internal fun desktopSecretStore(directory: Path): SecretStore {
    val os = System.getProperty("os.name")
    val store = when {
        os.startsWith("Windows") -> WindowsCredentialStore(TARGET_PREFIX, PART_KEYWORD)
        os.startsWith("Linux") -> LinuxSecretStore(LibsecretStore(SCHEMA) { "Plezy: $it" }, directory.resolve(SECRETS_FILE), desktopLog)
        else -> throw UnsupportedOperationException("No secret store for $os: the desktop app supports Windows and Linux")
    }
    return KitSecrets(store)
}

/** kmp-kit's store as Plezy's [SecretStore]. */
private class KitSecrets(private val store: KitSecretStore) : SecretStore {
    override suspend fun get(key: String): ByteArray? = store.get(key)

    override suspend fun getCertain(key: String): ByteArray? = store.getCertain(key)

    override suspend fun put(key: String, value: ByteArray) = store.put(key, value)

    override suspend fun delete(key: String) = store.delete(key)

    override suspend fun deleteAll(prefix: String) = store.deleteAll(prefix)

    override val unprotectedFile: String? get() = store.unprotectedFile?.toString()

    override val lockable: Boolean get() = store is LinuxSecretStore
}

/** The Linux secrets' file without a Secret Service, in the app's data folder. */
internal const val SECRETS_FILE = "secrets.properties"

/** Credential Manager's target names: this prefix, then the key. */
private const val TARGET_PREFIX = "com.edde746.plezy/"

/** The attribute keyword of a secret's parts past Credential Manager's blob limit: this, then the part's number. */
private const val PART_KEYWORD = "Plezy_Part"

/** libsecret's schema name, whose attribute `key` holds the key. */
private const val SCHEMA = "com.edde746.plezy.Secret"
