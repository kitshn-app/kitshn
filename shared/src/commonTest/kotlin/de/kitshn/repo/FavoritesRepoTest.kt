package de.kitshn.repo

import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.api.tandoor.installTandoor
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import kotlinx.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val INSTANCE = "https://tandoor.example"
private const val TAG = KITSHN_FAVORITE_RECIPE_BOOK_DESCRIPTION_TAG

private class InMemoryBookIdStore(var url: String? = null, var id: Int? = null) : FavoritesRecipeBookIdStore {
    override fun getFavoritesRecipeBookId(instanceUrl: String) = id.takeIf { url == instanceUrl }
    override fun setFavoritesRecipeBookId(instanceUrl: String, id: Int) {
        this.url = instanceUrl
        this.id = id
    }
}

class FavoritesRepoTest {

    private val jsonHeaders = headersOf(HttpHeaders.ContentType, ContentType.Application.Json.toString())
    private val requests = mutableListOf<HttpRequestData>()

    private fun book(id: Int, description: String) = """{"id":$id,"name":"Book $id","description":"$description"}"""
    private fun page(vararg items: String) = """{"count":${items.size},"next":null,"previous":null,"results":[${items.joinToString(",")}]}"""

    /** [books] are listed by recipe-book/ and retrievable by id; anything else isn't found */
    private fun client(books: List<String>, offline: Boolean = false) =
        TandoorClient(TandoorCredentials(INSTANCE)).apply {
            httpClient = HttpClient(MockEngine { request ->
                requests.add(request)
                if(offline) throw IOException("offline")

                val path = request.url.encodedPath
                when {
                    path == "/api/recipe-book/" -> respond(page(*books.toTypedArray()), HttpStatusCode.OK, jsonHeaders)
                    path.startsWith("/api/recipe-book-entry/") -> respond(page(), HttpStatusCode.OK, jsonHeaders)
                    path.startsWith("/api/recipe-book/") -> {
                        val id = path.removePrefix("/api/recipe-book/").trimEnd('/')
                        books.firstOrNull { it.contains("\"id\":$id,") }
                            ?.let { respond(it, HttpStatusCode.OK, jsonHeaders) }
                            ?: respond("""{"detail":"Not found."}""", HttpStatusCode.NotFound, jsonHeaders)
                    }
                    else -> respond("{}", HttpStatusCode.OK, jsonHeaders)
                }
            }) { installTandoor(this@apply) }
        }

    private fun repo(client: TandoorClient, store: FavoritesRecipeBookIdStore) =
        FavoritesRepo(CoroutineScope(Dispatchers.Unconfined), store).apply {
            this.client = client
        }

    private val listedAllBooks get() = requests.any { it.url.encodedPath == "/api/recipe-book/" }

    @Test
    fun firstLookupSearchesAllBooksAndRemembersTheTaggedOne() = runTest {
        val store = InMemoryBookIdStore()
        val client = client(listOf(book(1, "Weeknight dinners"), book(7, "Favorites — $TAG")))

        assertEquals(7, repo(client, store).getFavoritesRecipeBookId())
        assertTrue(listedAllBooks)
        assertEquals(INSTANCE, store.url)
        assertEquals(7, store.id)
    }

    @Test
    fun rememberedBookIsLoadedWithoutListingAllBooks() = runTest {
        val store = InMemoryBookIdStore(INSTANCE, 7)
        val client = client(listOf(book(1, "Weeknight dinners"), book(7, "Favorites — $TAG")))

        assertEquals(7, repo(client, store).getFavoritesRecipeBookId())
        assertFalse(listedAllBooks, "remembered book must be retrieved directly")
    }

    @Test
    fun rememberedBookWithoutTagFallsBackToSearch() = runTest {
        // someone edited the description in the Tandoor web app
        val store = InMemoryBookIdStore(INSTANCE, 7)
        val client = client(listOf(book(7, "Renamed"), book(8, "Favorites — $TAG")))

        assertEquals(8, repo(client, store).getFavoritesRecipeBookId())
        assertTrue(listedAllBooks)
        assertEquals(8, store.id)
    }

    @Test
    fun deletedRememberedBookFallsBackToSearch() = runTest {
        val store = InMemoryBookIdStore(INSTANCE, 7)
        val client = client(listOf(book(8, "Favorites — $TAG")))

        assertEquals(8, repo(client, store).getFavoritesRecipeBookId())
        assertEquals(8, store.id)
    }

    @Test
    fun bookRememberedForAnotherInstanceIsIgnored() = runTest {
        val store = InMemoryBookIdStore("https://other.example", 7)
        val client = client(listOf(book(7, "Favorites — $TAG"), book(9, "Favorites — $TAG")))

        repo(client, store).getFavoritesRecipeBookId()
        assertTrue(listedAllBooks)
        assertEquals(INSTANCE, store.url)
    }

    @Test
    fun offlineKeepsTheRememberedBook() = runTest {
        val store = InMemoryBookIdStore(INSTANCE, 7)

        assertEquals(-1, repo(client(emptyList(), offline = true), store).getFavoritesRecipeBookId())
        assertEquals(7, store.id)
    }

    @Test
    fun favoritesWithoutClientDoNothingInsteadOfCrashing() = runTest {
        // used to throw java.lang.Error("COULD_NOT_FETCH_BOOKS"), which TandoorRequestState doesn't catch
        val favorites = FavoritesRepo(backgroundScope, InMemoryBookIdStore())

        favorites.addToFavorites(1)
        favorites.removeFromFavorites(1)
        favorites.toggleFavorite(1)

        assertFalse(favorites.isFavorite(1, isComposable = false))
    }
}
