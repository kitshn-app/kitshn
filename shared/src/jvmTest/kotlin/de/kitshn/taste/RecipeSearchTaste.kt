package de.kitshn.taste

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.model.TandoorKeyword
import de.kitshn.api.tandoor.postObject
import de.kitshn.api.tandoor.route.TandoorRecipeQueryParameters
import de.kitshn.api.tandoor.route.TandoorRecipeQueryParametersSortOrder
import de.kitshn.api.tandoor.delete
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Recipe search parameters used by search chips, home screen sections and books, plus public sharing. */
class RecipeSearchTaste {

    private suspend fun TandoorClient.ids(parameters: TandoorRecipeQueryParameters) =
        recipe.list(parameters, pageSize = 100).results.map { it.id }

    @Test
    fun keywordFilter() = taste {
        val keywordName = tasteName("brunch")
        val tagged = createTasteRecipe().partialUpdate(
            keywords = listOf(TandoorKeyword(id = -1, name = keywordName, description = "", created_at = "", updated_at = ""))
        )
        val untagged = createTasteRecipe()
        try {
            val keywordId = tagged.keywords.single { it.name == keywordName }.id
            val found = ids(TandoorRecipeQueryParameters(keywords = listOf(keywordId)))
            assertTrue(tagged.id in found, "tagged recipe missing from keyword filter")
            assertTrue(untagged.id !in found, "untagged recipe returned by keyword filter")

            val excluded = ids(TandoorRecipeQueryParameters(keywordsOrNot = listOf(keywordId)))
            assertTrue(tagged.id !in excluded && untagged.id in excluded, "keywords_or_not not applied")
        } finally {
            tagged.client = this
            tagged.delete()
            untagged.delete()
        }
    }

    @Test
    fun bookFilter() = taste {
        val inBook = createTasteRecipe()
        val notInBook = createTasteRecipe()
        val book = recipeBook.create(name = tasteName("Taste Book"))
        try {
            book.createEntry(inBook.id)
            val found = ids(TandoorRecipeQueryParameters(books = listOf(book.id)))
            assertEquals(listOf(inBook.id), found)
            assertTrue(notInBook.id !in found)
        } finally {
            book.delete()
            inBook.delete()
            notInBook.delete()
        }
    }

    @Test
    fun ratingFilter() = taste {
        val loved = createTasteRecipe()
        val meh = createTasteRecipe()
        try {
            cookLog.create(loved, servings = 2, rating = 5, comment = "")
            cookLog.create(meh, servings = 2, rating = 2, comment = "")

            val found = ids(TandoorRecipeQueryParameters(ratingGte = 4))
            assertTrue(loved.id in found, "5-star recipe missing from rating >= 4")
            assertTrue(meh.id !in found, "2-star recipe returned for rating >= 4")
            assertEquals(5.0, recipe.retrieve(loved.id).rating)
        } finally {
            loved.delete()
            meh.delete()
        }
    }

    @Test
    fun sortByName() = taste {
        val prefix = tasteName("Taste Sort")
        val b = createTasteRecipe(name = "$prefix B")
        val a = createTasteRecipe(name = "$prefix A")
        val c = createTasteRecipe(name = "$prefix C")
        try {
            suspend fun names(order: TandoorRecipeQueryParametersSortOrder) =
                recipe.list(TandoorRecipeQueryParameters(query = prefix, sortOrder = order)).results.map { it.name }
            assertEquals(listOf("$prefix A", "$prefix B", "$prefix C"), names(TandoorRecipeQueryParametersSortOrder.NAME))
            assertEquals(listOf("$prefix C", "$prefix B", "$prefix A"), names(TandoorRecipeQueryParametersSortOrder.NEGATIVE_NAME))

            // every sort order kitshn offers must be accepted by the server
            val (byFrequency, others) = TandoorRecipeQueryParametersSortOrder.entries
                .partition { it.id.endsWith("favorite") }
            others.forEach {
                recipe.list(TandoorRecipeQueryParameters(query = prefix, sortOrder = it))
            }
            knownTandoorBug(
                "sorting by cooking frequency fails with 'Invalid sort key: favorite' (HTTP 500)",
                affected = { it.major == 2 && it.minor == 6 },
            ) {
                byFrequency.forEach {
                    recipe.list(TandoorRecipeQueryParameters(query = prefix, sortOrder = it))
                }
            }
        } finally {
            listOf(a, b, c).forEach { it.delete() }
        }
    }

    @Test
    fun customFilter() = taste {
        // saved searches are created in Tandoor's web UI; kitshn applies them via `filter=`
        // (recipe books backed by a filter use the same call in listFilterEntries)
        val name = tasteName("Taste Filtered")
        val match = createTasteRecipe(name = name)
        // no shared word with `name`: Tandoor's default trigram search on names would
        // otherwise match "Taste Pancakes …" now and then
        val other = createTasteRecipe(name = tasteName("Waffles"))
        val filterId = postObject("/custom-filter/", buildJsonObject {
            put("name", tasteName("Taste filter"))
            put("search", """{"query": "$name"}""")
            put("created_by", user.get()!!.id)
        })["id"]!!.jsonPrimitive.int
        try {
            val found = ids(TandoorRecipeQueryParameters(filter = filterId))
            assertEquals(listOf(match.id), found)
        } finally {
            delete("/custom-filter/$filterId/")
            match.delete()
            other.delete()
        }
    }

    @Test
    fun publicShareLink() = taste {
        val created = createTasteRecipe()
        try {
            val link = assertNotNull(created.retrieveShareLink())

            // AppLinkHandler (v2 links): /recipe/{id}/?share={token}
            val match = Regex("""/recipe/(\d+)/?\?share=([\w-]+)""").find(link)
            assertNotNull(match, "share link has a format the app link handler doesn't understand: $link")
            val (recipeId, token) = match.destructured
            assertEquals(created.id, recipeId.toInt())

            // opened without an account, like uiState.shareClient
            val anonymous = TandoorClient(TandoorCredentials(instanceUrl = TasteTandoor.url))
            val shared = anonymous.recipe.retrieve(id = created.id, share = token)
            assertEquals(created.name, shared.name)
            assertEquals(1, shared.steps.size)
        } finally {
            created.delete()
        }
    }
}
