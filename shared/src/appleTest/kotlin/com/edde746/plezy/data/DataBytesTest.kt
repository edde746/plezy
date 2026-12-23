package com.edde746.plezy.data

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class DataBytesTest {
    @Test
    fun bytesCrossToDataAndBack() {
        val bytes = ByteArray(256) { it.toByte() }
        assertEquals(256UL, dataOf(bytes).length)
        assertContentEquals(bytes, bytesOf(dataOf(bytes)))
    }

    @Test
    fun noBytesCrossAsNoData() {
        assertContentEquals(ByteArray(0), bytesOf(dataOf(ByteArray(0))))
    }
}
