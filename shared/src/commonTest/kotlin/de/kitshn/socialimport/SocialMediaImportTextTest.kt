package de.kitshn.socialimport

import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource
import de.kitshn.socialimport.SocialMediaFixtures.RECIPE_COMMENT
import de.kitshn.util.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SocialMediaImportTextTest {

    private fun post(
        caption: String,
        authorComments: List<String> = emptyList(),
        platform: SocialMediaPlatform? = SocialMediaPlatform.INSTAGRAM,
        author: String? = "chef"
    ) = SocialMediaPost(
        platform = platform,
        caption = caption,
        author = author,
        authorComments = authorComments
    )

    private val framing = "The recipe may be in the caption, in the author's comments, or split across both. " +
            "Ignore anything that isn't part of the recipe."

    @Test
    fun captionAndAuthorCommentsAreLabelled() {
        val text = SocialMediaImportText.build(post("Crunchy sprouts! Recipe down below 👇", listOf(RECIPE_COMMENT, "Oven: 200 °C")))

        assertEquals(
            listOf(
                "Instagram post by @chef. $framing",
                "Caption:\nCrunchy sprouts! Recipe down below 👇",
                "Comment by the author @chef:\n$RECIPE_COMMENT",
                "Comment by the author @chef:\nOven: 200 °C"
            ).joinToString("\n\n"),
            text
        )
    }

    @Test
    fun unknownPlatformAndAuthorAreLeftOut() {
        val text = SocialMediaImportText.build(post("Pasta: 500 g penne, cream, vodka", platform = null, author = null))

        assertEquals("post. $framing\n\nCaption:\nPasta: 500 g penne, cream, vodka", text)
    }

    @Test
    fun emptyCaptionHasNoCaptionSection() {
        val text = SocialMediaImportText.build(post("", listOf(RECIPE_COMMENT)))

        assertEquals("Instagram post by @chef. $framing\n\nComment by the author @chef:\n$RECIPE_COMMENT", text)
    }

    @Test
    fun littleTextIgnoresHashtagsAndCountsComments() {
        assertTrue(SocialMediaImportText.hasLittleText(post("#pasta #vegan #easyrecipe #dinner #foodie #yummy")))
        assertFalse(SocialMediaImportText.hasLittleText(post("Pasta with 500 g penne, 1 cup cream and vodka #pasta")))
        assertFalse(SocialMediaImportText.hasLittleText(post("Yum 😋 #pasta", listOf(RECIPE_COMMENT))))
    }

    @Test
    fun textIsCapped() {
        val text = SocialMediaImportText.build(post("x".repeat(20_000)))

        assertEquals(SocialMediaImportText.MAX_CHARS, text.length)
    }

    @Test
    fun recipeWithoutIngredientsIsEmpty() {
        fun response(ingredients: String) = json.decodeFromString<TandoorRecipeFromSource>(
            """
            {"recipe":{"steps":[{"instruction":"Enjoy","ingredients":[$ingredients]}],"internal":true,"source_url":"",
             "name":"Pasta","description":"","servings_text":"","working_time":0,"waiting_time":0,"image_url":"","keywords":[]},
             "images":[],"duplicates":[]}
            """.trimIndent()
        )

        assertTrue(SocialMediaImportText.isEmptyRecipe(response("")))
        assertFalse(
            SocialMediaImportText.isEmptyRecipe(
                response("""{"amount":500,"food":{"name":"penne"},"unit":{"name":"g"},"note":"","original_text":"500 g penne"}""")
            )
        )
    }
}
