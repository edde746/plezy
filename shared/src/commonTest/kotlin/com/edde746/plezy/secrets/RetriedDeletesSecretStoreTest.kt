package com.edde746.plezy.secrets

import com.edde746.plezy.seerr.SeerrAuthMethod
import com.edde746.plezy.seerr.SeerrSession
import com.edde746.plezy.seerr.SeerrSessionStore
import com.edde746.plezy.trackers.FailingSecretStore
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory

/** A store that refuses deletes for now (a locked Linux keyring): what the user removed stays gone and goes later. */
class RetriedDeletesSecretStoreTest {
    private val directory = Path(SystemTemporaryDirectory, "plezy-secret-deletes-${Random.nextLong().toULong()}")
    private val keyring = FailingSecretStore()

    @AfterTest
    fun cleanUp() {
        SystemFileSystem.delete(RetriedDeletesSecretStore.file(directory.toString()), mustExist = false)
        SystemFileSystem.delete(directory, mustExist = false)
    }

    /** The app's store as one start gets it. */
    private fun start() = RetriedDeletesSecretStore(keyring, RetriedDeletesSecretStore.file(directory.toString()))

    private val session = SeerrSession(
        baseUrl = "https://seerr.example", method = SeerrAuthMethod.LOCAL, identifier = "a@b.c", secret = "pw",
        cookie = "c", userId = 7, permissions = 0, displayName = "a", instanceLabel = "Seerr", createdAt = 0,
    )

    @Test
    fun aSessionTheKeyringWontDeleteStaysGoneAndIsDeletedAtALaterStart() = runTest {
        SeerrSessionStore(start()).save("p1", session)
        keyring.failDeletes = true
        val first = start()
        SeerrSessionStore(first).clear("p1")
        assertNull(SeerrSessionStore(first).load("p1"), "disconnected")
        assertNull(SeerrSessionStore(start()).load("p1"), "the next start doesn't sign it in again")

        keyring.failDeletes = false
        assertNull(SeerrSessionStore(start()).load("p1"))
        assertNull(keyring.memory.get("seerr_session.p1"), "deleted once the keyring lets it")
    }

    @Test
    fun aSessionKeptAgainAfterARefusedDeleteStays() = runTest {
        val store = start()
        SeerrSessionStore(store).save("p1", session)
        keyring.failDeletes = true
        SeerrSessionStore(store).clear("p1")
        SeerrSessionStore(store).save("p1", session)
        assertNotNull(SeerrSessionStore(start()).load("p1"))
    }

    @Test
    fun aResetTheKeyringRefusesKeepsEveryOldSecretFromComingBack() = runTest {
        start().put("seerr_session.p1", "old".encodeToByteArray())
        keyring.failDeletes = true
        val reset = start()
        reset.deleteAll("")
        val next = start()
        assertNull(next.get("seerr_session.p1"), "the reset's secrets read as gone")
        assertFailsWith<IllegalStateException> { next.put("tracker.index", "new".encodeToByteArray()) }

        keyring.failDeletes = false
        start().put("tracker.index", "new".encodeToByteArray())
        assertNull(keyring.memory.get("seerr_session.p1"), "deleted before anything new is kept")
        assertEquals("new", start().get("tracker.index")?.decodeToString())
    }
}
