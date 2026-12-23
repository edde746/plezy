package com.edde746.plezy.presentation.theme

import kotlin.test.Test
import kotlin.test.assertEquals

class HsvTest {
    @Test
    fun aHexColourKeepsItsCode() {
        val levels = listOf("00", "01", "33", "7F", "80", "C8", "FE", "FF")
        for (r in levels) for (g in levels) for (b in levels) {
            assertEquals("#$r$g$b", Hsv.ofHex("#$r$g$b").toHex(alpha = false))
            assertEquals("#80$r$g$b", Hsv.ofHex("80$r$g$b").toHex(alpha = true))
        }
    }

    @Test
    fun anythingElseIsBlack() {
        for (hex in listOf("", "#12345", "#GG2233")) assertEquals("#FF000000", Hsv.ofHex(hex).toHex(alpha = true))
    }
}
