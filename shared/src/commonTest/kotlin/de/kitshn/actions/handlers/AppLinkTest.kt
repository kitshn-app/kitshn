package de.kitshn.actions.handlers

import de.kitshn.actions.handlers.AppLink.ImportRecipe
import de.kitshn.actions.handlers.AppLink.InaccessibleInstance
import de.kitshn.actions.handlers.AppLink.Recipe
import de.kitshn.actions.handlers.AppLink.SharedRecipe
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppLinkTest {

    private val wrapper = "https://x.kitshn.app/#"
    private val own = "https://recipes.example.com"

    private fun parse(data: String, ownInstanceUrl: String? = own) =
        parseAppLink(data, ownInstanceUrl, shareWrapperUrl = wrapper)

    // -- shared recipes (another server, no account)

    @Test
    fun sharedRecipeV2() = assertEquals(
        SharedRecipe("https://friend.example.org", "5", "abc-123"),
        parse("kitshn://https://friend.example.org/recipe/5/?share=abc-123")
    )

    @Test
    fun sharedRecipeLegacy() = assertEquals(
        SharedRecipe("https://friend.example.org", "5", "abc-123"),
        parse("kitshn://https://friend.example.org/view/recipe/5/abc-123")
    )

    @Test
    fun sharedRecipeKeepsPort() {
        assertEquals(
            SharedRecipe("http://tandoor.local:8080", "5", "abc"),
            parse("kitshn://http://tandoor.local:8080/recipe/5/?share=abc")
        )
        assertEquals(
            SharedRecipe("https://myserver:8443", "7", "tok"),
            parse("kitshn://https://myserver:8443/view/recipe/7/tok")
        )
    }

    @Test
    fun sharedRecipeThroughShareWrapper() {
        // the wrapper drops the scheme's colon
        assertEquals(
            SharedRecipe("https://friend.example.org:8443", "5", "abc"),
            parse("${wrapper}https//friend.example.org:8443/recipe/5/?share=abc")
        )
        assertEquals(
            SharedRecipe("http://friend.example.org", "5", "abc"),
            parse("${wrapper}http//friend.example.org/recipe/5/?share=abc")
        )
        // no scheme at all defaults to https
        assertEquals(
            SharedRecipe("https://friend.example.org", "5", "abc"),
            parse("${wrapper}friend.example.org/recipe/5/?share=abc")
        )
    }

    @Test
    fun sharedRecipeWithoutAccount() = assertEquals(
        SharedRecipe("https://friend.example.org", "5", "abc"),
        parse("kitshn://https://friend.example.org/recipe/5/?share=abc", ownInstanceUrl = null)
    )

    // -- own server

    @Test
    fun ownRecipe() {
        assertEquals(Recipe("5"), parse("kitshn://https://recipes.example.com/recipe/5/"))
        assertEquals(Recipe("5"), parse("kitshn://https://recipes.example.com/view/recipe/5/"))
    }

    @Test
    fun ownServerShareLinkKeepsToken() {
        // the recipe may be in another space of the same server, then only the token works (#463)
        assertEquals(Recipe("5", "abc"), parse("kitshn://https://recipes.example.com/recipe/5/?share=abc"))
        assertEquals(Recipe("5", "abc"), parse("kitshn://https://recipes.example.com/view/recipe/5/abc"))
        assertEquals(Recipe("5"), parse("kitshn://https://recipes.example.com/recipe/5/?share="))
    }

    @Test
    fun ownServerComparesHostAndPort() {
        val ownWithPort = "http://tandoor.local:8080"
        assertEquals(Recipe("5"), parse("kitshn://http://tandoor.local:8080/recipe/5/", ownWithPort))
        assertEquals(Recipe("5"), parse("kitshn://http://TANDOOR.local:8080/recipe/5/", ownWithPort))

        // same host, different port: another server
        assertEquals(
            SharedRecipe("http://tandoor.local:9090", "5", "abc"),
            parse("kitshn://http://tandoor.local:9090/recipe/5/?share=abc", ownWithPort)
        )

        // explicit default port equals no port
        assertEquals(Recipe("5"), parse("kitshn://https://recipes.example.com:443/recipe/5/"))
    }

    @Test
    fun linkToOtherServerWithoutShareIsInaccessible() {
        assertEquals(InaccessibleInstance, parse("kitshn://https://friend.example.org/view/recipe/5/"))
        assertEquals(InaccessibleInstance, parse("kitshn://https://friend.example.org/books/"))
    }

    // -- import

    @Test
    fun importRecipe() {
        assertEquals(
            ImportRecipe("https://blog.example.com/pancakes"),
            parse("kitshn://import/Look at this https://blog.example.com/pancakes")
        )
        assertEquals(
            ImportRecipe("https://blog.example.com/pancakes"),
            parse("kitshn://import/Pancakes\nhttps://blog.example.com/pancakes")
        )
        assertNull(parse("kitshn://import/no link in here"))
    }

    // -- not an app link

    @Test
    fun unrelatedLinks() {
        assertNull(parse("https://recipes.example.com/recipe/5/"))
        assertNull(parse("mailto:someone@example.com"))
        assertNull(parse("kitshn://https://recipes.example.com/books/"))
    }
}
