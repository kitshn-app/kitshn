package de.kitshn

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

class FavoritesViewModelTest {
    @Test
    fun favoritesBookIsUnavailableWithoutAClient() = runBlocking {
        assertEquals(-1, FavoritesViewModel().getFavoritesRecipeBookId())
    }
}
