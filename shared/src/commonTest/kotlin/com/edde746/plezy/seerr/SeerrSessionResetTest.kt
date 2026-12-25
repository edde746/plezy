package com.edde746.plezy.seerr

import com.edde746.plezy.data.LocalData
import com.edde746.plezy.data.inMemoryDatabase
import com.edde746.plezy.secrets.MemorySecretStore
import com.edde746.plezy.secrets.SecretDeletes
import com.edde746.plezy.secrets.SecretStore
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlinx.io.writeString

/** A data reset the locked keyring refused to clear: the Seerr session of before it never signs in again. */
class SeerrSessionResetTest {
    private val marker = Path(SystemTemporaryDirectory, "plezy-reset-mark-${Random.nextLong().toULong()}")

    @AfterTest
    fun cleanUp() = SystemFileSystem.delete(marker, mustExist = false)

    /** Linux's Secret Service: a store that can refuse deletes for a while. */
    private class Keyring : SecretStore by MemorySecretStore() {
        override val lockable: Boolean get() = true
    }

    private val session = SeerrSession(
        baseUrl = "https://seerr.example", method = SeerrAuthMethod.LOCAL, identifier = "a@b.c", secret = "pw",
        cookie = "c", userId = 7, permissions = 0, displayName = "a", instanceLabel = "Seerr", createdAt = 4_000_000_000,
    )

    @Test
    fun aSessionFromBeforeAResetIsNotReadAfterItWhateverItsClock() = runTest {
        val keyring = Keyring()
        val before = LocalData(inMemoryDatabase())
        SeerrSessionStore(keyring, SecretDeletes(keyring, before.deviceSettings, marker)).save("p1", session)
        before.close()

        // The reset leaves its mark; the keyring kept the old session.
        SystemFileSystem.sink(marker).buffered().use { it.writeString("2026-12-25T12:00:00Z") }
        val after = LocalData(inMemoryDatabase())
        val store = SeerrSessionStore(keyring, SecretDeletes(keyring, after.deviceSettings, marker))
        assertNull(store.load("p1"))

        store.save("p1", session)
        assertEquals(session, store.load("p1"), "a session of after the reset reads")
        after.close()
    }
}
