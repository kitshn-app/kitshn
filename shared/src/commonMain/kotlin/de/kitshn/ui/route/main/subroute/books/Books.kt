@file:OptIn(ExperimentalTime::class)

package de.kitshn.ui.route.main.subroute.books

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.standardFloatingToolbarColors
import androidx.compose.material3.Icon
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import co.touchlab.kermit.Logger
import de.kitshn.TestTagRepository
import de.kitshn.api.tandoor.model.TandoorRecipeBook
import de.kitshn.api.tandoor.rememberTandoorRequestState
import de.kitshn.ui.component.alert.LoadingErrorAlertPaneWrapper
import de.kitshn.ui.dialog.recipe.RecipeLinkDialog
import de.kitshn.ui.dialog.recipe.rememberRecipeLinkDialogState
import de.kitshn.ui.dialog.recipeBook.RecipeBookCreationAndEditDialog
import de.kitshn.ui.dialog.recipeBook.rememberRecipeBookCreationDialogState
import de.kitshn.ui.dialog.recipeBook.rememberRecipeBookEditDialogState
import de.kitshn.ui.layout.KitshnListDetailPaneScaffold
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.selectionMode.rememberSelectionModeState
import de.kitshn.ui.state.ErrorLoadingSuccessState
import de.kitshn.ui.state.rememberErrorLoadingSuccessState
import de.kitshn.ui.state.rememberForeverLazyListState
import de.kitshn.ui.view.ViewParameters
import de.kitshn.ui.view.books.ViewBooksDetails
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.action_add
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RouteMainSubrouteBooks(
    p: RouteParameters
) {
    val client = p.vm.tandoorClient ?: return

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())
    val lazyListState = rememberForeverLazyListState(key = "RouteMainSubrouteBooks/lazyListState")

    var pageLoadingState by rememberErrorLoadingSuccessState()
    val selectionModeState = rememberSelectionModeState<Int>()

    val creationDialogState =
        rememberRecipeBookCreationDialogState(key = "RouteMainSubrouteBooks/creationDialogState")
    val editDialogState =
        rememberRecipeBookEditDialogState(key = "RouteMainSubrouteBooks/editDialogState")
    val recipeLinkDialogState = rememberRecipeLinkDialogState()

    val mainFetchRequestState = rememberTandoorRequestState()
    mainFetchRequestState.LoadingStateAdapter { pageLoadingState = it }

    val deleteRequestState = rememberTandoorRequestState()

    val books = remember { mutableStateListOf<TandoorRecipeBook>() }
    var favoritesBook by remember { mutableStateOf<TandoorRecipeBook?>(null) }

    var lastUpdate by remember { mutableLongStateOf(0L) }
    LaunchedEffect(lastUpdate) {
        pageLoadingState = ErrorLoadingSuccessState.LOADING

        mainFetchRequestState.wrapRequest {
            books.clear()
            books.addAll(p.vm.tandoorClient!!.recipeBook.listAll().results)

            val favoriteRecipeBookId = try {
                p.vm.favorites.getFavoritesRecipeBookId()
            } catch(e: Error) {
                Logger.e("Books.kt", e)

                -1
            }

            favoritesBook = books.firstOrNull { it.id == favoriteRecipeBookId }
            books.remove(favoritesBook)

            pageLoadingState = ErrorLoadingSuccessState.SUCCESS
        }
    }

    KitshnListDetailPaneScaffold(
        key = "RouteMainSubrouteBooks",
        topBar = {
            RouteMainSubrouteBooksTopAppBar(
                client = client,

                colors = it,
                scrollBehavior = scrollBehavior,

                favoritesRecipeBookId = p.vm.favorites.getFavoritesRecipeBookIdSync(),

                selectionModeState = selectionModeState,
                editDialogState = editDialogState,
                deleteRequestState = deleteRequestState
            ) {
                lastUpdate = Clock.System.now().toEpochMilliseconds()
            }
        },
        listContent = { pv, _, _, background, onSelect ->
            LoadingErrorAlertPaneWrapper(
                loadingState = pageLoadingState
            ) {
                RouteMainSubrouteBooksListContent(
                    books = books,
                    favoritesBook = favoritesBook,

                    pageLoadingState = pageLoadingState,
                    selectionModeState = selectionModeState,

                    scrollBehavior = scrollBehavior,
                    lazyListState = lazyListState,

                    pv = pv,
                    background = background,
                    onSelect = onSelect
                )
            }
        },
        floatingActionButton = {
            MediumFloatingActionButton(
                shape = FloatingActionButtonDefaults.shape,
                containerColor = standardFloatingToolbarColors().fabContainerColor,
                contentColor = standardFloatingToolbarColors().fabContentColor,
                elevation = FloatingActionButtonDefaults.elevation(FloatingToolbarDefaults.ContainerCollapsedElevationWithFab),
                onClick = {
                    creationDialogState.open()
                }
            ) {
                Icon(Icons.Rounded.Add, stringResource(Res.string.action_add))
            }
        }
    ) { selectId, _, _, _, _, back ->
        client.container.recipeBook[selectId.toInt()]?.let { recipeBook ->
            ViewBooksDetails(
                p = ViewParameters(p.vm, back),
                book = recipeBook,
                isFavoriteBook = p.vm.favorites.getFavoritesRecipeBookIdSync() == recipeBook.id,
                onClickKeyword = { keyword ->
                    back?.let { it() }
                    p.vm.searchKeyword(keyword.id)
                }
            ) {
                recipeLinkDialogState.open(it)
            }
        }

        // needed for screenshot automation
        if(back == null) Box(Modifier.testTag(TestTagRepository.ACTION_CLOSE_RECIPE_BOOK.name))
    }

    RecipeLinkDialog(
        p = ViewParameters(
            vm = p.vm,
            back = null
        ),
        state = recipeLinkDialogState
    )

    if(p.vm.tandoorClient != null) {
        RecipeBookCreationAndEditDialog(
            client = p.vm.tandoorClient!!,
            creationState = creationDialogState,
            editState = editDialogState
        ) { lastUpdate = Clock.System.now().toEpochMilliseconds() }
    }
}