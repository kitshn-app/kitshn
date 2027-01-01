package de.kitshn.actions.handlers

import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.installTandoor
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CanOpenRecipeTest {

    private fun client(status: HttpStatusCode) = client {
        respond("""{"detail":"No Recipe matches the given query."}""", status)
    }

    private fun client(handler: suspend MockRequestHandleScope.() -> HttpResponseData) =
        TandoorClient(TandoorCredentials("https://recipes.example.com")).apply {
            httpClient = HttpClient(MockEngine { handler() }) { installTandoor(this@apply) }
        }

    @Test
    fun recipeTheOwnAccountCanSee() = runTest {
        val recipe = """{"id":5,"name":"Pasta","keywords":[],"steps":[],"working_time":0,"waiting_time":0,""" +
                """"created_at":"","updated_at":"","internal":true,"properties":[],"food_properties":{},""" +
                """"servings":2,"servings_text":""}"""
        assertTrue(client { respond(recipe, headers = headersOf(HttpHeaders.ContentType, "application/json")) }.canOpenRecipe(5))
    }

    // a recipe in another space of the same server is a 404 for the own account (#463)
    @Test
    fun recipeOfAnotherSpaceCantBeOpened() = runTest {
        assertFalse(client(HttpStatusCode.NotFound).canOpenRecipe(5))
        assertFalse(client(HttpStatusCode.Forbidden).canOpenRecipe(5))
    }

    @Test
    fun otherErrorsAreThrown() = runTest {
        assertFailsWith<TandoorApiException> { client(HttpStatusCode.InternalServerError).canOpenRecipe(5) }
        assertFailsWith<TandoorApiException> { client { throw IOException("offline") }.canOpenRecipe(5) }
    }
}
