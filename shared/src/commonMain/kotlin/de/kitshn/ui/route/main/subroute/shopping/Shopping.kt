package de.kitshn.ui.route.main.subroute.shopping

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddShoppingCart
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.RemoveShoppingCart
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarDefaults.ScreenOffset
import androidx.compose.material3.FloatingToolbarDefaults.floatingToolbarVerticalNestedScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalFloatingToolbar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import de.kitshn.TestTagRepository
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.TandoorRequestStateState
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntry
import de.kitshn.api.tandoor.rememberTandoorRequestState
import de.kitshn.handleTandoorRequestState
import de.kitshn.model.route.GroupDividerShoppingListItemModel
import de.kitshn.model.route.GroupHeaderShoppingListItemModel
import de.kitshn.model.route.GroupedFoodShoppingListItemModel
import de.kitshn.model.route.ShoppingViewModel
import de.kitshn.removeIf
import de.kitshn.ui.TandoorRequestErrorHandler
import de.kitshn.ui.component.LoadingGradientWrapper
import de.kitshn.ui.component.alert.FullSizeAlertPane
import de.kitshn.ui.component.icons.IconWithState
import de.kitshn.ui.component.loading.AnimatedContainedLoadingIndicator
import de.kitshn.ui.component.model.shopping.ShoppingListEntryListItem
import de.kitshn.ui.component.model.shopping.ShoppingListEntryListItemPlaceholder
import de.kitshn.ui.component.model.shopping.ShoppingListGroupHeaderListItem
import de.kitshn.ui.component.model.shopping.ShoppingListGroupHeaderListItemPlaceholder
import de.kitshn.ui.component.shopping.AdditionalShoppingSettingsChipRow
import de.kitshn.ui.component.shopping.AdditionalShoppingSettingsChipRowState
import de.kitshn.ui.component.shopping.rememberAdditionalShoppingSettingsChipRowState
import de.kitshn.ui.dialog.mealplan.MealPlanDetailsDialog
import de.kitshn.ui.dialog.mealplan.rememberMealPlanDetailsDialogState
import de.kitshn.ui.dialog.recipe.RecipeLinkDialog
import de.kitshn.ui.dialog.recipe.rememberRecipeLinkDialogState
import de.kitshn.ui.dialog.shopping.ShoppingListEntriesClearDialog
import de.kitshn.ui.dialog.shopping.ShoppingListEntryCreationDialog
import de.kitshn.ui.dialog.shopping.ShoppingListEntryDetailsBottomSheet
import de.kitshn.ui.dialog.shopping.rememberShoppingListEntriesClearDialogState
import de.kitshn.ui.dialog.shopping.rememberShoppingListEntryCreationDialogState
import de.kitshn.ui.dialog.shopping.rememberShoppingListEntryDetailsBottomSheetState
import de.kitshn.ui.route.RouteParameters
import de.kitshn.ui.selectionMode.component.SelectionModeTopAppBar
import de.kitshn.ui.selectionMode.rememberSelectionModeState
import de.kitshn.ui.state.ErrorLoadingSuccessState
import de.kitshn.ui.view.ViewParameters
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.action_add
import kitshn.shared.generated.resources.action_clear
import kitshn.shared.generated.resources.action_delete
import kitshn.shared.generated.resources.action_mark_as_done
import kitshn.shared.generated.resources.action_shop_later
import kitshn.shared.generated.resources.action_shop_now
import kitshn.shared.generated.resources.action_start_shopping_mode
import kitshn.shared.generated.resources.navigation_shopping
import kitshn.shared.generated.resources.shopping_list_empty
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.stringResource

private const val BULK_HAPTIC_TICK_CAP = 4

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RouteMainSubrouteShopping(
    p: RouteParameters,
    additionalShoppingSettingsChipRowState: AdditionalShoppingSettingsChipRowState =
        rememberAdditionalShoppingSettingsChipRowState(p.vm.settings),
    vm: ShoppingViewModel = viewModel {
        ShoppingViewModel(
            p = p,
            additionalShoppingSettingsChipRowState = additionalShoppingSettingsChipRowState
        )
    }
) {
    val coroutineScope = rememberCoroutineScope()
    val hapticFeedback = LocalHapticFeedback.current

    val mealPlanDetailsDialogState = rememberMealPlanDetailsDialogState()
    val recipeLinkDialogState = rememberRecipeLinkDialogState()

    val shoppingListEntriesClearDialogState = rememberShoppingListEntriesClearDialogState()
    val shoppingListEntryCreationDialogState = rememberShoppingListEntryCreationDialogState()
    val shoppingListEntryDetailsBottomSheetState =
        rememberShoppingListEntryDetailsBottomSheetState()

    val entriesClearRequestState = rememberTandoorRequestState()
    val entriesDeleteRequestState = rememberTandoorRequestState()
    val entriesCheckRequestState = rememberTandoorRequestState()
    val entriesDelayRequestState = rememberTandoorRequestState()

    val actionRequestState = rememberTandoorRequestState()

    val selectionModeState = rememberSelectionModeState<Int>()

    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior(rememberTopAppBarState())

    val ingredientsShowFractionalValues =
        p.vm.settings.getIngredientsShowFractionalValues.collectAsState(initial = true)

    val client = p.vm.tandoorClient
    val shoppingRepo = p.vm.shoppingRepo

    // update shopping list entries
    LaunchedEffect(client) {
        if(client == null) return@LaunchedEffect

        // On open: bypass the reconcile interval so changes that landed while the
        // view was closed surface immediately and queued offline txns get pushed.
        vm.interactiveSync(force = true)

        while(true) {
            delay(5000)
            vm.update()
        }
    }
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(additionalShoppingSettingsChipRowState.updateState) {
        if(firstRun) {
            firstRun = false
            return@LaunchedEffect
        }

        vm.renderItems()
    }

    // Delay skeletons so a fast load doesn't flicker them in and out.
    var showSkeletons by remember { mutableStateOf(false) }
    LaunchedEffect(vm.loaded) {
        if(vm.loaded) {
            showSkeletons = false
        } else {
            delay(200)
            showSkeletons = true
        }
    }

    val allowDoubleClickCheck by p.vm.settings.getShoppingItemDoubleClickCheck.collectAsState(true)
    fun checkEntries(entries: List<TandoorShoppingListEntry>) {
        val allChecked = entries.all { it.checked }
        coroutineScope.launch {
            actionRequestState.wrapRequest {
                shoppingRepo.toggleCheckBulk(entries.map { it.id }, checked = !allChecked)
            }
            hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }
    }

    suspend fun pulseBulkHaptic(count: Int) {
        repeat(count.coerceAtMost(BULK_HAPTIC_TICK_CAP)) {
            hapticFeedback.performHapticFeedback(HapticFeedbackType.SegmentTick)
            delay(25)
        }
    }

    fun runSelectionAction(
        requestState: TandoorRequestState,
        action: suspend (entryIds: List<Int>) -> Unit,
    ) {
        coroutineScope.launch {
            requestState.wrapRequest {
                val ids = selectionModeState.selectedItems
                    .flatMap { id -> vm.entries.filter { it.food.id == id } }
                    .map { it.id }
                action(ids)
                pulseBulkHaptic(ids.size)
                selectionModeState.disable()
            }
        }
    }

    Scaffold(
        modifier = Modifier.testTag(TestTagRepository.SCAFFOLD_SHOPPING.active(vm.loaded)),
        topBar = {
            SelectionModeTopAppBar(
                topAppBar = {
                    CenterAlignedTopAppBar(
                        title = { Text(stringResource(Res.string.navigation_shopping)) },
                        scrollBehavior = scrollBehavior
                    )
                },
                actions = {
                    // shop now only when every open selected entry is already postponed
                    val selectedOpenEntries = selectionModeState.selectedItems
                        .flatMap { id -> vm.entries.filter { it.food.id == id && !it.checked } }
                    val allDelayed = selectedOpenEntries.isNotEmpty() &&
                            selectedOpenEntries.all { it.isDelayed() }

                    IconButton(
                        onClick = {
                            runSelectionAction(entriesDelayRequestState) { ids ->
                                shoppingRepo.setDelayedBulk(ids, delayed = !allDelayed)
                            }
                        }
                    ) {
                        IconWithState(
                            imageVector = if(allDelayed) Icons.Rounded.AddShoppingCart else Icons.Rounded.Schedule,
                            contentDescription = stringResource(
                                if(allDelayed) Res.string.action_shop_now else Res.string.action_shop_later
                            ),
                            state = entriesDelayRequestState.state.toIconWithState()
                        )
                    }

                    IconButton(
                        onClick = {
                            runSelectionAction(entriesCheckRequestState) { ids ->
                                shoppingRepo.toggleCheckBulk(ids, checked = true)
                            }
                        }
                    ) {
                        IconWithState(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = stringResource(Res.string.action_mark_as_done),
                            state = entriesCheckRequestState.state.toIconWithState()
                        )
                    }

                    IconButton(
                        onClick = {
                            runSelectionAction(entriesDeleteRequestState) { ids ->
                                shoppingRepo.deleteBulk(ids)
                            }
                        }
                    ) {
                        IconWithState(
                            imageVector = Icons.Rounded.Delete,
                            contentDescription = stringResource(Res.string.action_delete),
                            state = entriesDeleteRequestState.state.toIconWithState()
                        )
                    }
                },
                state = selectionModeState
            )
        }
    ) { pv ->
        var expandedToolbar by remember { mutableStateOf(true) }

        Box(
            Modifier.padding(pv)
        ) {
            Column {
                if(client != null) AdditionalShoppingSettingsChipRow(
                    vm = vm,
                    state = additionalShoppingSettingsChipRowState,
                )

                HorizontalDivider()

                LoadingGradientWrapper(
                    loadingState = if(vm.loaded) ErrorLoadingSuccessState.SUCCESS else ErrorLoadingSuccessState.LOADING
                ) {
                    val pullState = rememberPullToRefreshState()
                    val isRefreshing by vm.isRefreshing.collectAsState()
                    PullToRefreshBox(
                        isRefreshing = isRefreshing,
                        onRefresh = { vm.interactiveSync(force = true) },
                        state = pullState,
                        indicator = {
                            PullToRefreshDefaults.LoadingIndicator(
                                state = pullState,
                                isRefreshing = isRefreshing,
                                modifier = Modifier.align(Alignment.TopCenter),
                            )
                        },
                        modifier = Modifier.fillMaxSize()
                    ) {
                        if(vm.items.isEmpty() && vm.loaded) {
                            FullSizeAlertPane(
                                imageVector = Icons.Rounded.RemoveShoppingCart,
                                contentDescription = stringResource(Res.string.shopping_list_empty),
                                text = stringResource(Res.string.shopping_list_empty)
                            )
                        } else {
                            LazyColumn(
                                Modifier
                                    .fillMaxSize()
                                    .then(
                                        if (vm.loaded) { // Prevent scrolling if content has not loaded
                                            Modifier.floatingToolbarVerticalNestedScroll(
                                                expanded = expandedToolbar,
                                                onExpand = { expandedToolbar = true },
                                                onCollapse = { expandedToolbar = false }
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                            ) {
                                if(!vm.loaded) {
                                    if(showSkeletons) {
                                        item { ShoppingListGroupHeaderListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(start = 16.dp, end = 16.dp)
                                            )
                                        }
                                        item { ShoppingListGroupHeaderListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                        item { ShoppingListEntryListItemPlaceholder() }
                                    }
                                } else {
                                    items(vm.items.size, key = { vm.items[it].key }) { index ->
                                        val itemContent: @Composable () -> Unit = {
                                            when(val item = vm.items[index]) {
                                                is GroupHeaderShoppingListItemModel -> {
                                                    ShoppingListGroupHeaderListItem(
                                                        label = { item.label }
                                                    )
                                                }

                                                is GroupedFoodShoppingListItemModel -> {
                                                    ShoppingListEntryListItem(
                                                        food = item.food,
                                                        entries = item.entries,
                                                        showFractionalValues = ingredientsShowFractionalValues.value,
                                                        selectionState = selectionModeState,
                                                        onClick = {
                                                            shoppingListEntryDetailsBottomSheetState.open(
                                                                item.entries
                                                            )
                                                        },
                                                        onClickExpand = {
                                                            shoppingListEntryDetailsBottomSheetState.open(
                                                                item.entries
                                                            )
                                                        },
                                                        onDoubleClick = {
                                                            if (allowDoubleClickCheck) {
                                                                checkEntries(item.entries)
                                                            }
                                                        }
                                                    )
                                                }

                                                is GroupDividerShoppingListItemModel -> {
                                                    HorizontalDivider(
                                                        modifier = Modifier.padding(
                                                            start = 16.dp,
                                                            end = 16.dp
                                                        )
                                                    )
                                                }
                                            }
                                        }

                                        itemContent()
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Box(
                Modifier.fillMaxWidth()
                    .offset(y = 58.dp)
                    .offset(y = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContainedLoadingIndicator(
                    visible = vm.shoppingListEntriesFetchRequest.state == TandoorRequestStateState.LOADING
                )
            }

            VerticalFloatingToolbar(
                modifier = Modifier.align(Alignment.BottomEnd)
                    .offset(x = -ScreenOffset, y = -ScreenOffset),
                expanded = expandedToolbar,
                content = {
                    IconButton(
                        onClick = {
                            p.vm.navHostController?.navigate("shopping/shoppingMode")
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.Confirm)
                        }
                    ) {
                        Icon(
                            Icons.Rounded.Storefront,
                            stringResource(Res.string.action_start_shopping_mode)
                        )
                    }

                    IconButton(
                        onClick = {
                            shoppingListEntriesClearDialogState.open()
                        }
                    ) {
                        IconWithState(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = stringResource(Res.string.action_clear),
                            state = entriesClearRequestState.state.toIconWithState()
                        )
                    }
                },
                floatingActionButton = {
                    FloatingToolbarDefaults.StandardFloatingActionButton(
                        onClick = {
                            shoppingListEntryCreationDialogState.open()
                        }
                    ) {
                        Icon(Icons.Rounded.Add, stringResource(Res.string.action_add))
                    }
                }
            )
        }
    }

    client?.let {
        ShoppingListEntriesClearDialog(
            state = shoppingListEntriesClearDialogState,
            onClear = { onlyDoneEntries ->
                coroutineScope.launch {
                    entriesClearRequestState.wrapRequest {
                        val sizeBefore = vm.entries.count {
                            if (onlyDoneEntries) it.checked else true
                        }
                        shoppingRepo.deleteAll(onlyChecked = onlyDoneEntries)
                        pulseBulkHaptic(sizeBefore)
                    }
                }
            }
        )

        MealPlanDetailsDialog(
            p = ViewParameters(
                vm = p.vm,
                back = p.onBack
            ),
            state = mealPlanDetailsDialogState,
            onUpdateList = { },
            onEdit = { }
        )

        RecipeLinkDialog(
            p = ViewParameters(
                vm = p.vm,
                back = p.onBack
            ),
            state = recipeLinkDialogState
        )

        ShoppingListEntryCreationDialog(
            state = shoppingListEntryCreationDialogState,
            shoppingLists = additionalShoppingSettingsChipRowState.shoppingLists,
            onUpdate = {}
        )

        ShoppingListEntryDetailsBottomSheet(
            client = it,
            showFractionalValues = ingredientsShowFractionalValues.value,
            state = shoppingListEntryDetailsBottomSheetState,
            isOffline = !p.vm.isOnline.collectAsState().value,
            onCheck = { entries ->
                checkEntries(entries)
            },
            onDelete = { entries ->
                coroutineScope.launch {
                    actionRequestState.wrapRequest {
                        shoppingRepo.deleteBulk(entries.map { e -> e.id })
                    }
                    hapticFeedback.handleTandoorRequestState(actionRequestState)
                }
            },
            onSetDelayed = { entries, delayed ->
                coroutineScope.launch {
                    actionRequestState.wrapRequest {
                        shoppingRepo.setDelayedBulk(entries.map { e -> e.id }, delayed)
                    }
                    hapticFeedback.handleTandoorRequestState(actionRequestState)
                }
            },
            onChangeAmount = { entry, amount ->
                coroutineScope.launch {
                    actionRequestState.wrapRequest {
                        val newEntry = shoppingRepo.updateAmount(entry.id, amount)
                            ?: return@wrapRequest

                        val idx = shoppingListEntryDetailsBottomSheetState.entries.indexOf(entry)
                        if (idx >= 0) shoppingListEntryDetailsBottomSheetState.entries[idx] = newEntry
                    }
                }
            },
            onChangeCategory = { foodLocalId, category ->
                p.vm.foodRepo.updateSupermarketCategory(foodLocalId, category)
            },
            onClickMealplan = { mealPlan -> mealPlanDetailsDialogState.open(mealPlan) },
            onClickRecipe = { recipe -> recipeLinkDialogState.open(recipe.toOverview()) },
            onUpdate = {
                coroutineScope.launch {
                    vm.renderItems()
                }
            }
        )
    }

    TandoorRequestErrorHandler(actionRequestState)
}
