package de.kitshn.repo

import androidx.compose.runtime.Composable
import de.kitshn.api.tandoor.TandoorClient
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.api.tandoor.model.TandoorRecipeBook
import de.kitshn.api.tandoor.model.recipe.TandoorRecipeOverview
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.internal_favorites_recipe_book_description
import kitshn.shared.generated.resources.internal_favorites_recipe_book_name
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString

const val KITSHN_FAVORITE_RECIPE_BOOK_DESCRIPTION_TAG = "#KTSHNFAV"

/** Remembers the favorites recipe book id per Tandoor instance (implemented by SettingsRepo). */
interface FavoritesRecipeBookIdStore {
    fun getFavoritesRecipeBookId(instanceUrl: String): Int?
    fun setFavoritesRecipeBookId(instanceUrl: String, id: Int)
}

/** The "favorites" recipe book kitshn keeps on the Tandoor server (tagged via its description). */
class FavoritesRepo(
    private val scope: CoroutineScope,
    private val bookIdStore: FavoritesRecipeBookIdStore
) {

    var client: TandoorClient? = null

    fun init(client: TandoorClient) {
        this.client = client
        scope.launch {
            TandoorRequestState()
                .wrapRequest { getFavoritesRecipeBook() }
        }
    }

    private suspend fun createNewFavoritesRecipeBook(): TandoorRecipeBook {
        return client!!.recipeBook.create(
            name = getString(Res.string.internal_favorites_recipe_book_name),
            description = getString(Res.string.internal_favorites_recipe_book_description) + " — " + KITSHN_FAVORITE_RECIPE_BOOK_DESCRIPTION_TAG
        )
    }

    private var _favoritesBookId: Int? = null
    private suspend fun getFavoritesRecipeBook(): TandoorRecipeBook? {
        val client = client ?: return null
        try {
            client.container.recipeBook[_favoritesBookId]?.let {
                return it
            }

            val favoritesBook = rememberedFavoritesRecipeBook(client)
                ?: findFavoritesRecipeBook(client)
                ?: createNewFavoritesRecipeBook()

            TandoorRequestState().wrapRequest { favoritesBook.listAllEntries() }
            _favoritesBookId = favoritesBook.id
            bookIdStore.setFavoritesRecipeBookId(client.credentials.instanceUrl, favoritesBook.id)

            return favoritesBook
        } catch(e: TandoorApiException) {
            return null
        }
    }

    /** The book remembered from an earlier search, if it still exists and still carries the tag. */
    private suspend fun rememberedFavoritesRecipeBook(client: TandoorClient): TandoorRecipeBook? {
        val id = bookIdStore.getFavoritesRecipeBookId(client.credentials.instanceUrl) ?: return null
        val book = try {
            client.recipeBook.retrieve(id)
        } catch(e: TandoorApiException.Http) {
            // deleted or no longer accessible
            return null
        }
        return book.takeIf { it.isFavoritesRecipeBook() }
    }

    /** Looks through all recipe books for the tagged one (needs one request per page of books). */
    private suspend fun findFavoritesRecipeBook(client: TandoorClient): TandoorRecipeBook? =
        client.recipeBook.listAll().results.firstOrNull { it.isFavoritesRecipeBook() }

    private fun TandoorRecipeBook.isFavoritesRecipeBook() =
        description.endsWith(KITSHN_FAVORITE_RECIPE_BOOK_DESCRIPTION_TAG)

    @Composable
    fun isFavorite(recipe: TandoorRecipeOverview) = isFavorite(recipeId = recipe.id)

    @Composable
    fun isFavorite(recipeId: Int): Boolean {
        return this.client?.container?.recipeBook?.get(_favoritesBookId)
            ?.entryByRecipeId?.containsKey(recipeId) ?: false
    }

    fun isFavorite(recipeId: Int, isComposable: Boolean = false): Boolean {
        return this.client?.container?.recipeBook?.get(_favoritesBookId)
            ?.entryByRecipeId?.containsKey(recipeId) ?: false
    }

    suspend fun addToFavorites(recipe: TandoorRecipeOverview) = addToFavorites(recipeId = recipe.id)
    suspend fun addToFavorites(recipeId: Int) {
        val favoritesBook = getFavoritesRecipeBook()
        favoritesBook?.createEntry(recipeId)
    }

    suspend fun removeFromFavorites(recipe: TandoorRecipeOverview) =
        removeFromFavorites(recipeId = recipe.id)

    suspend fun removeFromFavorites(recipeId: Int) {
        val favoritesBook = getFavoritesRecipeBook()
        favoritesBook?.entryByRecipeId?.get(recipeId)?.delete()
    }

    suspend fun toggleFavorite(recipe: TandoorRecipeOverview) = toggleFavorite(recipeId = recipe.id)
    suspend fun toggleFavorite(recipeId: Int) {
        if(isFavorite(recipeId = recipeId, false)) {
            removeFromFavorites(recipeId = recipeId)
        } else {
            addToFavorites(recipeId = recipeId)
        }
    }

    fun getFavoritesRecipeBookIdSync(): Int {
        return _favoritesBookId ?: -1
    }

    suspend fun getFavoritesRecipeBookId(): Int {
        return getFavoritesRecipeBook()?.id ?: -1
    }

}