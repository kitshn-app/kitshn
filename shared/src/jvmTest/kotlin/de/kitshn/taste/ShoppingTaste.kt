package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Shopping list entries, following the operations ShoppingRepo replays against the server. */
class ShoppingTaste {

    /** Adds an entry whose food is created on the fly by name (typing in the add dialog). */
    private suspend fun TandoorClient.addWithNewFood(amount: Double, foodName: String, unitName: String? = null) =
        knownTandoorBug(
            "adding a shopping entry that creates a new food fails with HTTP 500 (fixed in 2.5.1)",
            affected = { it < KotlinVersion(2, 5, 1) },
        ) {
            shopping.add(amount = amount, foodName = foodName, unitName = unitName)
        }

    @Test
    fun addEntryWithNewFoodAndUnit() = taste {
        val foodName = tasteName("Taste Tomatoes")
        val unitName = tasteName("can")

        // food and unit are created on the fly by name, like typing in the add dialog
        val entry = addWithNewFood(amount = 2.0, foodName = foodName, unitName = unitName)
        try {
            assertEquals(foodName, entry.food.name)
            assertEquals(unitName, entry.unit?.name)
            assertEquals(2.0, entry.amount)
            assertFalse(entry.checked)

            val listed = shopping.listAll().results.firstOrNull { it.id == entry.id }
            assertNotNull(listed, "entry missing from listAll")
            assertEquals(foodName, listed.food.name)
        } finally {
            shopping.delete(entry.id)
        }
    }

    @Test
    fun addEntryForExistingFood() = taste {
        val existing = food.create(tasteName("Taste Onion"))
        val entry = shopping.add(amount = 3.0, foodId = existing.id, foodName = existing.name)
        try {
            assertEquals(existing.id, entry.food.id)
            assertNull(entry.unit)
        } finally {
            shopping.delete(entry.id)
            food.delete(existing.id)
        }
    }

    @Test
    fun checkAndUncheckInBulk() = taste {
        val a = addWithNewFood(amount = 1.0, foodName = tasteName("Taste Milk"))
        val b = addWithNewFood(amount = 1.0, foodName = tasteName("Taste Eggs"))
        val ids = setOf(a.id, b.id)

        try {
            shopping.check(ids)
            assertTrue(shopping.listAll().results.filter { it.id in ids }.all { it._checked }, "entries not checked")

            shopping.uncheck(ids)
            assertTrue(shopping.listAll().results.filter { it.id in ids }.none { it._checked }, "entries not unchecked")
        } finally {
            shopping.delete(a.id)
            shopping.delete(b.id)
        }
    }

    @Test
    fun partialUpdateAmountAndUnit() = taste {
        val entry = addWithNewFood(amount = 1.0, foodName = tasteName("Taste Rice"), unitName = "kg")
        try {
            val changedAmount = shopping.partialUpdate(entry.id, amount = 2.5)
            assertEquals(2.5, changedAmount.amount)
            assertEquals("kg", changedAmount.unit?.name)

            val changedUnit = shopping.partialUpdate(entry.id, unitName = tasteName("bag"))
            assertTrue(changedUnit.unit!!.name.contains("bag"))

            val cleared = shopping.partialUpdate(entry.id, clearUnit = true)
            assertNull(cleared.unit)
            assertEquals(2.5, cleared.amount)
        } finally {
            shopping.delete(entry.id)
        }
    }

    @Test
    fun shopLaterAndShopNow() = taste {
        val entry = addWithNewFood(amount = 1.0, foodName = tasteName("Taste Butter"))
        try {
            // ShoppingRepo pushes delays as second-precision UTC instants
            val until = Instant.fromEpochSeconds((Clock.System.now() + 4.hours).epochSeconds)

            val delayed = shopping.partialUpdate(entry.id, delayUntil = until.toString())
            assertEquals(until, delayed.delayedUntil())
            assertTrue(delayed.isDelayed())

            // delta sync must see the change and the server must not filter delayed entries
            val listed = shopping.listAll().results.first { it.id == entry.id }
            assertEquals(until, listed.delayedUntil())

            val undelayed = shopping.partialUpdate(entry.id, clearDelay = true)
            assertNull(undelayed.delay_until)
            assertFalse(undelayed.isDelayed())
        } finally {
            shopping.delete(entry.id)
        }
    }

    @Test
    fun entryCreatedOfflineKeepsItsDelay() = taste {
        val existing = food.create(tasteName("Taste Yeast"))
        val until = Instant.fromEpochSeconds((Clock.System.now() + 4.hours).epochSeconds)
        val entry = shopping.add(
            amount = 1.0, foodId = existing.id, foodName = existing.name, delayUntil = until.toString()
        )
        try {
            assertEquals(until, entry.delayedUntil())
        } finally {
            shopping.delete(entry.id)
            food.delete(existing.id)
        }
    }

    @Test
    fun defaultDelayIsReadable() = taste {
        // used as the "shop later" duration
        assertNotNull(userPreference.fetch().defaultDelayHours)
    }

    @Test
    fun deleteRemovesEntry() = taste {
        val entry = addWithNewFood(amount = 1.0, foodName = tasteName("Taste Bread"))
        shopping.delete(entry.id)
        assertTrue(shopping.listAll().results.none { it.id == entry.id })
    }

    @Test
    fun shoppingListsAreListable() = taste {
        // ShoppingListRepo syncs these; the endpoint must exist and parse even when empty
        shopping.listAllLists()
        shopping.listLists(pageSize = 10)
    }
}
