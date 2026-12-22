package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.ui.dialog.recipe.step.IngredientModel
import de.kitshn.util.copy
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Editing paths of the recipe editor: existing steps, ingredient allocation, combining steps, images. */
class RecipeEditingTaste {

    /** Appends a step the way StepCreationAndEditDialog does (re-sending the existing steps). */
    private suspend fun TandoorClient.addStep(
        recipe: TandoorRecipe,
        name: String,
        ingredients: List<IngredientModel> = emptyList(),
    ): TandoorRecipe {
        val stepsRaw = this.recipe.retrieve(recipe.id).stepsRaw
        return recipe.partialUpdate(
            steps = buildJsonArray {
                stepsRaw.forEach { add(it) }
                add(buildJsonObject {
                    put("name", name)
                    put("instruction", "$name instructions")
                    put("time", 5)
                    put("ingredients", buildJsonArray {
                        ingredients.forEachIndexed { i, it -> add(it.toJsonObject(i)) }
                    })
                    put("step_recipe", JsonNull)
                    put("order", JsonPrimitive(stepsRaw.size))
                })
            }
        )
    }

    @Test
    fun editExistingStep() = taste {
        val created = createTasteRecipe()
        try {
            val step = recipe.retrieve(created.id).steps.single()

            // same flow as the step editor's save button for an existing step
            val ingredients = step.ingredients.sortedBy { it.order }.map { IngredientModel(it) }
            ingredients[0].amount = 250.0
            ingredients[1].note = "a generous pinch"
            val added = IngredientModel().apply { amount = 2.0; food = tasteName("Egg") }

            val rawStep = this.step.getRaw(step.id)
            val updated = step.updateRaw(
                buildJsonObject {
                    copy(rawStep)
                    put("name", JsonPrimitive("Batter v2"))
                    put("instruction", JsonPrimitive("Whisk well."))
                    put("time", JsonPrimitive(12))
                    put("ingredients", buildJsonArray {
                        (ingredients + added).forEachIndexed { i, it -> add(it.toJsonObject(i)) }
                    })
                    put("step_recipe", JsonPrimitive(step.step_recipe))
                }
            )
            assertEquals("Batter v2", updated.name)

            val refetched = recipe.retrieve(created.id).steps.single()
            assertEquals("Whisk well.", refetched.instruction)
            assertEquals(12, refetched.time)

            val result = refetched.ingredients.sortedBy { it.order }
            assertEquals(3, result.size, "ingredient was not added")
            assertEquals(250.0, result[0].amount)
            assertEquals("a generous pinch", result[1].note)
            assertEquals(added.food, result[2].food?.name)
            // existing ingredients are updated in place, not recreated
            assertEquals(step.ingredients.map { it.id }.toSet(), result.take(2).map { it.id }.toSet())
        } finally {
            created.delete()
        }
    }

    @Test
    fun allocateIngredientToAnotherStep() = taste {
        val created = createTasteRecipe()
        try {
            val withSecond = addStep(created, "Fry")
            val (batter, fry) = withSecond.sortSteps()
            batter.client = this
            fry.client = this
            val salt = batter.ingredients.first { it.note == "a pinch" }

            // RecipeIngredientAllocationDialog: send the moved ingredient without its id,
            // with a new order, as the step's full ingredient list
            fun allocationPayload(raw: List<JsonObject>) = buildJsonArray {
                raw.forEachIndexed { index, ingredient ->
                    val mutable = ingredient.toMutableMap()
                    mutable.remove("id")
                    mutable.remove("used_in_recipes")
                    mutable["order"] = JsonPrimitive(index)
                    add(JsonObject(mutable))
                }
            }

            val keepInBatter = batter.ingredients.filter { it.id != salt.id }
                .map { batter.getRawIngredientById(it.id)!! }
            val moveToFry = listOf(batter.getRawIngredientById(salt.id)!!)

            batter.partialUpdate(ingredientsRaw = allocationPayload(keepInBatter))
            fry.partialUpdate(ingredientsRaw = allocationPayload(moveToFry))

            val (newBatter, newFry) = recipe.retrieve(created.id).sortSteps()
            assertEquals(1, newBatter.ingredients.size)
            assertEquals(listOf("a pinch"), newFry.ingredients.map { it.note })
            assertEquals(salt.food?.name, newFry.ingredients.single().food?.name)
        } finally {
            created.delete()
        }
    }

    @Test
    fun combineSteps() = taste {
        val created = createTasteRecipe()
        try {
            val egg = IngredientModel().apply { amount = 2.0; food = tasteName("Egg") }
            val withSecond = addStep(created, "Fry", listOf(egg))
            withSecond.client = this
            withSecond.steps.forEach { it.client = this }

            withSecond.combineSteps(withSecond.sortSteps())

            val combined = recipe.retrieve(created.id).steps.single()
            assertEquals("Batter + Fry", combined.name)
            assertEquals(15, combined.time)
            assertEquals(3, combined.ingredients.size, "ingredients were not merged")
            assertTrue(combined.ingredients.any { it.food?.name == egg.food })
        } finally {
            created.delete()
        }
    }

    @Test
    fun uploadAndLoadImage() = taste {
        val created = createTasteRecipe()
        try {
            created.uploadImage(tinyPng())

            val image = assertNotNull(recipe.retrieve(created.id).image, "recipe has no image after upload")

            // loaded with the same auth headers TandoorMedia gives Coil
            val url = if(image.startsWith("/")) "${credentials.instanceUrl}$image" else image
            val response = httpClient.get(url) { header(HttpHeaders.Cookie, credentials.cookie) }
            assertEquals(HttpStatusCode.OK, response.status, "image not downloadable: $url")
            assertEquals("image", response.contentType()?.contentType)
        } finally {
            created.delete()
        }
    }

    private fun tinyPng(): ByteArray {
        val image = BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB)
        for(x in 0 until 8) for(y in 0 until 8) image.setRGB(x, y, 0xE0A040)
        return ByteArrayOutputStream().also { ImageIO.write(image, "png", it) }.toByteArray()
    }
}
