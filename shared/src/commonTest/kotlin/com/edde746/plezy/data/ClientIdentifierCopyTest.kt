package com.edde746.plezy.data

import kotlinx.coroutines.test.runTest
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.files.SystemTemporaryDirectory
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ClientIdentifierCopyTest {
    @Test
    fun aFileCopyReadsBackWhatWasLastWrittenAndNothingBefore() = runTest {
        val file = Path(SystemTemporaryDirectory, "plezy-identifier-${Random.nextLong().toULong()}")
        try {
            val copy = FileClientIdentifierCopy(file)
            assertNull(copy.read())
            copy.write("first-identifier")
            copy.write("second")
            assertEquals("second", FileClientIdentifierCopy(file).read())
        } finally {
            SystemFileSystem.delete(file, mustExist = false)
        }
    }
}
