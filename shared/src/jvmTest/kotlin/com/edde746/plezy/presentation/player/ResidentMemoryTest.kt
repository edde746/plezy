package com.edde746.plezy.presentation.player

import java.io.ByteArrayInputStream
import java.io.InputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The resident set as `/proc/self/status` tells it. */
class ResidentMemoryTest {
    private val groups = (1..900).joinToString(" ") { "${1_000_000 + it}" }
    private val status = "Name:\tplezy\nGroups:\t$groups \nVmHWM:\t  900000 kB\nVmRSS:\t  345678 kB\nThreads:\t80\n"

    /** Hands out at most [most] bytes at a time. */
    private class Piecemeal(text: String, private val most: Int) : InputStream() {
        private val bytes = ByteArrayInputStream(text.toByteArray())
        override fun read(): Int = bytes.read()
        override fun read(b: ByteArray, off: Int, len: Int): Int = bytes.read(b, off, minOf(len, most))
    }

    @Test
    fun `the resident set is read past a long list of groups and from short reads`() {
        assertEquals(345_678L * 1024, residentBytes(Piecemeal(status, most = Int.MAX_VALUE)))
        assertEquals(345_678L * 1024, residentBytes(Piecemeal(status, most = 7)))
    }

    @Test
    fun `a status without one has none`() {
        assertNull(residentBytes(Piecemeal("Name:\tplezy\nThreads:\t80\n", most = 7)))
    }
}
