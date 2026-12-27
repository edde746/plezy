package com.edde746.plezy.secrets

/**
 * Linux's Secret Service with its keyring locked: every read, write and delete refused while [locked]. With [hides],
 * a read finds nothing instead, as some services do, and only the certain read says it can't tell. While [gone] the
 * store answers from its file, which the service takes over once it is back ([serviceReturns]); what the file still
 * holds reads while the service is locked.
 */
internal class LockedKeyring : SecretStore {
    val memory = MemorySecretStore()
    private val file = MemorySecretStore()
    var locked = false
    var hides = false
    var gone = false
    override val lockable: Boolean get() = true

    private fun refuse() = check(!locked) { "the keyring is locked" }

    suspend fun serviceReturns() {
        gone = false
        file.entries.forEach { (key, value) -> memory.put(key, value) }
        file.entries.clear()
    }

    override suspend fun get(key: String): ByteArray? = file.get(key) ?: when {
        gone || (locked && hides) -> null
        else -> refuse().let { memory.get(key) }
    }

    override suspend fun getCertain(key: String): ByteArray? =
        file.get(key) ?: run {
            check(!gone) { "there is no service to ask" }
            refuse()
            memory.get(key)
        }

    override suspend fun put(key: String, value: ByteArray) =
        if (gone) file.put(key, value) else refuse().let { memory.put(key, value) }

    override suspend fun delete(key: String) = if (gone) file.delete(key) else refuse().let { memory.delete(key) }
    override suspend fun deleteAll(prefix: String) = if (gone) file.deleteAll(prefix) else refuse().let { memory.deleteAll(prefix) }
}
