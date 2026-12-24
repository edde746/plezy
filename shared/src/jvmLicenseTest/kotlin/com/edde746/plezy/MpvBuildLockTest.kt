package com.edde746.plezy

import java.io.File
import java.security.MessageDigest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * mpv-build.lock.json's android entry pins the AAR the app ships, dev.edde746:mpv-android at the version
 * dev.edde746:mpv-engine-android depends on (`plezy.mpvArtefact.android`): the release workflow uploads that entry's
 * symbols for the APK's native libraries, which match them by build ID only when they are the same build.
 */
class MpvBuildLockTest {
    @Test
    fun theLockPinsTheShippedAndroidAar() {
        val lock = File(checkNotNull(System.getProperty("plezy.mpvLock")) { "Run through Gradle's licenseTest" })
        val aar = File(checkNotNull(System.getProperty("plezy.mpvArtefact.android")) { "Run through Gradle's licenseTest" })
        val pinned = Json.parseToJsonElement(lock.readText()).jsonObject.getValue("artifacts").jsonObject
            .getValue("android").jsonObject.getValue("aar").jsonObject.getValue("checksum").jsonPrimitive.content
        val shipped = MessageDigest.getInstance("SHA-256").digest(aar.readBytes()).joinToString("") { "%02x".format(it) }
        assertEquals(pinned, shipped, "mpv-build.lock.json's android AAR and ${aar.name}: run tools/set_native_revision.sh --only android")
    }
}
