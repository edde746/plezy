package com.edde746.plezy.playback

import com.edde746.plezy.playback.TestFonts.MACINTOSH
import com.edde746.plezy.playback.TestFonts.US_ENGLISH
import com.edde746.plezy.playback.TestFonts.WINDOWS
import kotlin.test.Test
import kotlin.test.assertEquals

class FontFacesTest {
    @Test
    fun aFontNamesItsFamilyAndFullName() {
        assertEquals(listOf(FontFace("Inter", "Inter Medium")), FontFaces.read(TestFonts.font("Inter", "Inter Medium")))
        assertEquals(listOf(FontFace("Fira Sans", "Fira Sans Regular")), FontFaces.read(TestFonts.font("Fira Sans", openType = true)))
    }

    @Test
    fun theWindowsNameInUsEnglishIsTheOneLibassMatches() {
        val names = listOf(
            TestName(MACINTOSH, 0, 1, "Mac Family"),
            TestName(WINDOWS, 0x411, 1, "日本語"),
            TestName(WINDOWS, US_ENGLISH, 1, "Noto Sans JP"),
            TestName(WINDOWS, 0x411, 4, "日本語 Regular"),
        )
        assertEquals(listOf(FontFace("Noto Sans JP", "日本語 Regular")), FontFaces.read(TestFonts.sfnt(names)))
    }

    @Test
    fun anotherLanguageOrTheMacintoshNameServesWhenThereIsNoUsEnglishOne() {
        assertEquals("日本語", FontFaces.read(TestFonts.sfnt(listOf(TestName(WINDOWS, 0x411, 1, "日本語")))).single().family)
        assertEquals(FontFace("Old Mac", "Old Mac"), FontFaces.read(TestFonts.sfnt(listOf(TestName(MACINTOSH, 0, 1, "Old Mac")))).single())
    }

    @Test
    fun aFaceWithoutOutlinesFreeTypeDrawsOrWithColourGlyphsOrWithoutAFamilyIsLeftOut() {
        assertEquals(emptyList(), FontFaces.read(TestFonts.font("Bitmap Emoji", outlines = false, more = listOf("CBDT"))))
        assertEquals(emptyList(), FontFaces.read(TestFonts.font("Outline Emoji", more = listOf("COLR"))))
        assertEquals(emptyList(), FontFaces.read(TestFonts.font("Apple Emoji", more = listOf("sbix"))))
        assertEquals(listOf(FontFace("Plain", "Plain Regular")), FontFaces.read(TestFonts.font("Plain", more = listOf("GSUB"))))
        assertEquals(emptyList(), FontFaces.read(TestFonts.sfnt(listOf(TestName(WINDOWS, US_ENGLISH, 4, "No Family")))))
        assertEquals(emptyList(), FontFaces.read(TestFonts.sfnt(listOf(TestName(WINDOWS, US_ENGLISH, 1, "   ")))))
    }

    @Test
    fun aCollectionListsEachFace() {
        assertEquals(
            listOf(FontFace("Noto Sans CJK JP", "Noto Sans CJK JP Regular"), FontFace("Noto Sans CJK KR", "Noto Sans CJK KR Regular")),
            FontFaces.read(TestFonts.collection("Noto Sans CJK JP", "Noto Sans CJK KR")),
        )
    }

    @Test
    fun aFileThatIsntAFontOrIsCutShortHasNoFaces() {
        assertEquals(emptyList(), FontFaces.read("{\"settings\": true}".encodeToByteArray()))
        assertEquals(emptyList(), FontFaces.read(ByteArray(0)))
        val font = TestFonts.font("Inter")
        assertEquals(emptyList(), FontFaces.read(font.copyOf(font.size - 30)), "cut inside the family's name")
        assertEquals(emptyList(), FontFaces.read(font.copyOf(20)))
    }
}
