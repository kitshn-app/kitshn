package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorRequestsError
import de.kitshn.api.tandoor.model.TandoorKeyword
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.api.tandoor.route.TandoorRecipeQueryParameters
import de.kitshn.ui.dialog.recipe.step.IngredientModel
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * Creates a recipe with one step and two ingredients the same way the recipe
 * creation dialog and step editor do.
 */
suspend fun TandoorClient.createTasteRecipe(
    name: String = tasteName("Taste Pancakes"),
    foodName: String = tasteName("Flour"),
): TandoorRecipe {
    val created = recipe.create()

    val flour = IngredientModel().apply { amount = 200.0; unit = "g"; food = foodName }
    val salt = IngredientModel().apply { food = tasteName("Salt"); note = "a pinch" }

    return created.partialUpdate(
        name = name,
        description = "Created by kitshn Taste",
        servings = 4,
        servings_text = "pancakes",
        steps = buildJsonArray {
            add(buildJsonObject {
                put("name", "Batter")
                put("instruction", "Mix everything and rest for 10 minutes.")
                put("time", 10)
                put("ingredients", buildJsonArray {
                    add(flour.toJsonObject(0))
                    add(salt.toJsonObject(1))
                })
                put("step_recipe", JsonNull)
                put("order", 0)
            })
        }
    ).also { it.client = this }
}

class RecipeTaste {

    @Test
    fun createEditAndDelete() = taste {
        val created = recipe.create()
        assertEquals("New recipe", created.name)

        val name = tasteName("Taste Lasagne")
        val keywordName = tasteName("dinner")
        val updated = created.partialUpdate(
            name = name,
            description = "Layered",
            servings = 6,
            servings_text = "portions",
            working_time = 30,
            waiting_time = 45,
            source_url = "https://example.com/lasagne",
            keywords = listOf(
                TandoorKeyword(id = -1, name = keywordName, description = "", created_at = "", updated_at = "")
            )
        )
        assertEquals(name, updated.name)
        assertEquals(6, updated.servings)
        assertEquals("portions", updated.servings_text)
        assertEquals(30, updated.working_time)
        assertEquals(45, updated.waiting_time)
        assertEquals("https://example.com/lasagne", updated.source_url)
        assertTrue(updated.keywords.any { it.name == keywordName }, "keyword was not created/linked")

        val fetched = recipe.retrieve(created.id)
        assertEquals(name, fetched.name)

        fetched.delete()
        val error = assertFailsWith<TandoorRequestsError> { recipe.retrieve(created.id) }
        assertEquals(HttpStatusCode.NotFound, error.response?.status)
    }

    @Test
    fun stepsAndIngredientsRoundTrip() = taste {
        val foodName = tasteName("Flour")
        val created = createTasteRecipe(foodName = foodName)

        try {
            val fetched = recipe.retrieve(created.id)
            val step = fetched.steps.single()
            assertEquals("Batter", step.name)
            assertEquals(10, step.time)
            assertTrue(step.instruction.contains("rest for 10 minutes"))

            val ingredients = step.ingredients.sortedBy { it.order }
            assertEquals(2, ingredients.size)

            val flour = ingredients[0]
            assertEquals(foodName, flour.food?.name)
            assertEquals("g", flour.unit?.name)
            assertEquals(200.0, flour.amount)

            val salt = ingredients[1]
            assertEquals("a pinch", salt.note)
            assertEquals(null, salt.unit)

            // raw step endpoint used by the step editor
            assertEquals(step.id, step.client!!.step.getRaw(step.id)["id"].toString().toInt())

            // edit step the way reordering / ingredient allocation does
            step.partialUpdate(name = "Batter (rested)", order = 0, time = 15)
            val refetched = recipe.retrieve(created.id).steps.single()
            assertEquals("Batter (rested)", refetched.name)
            assertEquals(15, refetched.time)
        } finally {
            created.delete()
        }
    }

    @Test
    fun addAndDeleteStep() = taste {
        val created = createTasteRecipe()

        try {
            // append a second step like StepCreationAndEditDialog does (re-sending existing steps)
            val stepsRaw = recipe.retrieve(created.id).stepsRaw
            val withSecond = created.partialUpdate(
                steps = buildJsonArray {
                    stepsRaw.forEach { add(it) }
                    add(buildJsonObject {
                        put("name", "Bake")
                        put("instruction", "Bake 2 minutes per side.")
                        put("time", 8)
                        put("ingredients", buildJsonArray { })
                        put("step_recipe", JsonNull)
                        put("order", JsonPrimitive(stepsRaw.size))
                    })
                }
            )
            assertEquals(listOf("Batter", "Bake"), withSecond.sortSteps().map { it.name })

            withSecond.client = this
            withSecond.steps.forEach { it.client = this }
            withSecond.deleteStep(withSecond.steps.first { it.name == "Bake" })
            assertEquals(listOf("Batter"), recipe.retrieve(created.id).steps.map { it.name })
        } finally {
            created.delete()
        }
    }

    @Test
    fun searchAndFilter() = taste {
        val name = tasteName("Taste Searchable")
        val created = createTasteRecipe(name = name)

        try {
            val byQuery = recipe.list(TandoorRecipeQueryParameters(query = name))
            assertTrue(byQuery.results.any { it.id == created.id }, "recipe not found by name")

            val foodId = assertNotNull(recipe.retrieve(created.id).steps.single().ingredients.first().food).id
            val byFood = recipe.list(TandoorRecipeQueryParameters(foods = listOf(foodId)))
            assertTrue(byFood.results.any { it.id == created.id }, "recipe not found by food filter")

            val all = mutableListOf<Int>()
            recipe.listAll(TandoorRecipeQueryParameters()) { page -> all.addAll(page.map { it.id }); false }
            assertTrue(created.id in all, "recipe missing from listAll")
        } finally {
            created.delete()
        }
    }

    @Test
    fun shareLink() = taste {
        val created = createTasteRecipe()
        try {
            val link = assertNotNull(created.retrieveShareLink())
            assertTrue(link.contains("share"), "unexpected share link: $link")
        } finally {
            created.delete()
        }
    }

    @Test
    fun cookLog() = taste {
        val created = createTasteRecipe()
        try {
            val log = cookLog.create(created, servings = 2, rating = 4, comment = "Tasty")
            assertEquals(created.id, log.recipe)
            assertEquals(4, log.rating)
            assertEquals("Tasty", log.comment)

            val logs = cookLog.list(recipeId = created.id, pageSize = 10)
            assertTrue(logs.results.any { it.id == log.id })
        } finally {
            created.delete()
        }
    }

    @Test
    fun addIngredientsToShopping() = taste {
        val foodName = tasteName("Flour")
        val created = createTasteRecipe(foodName = foodName)
        try {
            val ingredients = recipe.retrieve(created.id).steps.single().ingredients
            created.addToShopping(ingredients, servings = 8.0)

            val flourEntry = shopping.list(pageSize = 100).results.firstOrNull { it.food.name == foodName }
            assertNotNull(flourEntry, "ingredient was not added to the shopping list")
            // 200 g for 4 servings scaled to 8
            assertEquals(400.0, flourEntry.amount)
            assertEquals(created.id, flourEntry.list_recipe_data?.recipe)
        } finally {
            created.delete()
        }
    }
}
