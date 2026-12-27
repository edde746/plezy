@file:OptIn(ExperimentalForeignApi::class)

package com.edde746.plezy.net

import kotlinx.cinterop.ExperimentalForeignApi
import platform.Foundation.NSFileManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TrustedRootsFileTest {
    @Test
    fun aFileTheSystemClearedAwayIsWrittenAgain() {
        val path = trustedRootsFile()
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath(path))
        assertTrue(NSFileManager.defaultManager.removeItemAtPath(path, error = null))

        assertEquals(path, trustedRootsFile())
        assertTrue(NSFileManager.defaultManager.fileExistsAtPath(path))
    }
}
