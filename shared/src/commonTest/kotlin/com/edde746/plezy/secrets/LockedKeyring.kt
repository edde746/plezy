package com.edde746.plezy.secrets

/**
 * Linux's Secret Service with its keyring locked: every read, write and delete refused while [locked]. With [hides],
 * a read finds nothing instead, as some services do, and only the certain read says it can't tell.
 */
internal class LockedKeyring : SecretStore {
    val memory = MemorySecretStore()
    var locked = false
    var hides = false
    override val lockable: Boolean get() = true

    private fun refuse() = check(!locked) { "the keyring is locked" }

    override suspend fun get(key: String): ByteArray? = if (locked && hides) null else refuse().let { memory.get(key) }
    override suspend fun getCertain(key: String): ByteArray? = refuse().let { memory.get(key) }
    override suspend fun put(key: String, value: ByteArray) = refuse().let { memory.put(key, value) }
    override suspend fun delete(key: String) = refuse().let { memory.delete(key) }
    override suspend fun deleteAll(prefix: String) = refuse().let { memory.deleteAll(prefix) }
}
