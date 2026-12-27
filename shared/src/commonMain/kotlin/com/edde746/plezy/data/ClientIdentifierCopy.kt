package com.edde746.plezy.data

import com.edde746.plezy.secrets.SecretStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readString
import kotlinx.io.writeString

/**
 * A copy of the client identifier on this device alone: no backup and no transfer to another device takes it along, as
 * they take the database. [DatabaseFactory.clientIdentifierCopy] says where a platform keeps it.
 */
internal interface ClientIdentifierCopy {
    /** The copy; null when none was written on this device. */
    suspend fun read(): String?

    suspend fun write(identifier: String)
}

/** The copy as the [file], in a directory backups leave out. */
internal class FileClientIdentifierCopy(private val file: Path) : ClientIdentifierCopy {
    override suspend fun read(): String? = withContext(Dispatchers.Default) {
        if (SystemFileSystem.exists(file)) SystemFileSystem.source(file).buffered().use { it.readString() } else null
    }

    override suspend fun write(identifier: String) = withContext(Dispatchers.Default) {
        SystemFileSystem.sink(file).buffered().use { it.writeString(identifier) }
    }
}

/** The copy as an entry of [secrets], where they stay on their device and outlast the app's data. */
internal class SecretClientIdentifierCopy(private val secrets: SecretStore) : ClientIdentifierCopy {
    override suspend fun read(): String? = secrets.get(KEY)?.decodeToString()

    override suspend fun write(identifier: String) = secrets.put(KEY, identifier.encodeToByteArray())

    private companion object {
        const val KEY = "client_identifier"
    }
}
