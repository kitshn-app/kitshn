@file:OptIn(ExperimentalTime::class)

package de.kitshn.taste

import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.todayIn
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

/** Meal plans, meal types and recipe books. */
class PlanningTaste {

    private val today get() = Clock.System.todayIn(TimeZone.currentSystemDefault())

    @Test
    fun mealTypes() = taste {
        val created = mealType.create(tasteName("Taste Brunch"), order = 5, time = LocalTime(11, 0))
        try {
            assertEquals(5, created.order)
            assertTrue(created.time?.startsWith("11:00") == true, "unexpected time: ${created.time}")
            assertTrue(mealType.listAll().results.any { it.id == created.id })

            val renamed = created.partialUpdate(this, name = "Late Brunch")
            assertEquals("Late Brunch", renamed.name)
        } finally {
            created.delete(this)
        }
    }

    @Test
    fun mealPlanLifecycle() = taste {
        val type = mealType.create(tasteName("Taste Dinner"), order = 10)
        val dish = createTasteRecipe()

        try {
            val plan = mealPlan.create(
                title = "Pancake night",
                recipe = dish.toOverview(),
                servings = 2.0,
                note = "with syrup",
                from_date = today,
                to_date = today.plus(DatePeriod(days = 1)),
                meal_type = type,
            )
            assertEquals(dish.id, plan.recipe?.id)
            assertEquals(type.id, plan.meal_type.id)
            assertEquals(2.0, plan.servings)

            val inRange = mealPlan.list(from = today, to = today.plus(DatePeriod(days = 2)))
            assertTrue(inRange.results.any { it.id == plan.id }, "meal plan not in date range query")

            plan.partialUpdate(title = "Pancake brunch", servings = 3.0, note = "with berries")
            val fetched = mealPlan.retrieve(plan.id)
            assertEquals("Pancake brunch", fetched.title)
            assertEquals(3.0, fetched.servings)
            assertEquals("with berries", fetched.note)

            fetched.delete()
            assertTrue(mealPlan.list(from = today, to = today.plus(DatePeriod(days = 2))).results.none { it.id == plan.id })
        } finally {
            dish.delete()
            type.delete(this)
        }
    }

    @Test
    fun createMealPlanWithShopping() = taste {
        val type = mealType.create(tasteName("Taste Lunch"), order = 11)
        val foodName = tasteName("Flour")
        val dish = createTasteRecipe(foodName = foodName)

        try {
            // MealPlanCreationAndEditDialog (create): plan without server-side addshopping,
            // then the recipe's ingredients are added client-side and linked to the plan
            val plan = mealPlan.create(
                recipe = dish.toOverview(),
                servings = 8.0,
                from_date = today,
                meal_type = type,
                addshopping = false,
            )
            val recipe = recipe.retrieve(dish.id)
            recipe.addToShopping(
                entries = recipe.steps
                    .flatMap { it.ingredients }
                    .filter { it.food != null && !it.food.ignore_shopping },
                servings = 8.0,
                mealplan = plan
            )

            val entry = shopping.listAll().results.firstOrNull { it.food.name == foodName }
            assertNotNull(entry, "recipe ingredients were not added to the shopping list")
            assertEquals(plan.id, entry.list_recipe_data?.mealplan, "entry not linked to the meal plan")
            // 200 g for 4 servings scaled to 8
            assertEquals(400.0, entry.amount)

            plan.delete()
        } finally {
            dish.delete()
            type.delete(this)
        }
    }

    @Test
    fun editMealPlanWithAddShopping() = taste {
        val type = mealType.create(tasteName("Taste Supper"), order = 12)
        val dish = createTasteRecipe()

        try {
            val plan = mealPlan.create(
                recipe = dish.toOverview(),
                servings = 2.0,
                from_date = today,
                meal_type = type,
            )

            // MealPlanCreationAndEditDialog (edit) still sends the switch as server-side addshopping
            plan.partialUpdate(
                title = "Edited",
                recipe = dish.toOverview(),
                servings = 3.0,
                from_date = today,
                meal_type = type,
                addshopping = true,
            )
            val fetched = mealPlan.retrieve(plan.id)
            assertEquals("Edited", fetched.title)
            assertEquals(3.0, fetched.servings)

            fetched.delete()
        } finally {
            dish.delete()
            type.delete(this)
        }
    }

    @Test
    fun recipeBookListings() = taste {
        val first = createTasteRecipe()
        val second = createTasteRecipe()
        val book = recipeBook.create(name = tasteName("Taste Collection"))
        try {
            book.createEntry(first.id)
            book.createEntry(second.id)

            // book overview and book details (BooksDetails, FavoritesRepo)
            assertTrue(recipeBook.listAll().results.any { it.id == book.id })
            val entries = recipeBook.listAllEntries(bookId = book.id)
            assertEquals(setOf(first.id, second.id), entries.map { it.recipe }.toSet())
            assertEquals(setOf(first.name, second.name), entries.map { it.recipe_content.name }.toSet())
        } finally {
            book.delete()
            first.delete()
            second.delete()
        }
    }

    @Test
    fun recipeBookLifecycle() = taste {
        val dish = createTasteRecipe()
        val book = recipeBook.create(name = tasteName("Taste Favourites"), description = "best of")

        try {
            assertEquals("best of", book.description)
            assertTrue(recipeBook.list(query = book.name).results.any { it.id == book.id })

            // FavoritesRepo loads its remembered favorites book directly by id
            val retrieved = recipeBook.retrieve(book.id)
            assertEquals(book.name, retrieved.name)
            assertEquals("best of", retrieved.description)

            val entry = book.createEntry(dish.id)
            assertEquals(dish.id, entry.recipe)
            assertEquals(book.id, entry.book)

            val entries = recipeBook.listEntries(bookId = book.id)
            assertTrue(entries.results.any { it.recipe == dish.id }, "recipe missing from book")

            book.partialUpdate(name = "Renamed favourites")
            assertTrue(recipeBook.list(query = "Renamed favourites").results.any { it.id == book.id })

            entry.delete()
            assertTrue(recipeBook.listEntries(bookId = book.id).results.none { it.id == entry.id })
        } finally {
            book.delete()
            dish.delete()
        }
    }
}
