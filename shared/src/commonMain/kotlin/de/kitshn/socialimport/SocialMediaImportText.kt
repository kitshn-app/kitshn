package de.kitshn.socialimport

import de.kitshn.api.tandoor.model.recipe.TandoorRecipeFromSource

/**
 * Turns a [SocialMediaPost] into the text that Tandoor's AI import gets. The text is shown to the
 * user as-is (framing line included) and can be edited before it's sent.
 */
object SocialMediaImportText {

    /** keeps the AI request reasonably small */
    internal const val MAX_CHARS = 12_000

    /** post text that short (without hashtags) can't hold a recipe */
    internal const val MIN_RECIPE_CHARS = 40

    private val HASHTAG = Regex("#[^\\s#]+")

    fun build(post: SocialMediaPost): String {
        val source = listOfNotNull(post.platform?.label, "post", post.author?.let { "by @$it" }).joinToString(" ")

        val parts = mutableListOf(
            "$source. The recipe may be in the caption, in the author's comments, or split across both. " +
                    "Ignore anything that isn't part of the recipe."
        )

        post.caption.trim().takeIf { it.isNotEmpty() }?.let { parts += "Caption:\n$it" }

        val by = post.author?.let { " @$it" } ?: ""
        post.authorComments.forEach { parts += "Comment by the author$by:\n${it.trim()}" }

        return parts.joinToString("\n\n").take(MAX_CHARS)
    }

    /** the post itself (caption and author comments, without hashtags) has hardly any text */
    fun hasLittleText(post: SocialMediaPost): Boolean =
        (listOf(post.caption) + post.authorComments).sumOf { withoutHashtags(it).length } < MIN_RECIPE_CHARS

    /** the AI found nothing to cook: no ingredients at all, probably no recipe in the text */
    fun isEmptyRecipe(response: TandoorRecipeFromSource): Boolean =
        response.recipe?.steps.orEmpty().all { it.ingredients.isEmpty() }

    private fun withoutHashtags(text: String) = text.replace(HASHTAG, "").trim()
}
