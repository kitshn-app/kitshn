package de.kitshn.ui.dialog.recipe.import

import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource
import de.kitshn.util.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RecipeImportCommonStateDataTest {

    private fun response(imageUrl: String = "", images: List<String> = emptyList()) =
        json.decodeFromString<TandoorRecipeFromSource>(
            """{"recipe":{"steps":[],"internal":true,"source_url":"","name":"Pasta","description":"","servings_text":"",
            "working_time":0,"waiting_time":0,"image_url":"$imageUrl","keywords":[]},
            "images":[${images.joinToString(",") { "\"$it\"" }}],"duplicates":[]}"""
        )

    private fun data(response: TandoorRecipeFromSource) = RecipeImportCommonStateData().apply {
        recipeFromSource = response
        populate()
    }

    @Test
    fun firstWebImageIsPreselected() {
        val data = data(response(imageUrl = "https://img.example/main.jpg", images = listOf("https://img.example/2.jpg")))

        // toList(): SnapshotStateList has no content-based equals, and Kotlin/Native compares actual == expected
        assertEquals(listOf("https://img.example/main.jpg", "https://img.example/2.jpg"), data.availableImageUrls.toList())
        assertEquals(RecipeImportImageChoice.Url("https://img.example/main.jpg"), data.selectedImage)
    }

    @Test
    fun noImageMeansNoChoice() {
        assertNull(data(response()).selectedImage)
    }

    @Test
    fun postImageIsPreferredEvenWhenItArrivesLater() {
        // the post image downloads in the background, the AI's result may come first
        val data = data(response(images = listOf("https://img.example/2.jpg")))

        data.updatePostImage(byteArrayOf(1))

        assertEquals(RecipeImportImageChoice.Post, data.selectedImage)
    }

    @Test
    fun usersChoiceIsKept() {
        val data = data(response(images = listOf("https://img.example/2.jpg")))

        data.selectImage(RecipeImportImageChoice.Url("https://img.example/2.jpg"))
        data.updatePostImage(byteArrayOf(1))

        assertEquals(RecipeImportImageChoice.Url("https://img.example/2.jpg"), data.selectedImage)
    }

    @Test
    fun ownImageIsSelectedAndKeptNextToThePostImage() {
        val data = data(response())
        data.updatePostImage(byteArrayOf(1))

        data.addOwnImage(byteArrayOf(2))

        assertEquals(RecipeImportImageChoice.Own, data.selectedImage)
        assertEquals(1, data.postImage?.single()?.toInt())
        assertEquals(2, data.ownImage?.single()?.toInt())
    }
}
