package de.kitshn

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertFalse

class FavoritesViewModelTest {

    @Test
    fun favoritesWithoutClientDoNothingInsteadOfCrashing() = runTest {
        // used to throw java.lang.Error("COULD_NOT_FETCH_BOOKS"), which TandoorRequestState doesn't catch
        val favorites = FavoritesViewModel()

        favorites.addToFavorites(1)
        favorites.removeFromFavorites(1)
        favorites.toggleFavorite(1)

        assertFalse(favorites.isFavorite(1, isComposable = false))
    }
}
