@file:OptIn(ExperimentalTime::class)

package de.kitshn.util

import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

class UtilsTest {

    // -- amounts

    @Test
    fun decimalToFraction() {
        assertEquals("", formatDecimalToFraction(0.0))
        assertEquals("⅛", formatDecimalToFraction(0.125))
        assertEquals("¼", formatDecimalToFraction(0.25))
        assertEquals("⅓", formatDecimalToFraction(0.333))
        assertEquals("½", formatDecimalToFraction(0.5))
        assertEquals("⅔", formatDecimalToFraction(0.666))
        assertEquals("¾", formatDecimalToFraction(0.75))
        assertEquals("⅞", formatDecimalToFraction(0.9))
    }

    @Test
    fun fractionalAmount() {
        assertEquals("½", 0.5.formatAmount())
        assertEquals("1 ½", 1.5.formatAmount())
        assertEquals("2 ¼", 2.25.formatAmount())
    }

    @Test
    fun roundToPrecision() {
        assertEquals(1.25, 1.26.roundToPrecision(0.25))
        assertEquals(10.0, 9.7.roundToPrecision(5.0))
        // non-positive precision is a no-op
        assertEquals(1.26, 1.26.roundToPrecision(0.0))
        assertEquals(1.26, 1.26.roundToPrecision(-1.0))
    }

    // -- strings

    @Test
    fun leadingZeros() {
        assertEquals("005", 5.withLeadingZeros(3))
        assertEquals("42", 42.withLeadingZeros(2))
        assertEquals("123", 123.withLeadingZeros(2))
    }

    @Test
    fun colorParsing() {
        assertEquals(0xFFFF0000.toInt(), "#ff0000".toColorInt())
        assertEquals(0x80FF0000.toInt(), "#80ff0000".toColorInt())
        assertFailsWith<IllegalArgumentException> { "#fff".toColorInt() }
        assertFailsWith<IllegalArgumentException> { "ff0000".toColorInt() }
    }

    @Test
    fun extractUrl() {
        assertEquals("https://example.com/r/1", "Look at https://example.com/r/1 please".extractUrl())
        assertEquals("http://a.b", "http://a.b".extractUrl())
        assertEquals("https://x.y", "text\nhttps://x.y".extractUrl("\n"))
        assertNull("no link here".extractUrl())
    }

    @Test
    fun scoreMatch() {
        assertEquals(1f, "salt".scoreMatch("salt"))
        assertEquals(0.75f, "salt".scoreMatch("sals"))
        assertEquals(0.5f, "ab".scoreMatch("abcd"))
    }

    // -- form comparison

    @Test
    fun stringFormEquals() {
        assertTrue(null.formEquals(""))
        assertTrue("  ".formEquals(null))
        assertTrue("a".formEquals("a"))
        assertFalse("a".formEquals("b"))
        assertFalse("a".formEquals(null))
    }

    @Test
    fun intListFormEquals() {
        assertTrue((null as List<Int>?).formEqualsInt(null))
        assertTrue(listOf(1, 2).formEqualsInt(listOf(1, 2)))
        assertFalse(listOf(1, 2).formEqualsInt(listOf(2, 1)))
        assertFalse(listOf(1).formEqualsInt(listOf(1, 2)))
        assertFalse(emptyList<Int>().formEqualsInt(null))
    }

    @Test
    fun removeIf() {
        val list = mutableListOf(1, 2, 3, 4)
        list.removeIf { it % 2 == 0 }
        assertEquals(listOf(1, 3), list)
    }

    // -- dates

    @Test
    fun legacyTandoorDate() {
        assertEquals(LocalDate(2024, 3, 5), "2024-03-05".parseTandoorDate())
    }

    @Test
    fun epochMillisToLocalDate() {
        assertEquals(LocalDate(1970, 1, 1), 0L.toLocalDate(TimeZone.UTC))
        assertEquals(LocalDate(2024, 3, 5), 1709650800000L.toLocalDate(TimeZone.UTC))
    }

    @Test
    fun roundedDateTime() {
        val clock = object : Clock {
            override fun now() = Instant.parse("2024-03-05T13:47:21.500Z")
        }
        fun rounded(precision: TimePrecision) = getRoundedDateTime(precision, clock, TimeZone.UTC)

        assertEquals(LocalDateTime(2024, 3, 5, 13, 47, 21, 500_000_000), rounded(TimePrecision.NONE))
        assertEquals(LocalDateTime(2024, 3, 5, 13, 47, 21), rounded(TimePrecision.SECONDS))
        assertEquals(LocalDateTime(2024, 3, 5, 13, 47), rounded(TimePrecision.MINUTES))
        assertEquals(LocalDateTime(2024, 3, 5, 13, 0), rounded(TimePrecision.HOURS))
        assertEquals(LocalDateTime(2024, 3, 5, 0, 0), rounded(TimePrecision.DAY))
        assertEquals(LocalDateTime(2024, 3, 1, 0, 0), rounded(TimePrecision.MONTH))
        assertEquals(LocalDateTime(2024, 1, 1, 0, 0), rounded(TimePrecision.YEAR))
    }
}
