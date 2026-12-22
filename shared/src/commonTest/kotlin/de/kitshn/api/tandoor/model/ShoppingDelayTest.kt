package de.kitshn.api.tandoor.model

import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntry
import de.kitshn.util.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant

class ShoppingDelayTest {

    private val now = Instant.parse("2026-12-22T12:00:00Z")

    private fun entry(delayUntil: String?) = json.decodeFromString<TandoorShoppingListEntry>(
        """
        {"id":1,"food":{"id":1,"name":"Milk"},"amount":1.0,"order":0,"checked":false,
         "created_by":{"id":1,"username":"u","display_name":"U"},
         "delay_until":${delayUntil?.let { "\"$it\"" } ?: "null"}}
        """.trimIndent()
    )

    @Test
    fun futureDelayIsDelayed() {
        assertTrue(entry("2026-12-22T16:00:00Z").isDelayed(now))
    }

    @Test
    fun expiredDelayIsNotDelayed() {
        assertFalse(entry("2026-12-22T11:59:59Z").isDelayed(now))
    }

    @Test
    fun webAppUndelaySentinelIsNotDelayed() {
        // the Tandoor web app "un-delays" by writing 1970-01-01 instead of null
        assertFalse(entry("1970-01-01T00:00:00Z").isDelayed(now))
    }

    @Test
    fun missingDelayIsNotDelayed() {
        assertFalse(entry(null).isDelayed(now))
        assertNull(entry(null).delayedUntil())
    }

    @Test
    fun serverOffsetAndMicrosecondsAreParsed() {
        val entry = entry("2026-12-22T14:30:00.123456+01:00")
        assertEquals(Instant.parse("2026-12-22T13:30:00.123456Z"), entry.delayedUntil())
        assertTrue(entry.isDelayed(now))
    }

    @Test
    fun malformedDelayIsIgnored() {
        assertFalse(entry("tomorrow").isDelayed(now))
    }

    private fun preference(defaultDelay: String) = json.decodeFromString<TandoorUserPreference>(
        """{"user":{"id":1,"username":"u","first_name":"","last_name":"","display_name":"U"},"default_delay":$defaultDelay}"""
    )

    @Test
    fun defaultDelayAcceptsNumbersAndDecimalStrings() {
        assertEquals(4.0, preference("4").defaultDelayHours)
        assertEquals(2.5, preference("\"2.5000\"").defaultDelayHours)
        assertNull(preference("null").defaultDelayHours)
    }
}
