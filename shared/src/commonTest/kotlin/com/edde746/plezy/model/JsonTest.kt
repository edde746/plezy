package com.edde746.plezy.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JsonTest {
    private fun p(value: String) = JsonPrimitive(value)
    private fun p(value: Number) = JsonPrimitive(value)
    private fun p(value: Boolean) = JsonPrimitive(value)
    private fun arr(vararg values: JsonElement) = JsonArray(values.toList())
    private val emptyObject = JsonObject(emptyMap())
    private fun obj(vararg pairs: Pair<String, JsonElement>) = JsonObject(pairs.toMap())

    @Test
    fun flexIntParsesIntsTruncatesDoublesAndParsesNumericStrings() {
        assertEquals(42, p(42).flexibleInt())
        assertEquals(0, p(0).flexibleInt())
        assertEquals(-7, p(-7).flexibleInt())
        assertEquals(3, p(3.9).flexibleInt())
        assertEquals(-3, p(-3.9).flexibleInt())
        assertEquals(123, p("123").flexibleInt())
        assertEquals(-45, p("-45").flexibleInt())
    }

    @Test
    fun flexIntReturnsNullForUnparseableOrUnsupported() {
        assertNull(p("abc").flexibleInt())
        assertNull(p("12abc").flexibleInt())
        assertNull(p("").flexibleInt())
        assertNull(null.flexibleInt())
        assertNull(JsonNull.flexibleInt())
        assertNull(p(true).flexibleInt())
        assertNull(arr(p(1)).flexibleInt())
        assertNull(obj("a" to p(1)).flexibleInt())
    }

    @Test
    fun flexLongKeepsValuesPastIntRange() {
        assertEquals(4_000_000_000L, p(4_000_000_000L).flexibleLong())
        assertEquals(4_000_000_000L, p("4000000000").flexibleLong())
    }

    @Test
    fun stringOrEmptyStringifiesValuesAndDefaultsNull() {
        assertEquals("value", stringOrEmpty(p("value")))
        assertEquals("42", stringOrEmpty(p(42)))
        assertEquals("true", stringOrEmpty(p(true)))
        assertEquals("", stringOrEmpty(null))
        assertEquals("", stringOrEmpty(JsonNull))
    }

    @Test
    fun flexBoolMapsBoolsOnesAndTrueStrings() {
        assertTrue(p(true).flexBool())
        assertFalse(p(false).flexBool())
        assertTrue(p(1).flexBool())
        assertFalse(p(0).flexBool())
        assertFalse(p(2).flexBool())
        assertFalse(p(-1).flexBool())
        assertTrue(p("1").flexBool())
        assertTrue(p("true").flexBool())
        assertTrue(p("TRUE").flexBool())
        assertFalse(p("0").flexBool())
        assertFalse(p("false").flexBool())
        assertFalse(p("").flexBool())
        assertFalse(null.flexBool())
        assertFalse(p(1.0).flexBool())
        assertFalse(emptyObject.flexBool())
    }

    @Test
    fun flexBoolOrNullReturnsNullForMissingAndUnsupported() {
        assertEquals(true, p(true).flexBoolOrNull())
        assertEquals(false, p(false).flexBoolOrNull())
        assertEquals(true, p(1).flexBoolOrNull())
        assertEquals(false, p(0).flexBoolOrNull())
        assertEquals(false, p(2).flexBoolOrNull())
        assertEquals(true, p("1").flexBoolOrNull())
        assertEquals(true, p("true").flexBoolOrNull())
        assertEquals(true, p("TRUE").flexBoolOrNull())
        assertEquals(false, p("0").flexBoolOrNull())
        assertEquals(false, p("false").flexBoolOrNull())
        assertEquals(false, p("FALSE").flexBoolOrNull())
        assertNull(null.flexBoolOrNull())
        assertNull(JsonNull.flexBoolOrNull())
        assertNull(p(1.0).flexBoolOrNull())
        assertNull(emptyObject.flexBoolOrNull())
    }

    @Test
    fun flexDoubleParsesNumbersAndNumericStrings() {
        assertEquals(1.5, p(1.5).flexibleDouble())
        assertEquals(2.0, p(2).flexibleDouble())
        assertEquals(0.0, p(0).flexibleDouble())
        assertEquals(3.14, p("3.14").flexibleDouble())
        assertEquals(-2.5, p("-2.5").flexibleDouble())
        assertEquals(7.0, p("7").flexibleDouble())
        assertNull(p("abc").flexibleDouble())
        assertNull(p("").flexibleDouble())
        assertNull(null.flexibleDouble())
        assertNull(p(true).flexibleDouble())
        assertNull(arr(p(1)).flexibleDouble())
    }

    @Test
    fun readStringFieldCoercesToString() {
        assertEquals("42", readStringField(obj("x" to p(42)), "x"))
        assertEquals("3.14", readStringField(obj("x" to p(3.14)), "x"))
        assertEquals("hello", readStringField(obj("x" to p("hello")), "x"))
        assertNull(readStringField(obj("x" to p(1)), "y"))
        assertNull(readStringField(obj("x" to JsonNull), "x"))
    }

    private fun parseId(json: JsonObject): String = (json["id"] as JsonPrimitive).also { require(it.isString) }.content

    @Test
    fun listParserKeepsValidSiblingsAroundMalformedEntries() {
        val parsed = parseFlexibleJsonList(arr(obj("id" to p("first")), obj("id" to p(2)), p("not-a-map"), obj("id" to p("last"))), ::parseId)
        assertEquals(listOf("first", "last"), parsed)
    }

    @Test
    fun objectParserFindsTheFirstMapAndContainsParseFailures() {
        assertEquals("value", parseFlexibleJsonObject(arr(p("not-a-map"), obj("id" to p("value"))), ::parseId))
        assertNull(parseFlexibleJsonObject(obj("id" to p(2)), ::parseId))
        assertNull(parseFlexibleJsonObject(null, ::parseId))
    }

    @Test
    fun stringListFromRawStringifiesOrFiltersAndReadsMapKeys() {
        val raw = arr(p("a"), p(2), JsonNull, buildJsonObject { put("tag", "b") })
        assertEquals(listOf("a"), stringListFromRaw(raw))
        assertEquals(listOf("a", "2", """{"tag":"b"}"""), stringListFromRaw(raw, stringify = true))
        assertEquals(listOf("a", "b"), stringListFromRaw(raw, mapKey = "tag"))
        assertNull(stringListFromRaw(p("a")))
        assertEquals(emptyList(), stringListFromRaw(arr()))
        assertNull(stringListFromRaw(arr(), nullIfEmpty = true))
    }

    @Test
    fun firstNonBlankSkipsBlanksAndTrims() {
        assertEquals("x", firstNonBlank(listOf(null, "  ", " x ", "y")))
        assertNull(firstNonBlank(listOf(null, "")))
    }
}
