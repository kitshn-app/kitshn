package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorRequestsError
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Foods, units, keywords and supermarkets — the calls made by the offline
 * sync repos (FoodRepo, UnitRepo, SupermarketRepo, SupermarketCategoryRepo).
 */
class PantryTaste {

    @Test
    fun foodLifecycle() = taste {
        val name = tasteName("Taste Basil")
        val created = food.create(name)
        assertEquals(name, created.name)

        assertEquals(name, food.get(created.id).name)
        assertTrue(food.list(query = name, pageSize = 20).results.any { it.id == created.id })

        food.delete(created.id)
        val error = assertFailsWith<TandoorRequestsError> { food.get(created.id) }
        assertEquals(HttpStatusCode.NotFound, error.response?.status)
    }

    @Test
    fun foodPagingForBucketedReconcile() = taste {
        val prefix = tasteName("Taste Paging")
        val ids = (1..3).map { food.create("$prefix $it").id }

        try {
            // FoodRepo walks pages with a cursor; pages must be disjoint and `next` must be set
            val page1 = food.list(query = prefix, page = 1, pageSize = 2)
            val page2 = food.list(query = prefix, page = 2, pageSize = 2)

            assertEquals(3, page1.count)
            assertNotNull(page1.next, "first page should link to the next one")
            assertNull(page2.next, "last page should not link further")
            assertEquals(2, page1.results.size)
            assertEquals(1, page2.results.size)
            assertEquals(ids.toSet(), (page1.results + page2.results).map { it.id }.toSet())

            val all = food.listAll().results.map { it.id }
            assertTrue(all.containsAll(ids), "listAll is missing foods")
        } finally {
            ids.forEach { food.delete(it) }
        }
    }

    @Test
    fun unitLifecycle() = taste {
        val name = tasteName("tbsp")
        val created = unit.create(name)
        assertEquals(name, created.name)
        assertEquals(name, unit.retrieve(created.id).name)
        assertTrue(unit.list(query = name).results.any { it.id == created.id })
        assertTrue(unit.listAll().results.any { it.id == created.id })

        unit.delete(created.id)
        assertFailsWith<TandoorRequestsError> { unit.retrieve(created.id) }
    }

    @Test
    fun keywords() = taste {
        val name = tasteName("vegan")
        val created = keyword.create(name, "plant based")
        assertEquals(name, created.name)
        assertEquals("plant based", created.description)

        assertEquals(name, keyword.retrieve(created.id).name)
        assertTrue(keyword.list(query = name, pageSize = 20).results.any { it.id == created.id })
        assertTrue(keyword.listAll().results.any { it.id == created.id })
    }

    @Test
    fun supermarketsAndCategories() = taste {
        val market = supermarket.create(tasteName("Taste Market"))
        val category = supermarket.createCategory(tasteName("Produce"))

        try {
            assertEquals(market.name, supermarket.retrieve(market.id).name)
            assertTrue(supermarket.listAll().results.any { it.id == market.id })

            val categoryId = assertNotNull(category.id)
            assertEquals(category.name, supermarket.retrieveCategory(categoryId).name)
            assertTrue(supermarket.listAllCategories().results.any { it.id == categoryId })

            // assigning a food to a category (shopping list grouping)
            val basil = food.create(tasteName("Taste Basil"))
            try {
                val assigned = food.updateSupermarketCategory(basil, category)
                assertEquals(categoryId, assigned.supermarket_category?.id)
                assertEquals(categoryId, food.get(basil.id).supermarket_category?.id)

                val cleared = food.updateSupermarketCategory(assigned, null)
                assertNull(cleared.supermarket_category)
            } finally {
                food.delete(basil.id)
            }
        } finally {
            supermarket.delete(market.id)
            category.id?.let { supermarket.deleteCategory(it) }
        }
    }
}
