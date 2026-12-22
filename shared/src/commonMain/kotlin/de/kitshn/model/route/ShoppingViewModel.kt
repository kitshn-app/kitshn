package de.kitshn.model.route

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import de.kitshn.api.tandoor.TandoorRequestState
import de.kitshn.api.tandoor.model.TandoorMealPlan
import de.kitshn.api.tandoor.model.recipe.TandoorRecipe
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntry
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingListEntryFood
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarketCategory
import de.kitshn.ui.component.shopping.AdditionalShoppingSettingsChipRowState
import de.kitshn.ui.component.shopping.chips.GroupingOptions
import de.kitshn.ui.route.RouteParameters
import de.kitshn.util.json
import de.kitshn.util.removeIf
import de.kitshn.util.withLeadingZeros
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_ungrouped
import kitshn.shared.generated.resources.shopping_list_items_done
import kitshn.shared.generated.resources.shopping_list_items_later
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.getString
import kotlin.time.Clock
import kotlin.time.Instant

private const val LATER_GROUP_ID = Int.MAX_VALUE - 1

open class ShoppingListItemModel(
    val key: String
)

class GroupHeaderShoppingListItemModel(
    val id: Int,
    val label: String
) : ShoppingListItemModel(
    "group-$id"
)

class GroupedFoodShoppingListItemModel(
    val groupId: Int,
    val food: TandoorShoppingListEntryFood,
    val entries: List<TandoorShoppingListEntry>
) : ShoppingListItemModel(
    "group-$groupId-food${food.id}"
)

class GroupDividerShoppingListItemModel(
    groupId: Int
) : ShoppingListItemModel(
    "group-$groupId-divider"
)

class ShoppingViewModel(
    val p: RouteParameters,
    val additionalShoppingSettingsChipRowState: AdditionalShoppingSettingsChipRowState,
    val moveDoneToBottom: Boolean = false,
    /** leave out "shop later" entries entirely instead of listing them in a trailing "Later" group */
    val hideDelayed: Boolean = false
) : ViewModel() {

    val client = p.vm.tandoorClient
    val repo = p.vm.shoppingRepo
    private val foodRepo = p.vm.foodRepo

    val entries = mutableStateListOf<TandoorShoppingListEntry>()

    val items = mutableStateListOf<ShoppingListItemModel>()
    val shoppingListEntriesFetchRequest = TandoorRequestState()

    var loaded by mutableStateOf(false)
    val isRefreshing = repo.isSyncing

    /** single-entry actions from the list and the details sheet */
    val actionRequest = TandoorRequestState()
    val selectionCheckRequest = TandoorRequestState()
    val selectionDeleteRequest = TandoorRequestState()
    val selectionDelayRequest = TandoorRequestState()
    val clearRequest = TandoorRequestState()
    /** loading the meal plan / recipe an entry was added from */
    val entrySourceRequest = TandoorRequestState()
    val categoryChangeRequest = TandoorRequestState()

    init {
        viewModelScope.launch {
            repo.observe().collectLatest { newEntries ->
                entries.clear()
                entries.addAll(newEntries)

                entries.forEach {
                    it.client = p.vm.tandoorClient
                }

                renderItems()
                loaded = true
            }
        }
    }

    fun interactiveSync(force: Boolean = false) {
        viewModelScope.launch {
            if (force) {
                repo.reconcileInteractive()
            } else {
                repo.sync()
            }
        }
    }

    suspend fun update() {
        while(client == null) {
            delay(50)
        }

        if(!p.vm.isOnline.value) return

        // don't update when app is in background
        if(!p.vm.uiState.isInForeground) return

        if (entries.isEmpty()){
            shoppingListEntriesFetchRequest.wrapRequest {
                repo.sync()
            }
        } else {
            repo.sync()
        }
    }

    private var delayExpiryJob: Job? = null

    // -- actions; they run in viewModelScope (outlive the screen) and return the Job so the UI
    // can wait for it, e.g. for haptic feedback

    /** checks the entries, or unchecks them if all of them are checked already */
    fun toggleChecked(
        entries: List<TandoorShoppingListEntry>,
        request: TandoorRequestState = actionRequest
    ): Job {
        val checked = !entries.all { it.checked }
        return launchAction(request) { repo.toggleCheckBulk(entries.map { it.id }, checked) }
    }

    fun setChecked(entryIds: List<Int>, checked: Boolean, request: TandoorRequestState = actionRequest) =
        launchAction(request) { repo.toggleCheckBulk(entryIds, checked) }

    fun delete(entryIds: List<Int>, request: TandoorRequestState = actionRequest) =
        launchAction(request) { repo.deleteBulk(entryIds) }

    fun setDelayed(entryIds: List<Int>, delayed: Boolean, request: TandoorRequestState = actionRequest) =
        launchAction(request) { repo.setDelayedBulk(entryIds, delayed) }

    fun clear(onlyChecked: Boolean) =
        launchAction(clearRequest) { repo.deleteAll(onlyChecked) }

    fun updateAmount(
        entry: TandoorShoppingListEntry,
        amount: Double?,
        onUpdated: (TandoorShoppingListEntry) -> Unit
    ) = launchAction(actionRequest) {
        repo.updateAmount(entry.id, amount)?.let(onUpdated)
    }

    fun changeCategory(foodLocalId: Int, category: TandoorSupermarketCategory?) =
        launchAction(categoryChangeRequest) {
            foodRepo.updateSupermarketCategory(foodLocalId, category)
            renderItems()
        }

    /** loads the meal plan or recipe the entry was added from */
    fun openEntrySource(
        entry: TandoorShoppingListEntry,
        onMealPlan: (TandoorMealPlan) -> Unit,
        onRecipe: (TandoorRecipe) -> Unit
    ) = launchAction(entrySourceRequest) {
        val client = client ?: return@launchAction
        val source = entry.list_recipe_data ?: return@launchAction

        when {
            source.mealplan != null -> onMealPlan(client.mealPlan.retrieve(id = source.mealplan))
            source.recipe != null -> onRecipe(client.recipe.retrieve(id = source.recipe))
        }
    }

    /** entries belonging to the given foods (selection mode selects foods, not entries) */
    fun entryIdsOfFoods(foodIds: Collection<Int>): List<Int> =
        entries.filter { it.food.id in foodIds }.map { it.id }

    /** `true` if every open entry of the given foods is postponed ("shop now" instead of "shop later") */
    fun allOpenDelayed(foodIds: Collection<Int>): Boolean {
        val open = entries.filter { it.food.id in foodIds && !it.checked }
        return open.isNotEmpty() && open.all { it.isDelayed() }
    }

    private fun launchAction(request: TandoorRequestState, block: suspend () -> Unit): Job =
        viewModelScope.launch { request.wrapRequest { block() } }

    suspend fun renderItems() {
        items.clear()
        if(entries.isEmpty()) return

        val now = Clock.System.now()
        scheduleDelayExpiryRender(now)

        val supermarketCategoryIdToOrder =
            additionalShoppingSettingsChipRowState.supermarket?.category_to_supermarket?.associate {
                Pair(it.category.id, it.order)
            }

        val maxOrderInt = supermarketCategoryIdToOrder?.entries?.maxOfOrNull { it.value } ?: 0
        val maxOrderIntDigitCount = maxOrderInt.toString().length

        val entries = this.entries.filterNot { it._destroyed }
            .toMutableList()

        val shoppingListIds = additionalShoppingSettingsChipRowState.shoppingLists.map { it.id }
        if(shoppingListIds.isNotEmpty()) entries.removeIf {
            it.shopping_lists.none { list -> shoppingListIds.contains(list.id) }
        }

        // filter out unavailable categories for supermarket
        if(supermarketCategoryIdToOrder != null) entries.removeIf {
            if(it.food.supermarket_category == null) {
                false
            } else {
                !supermarketCategoryIdToOrder.containsKey(it.food.supermarket_category?.id)
            }
        }

        // checked entries stay where they are, only open "shop later" entries move aside
        val laterEntries = entries.filter { !it.checked && it.isDelayed(now) }
        entries.removeAll(laterEntries)

        // group by selected variable
        when(additionalShoppingSettingsChipRowState.grouping) {
            GroupingOptions.NONE -> {
                if(moveDoneToBottom) {
                    combineEntriesByFood(
                        groupId = 0,
                        entries = entries.filter { !it.checked }
                    )

                    if(entries.firstOrNull { it.checked } == null) return

                    items.add(
                        GroupHeaderShoppingListItemModel(
                            id = Int.MAX_VALUE,
                            label = getString(Res.string.shopping_list_items_done)
                        )
                    )

                    combineEntriesByFood(
                        groupId = Int.MAX_VALUE,
                        entries = entries.filter { it.checked }
                    )
                } else {
                    combineEntriesByFood(
                        groupId = 0,
                        entries = entries
                    )
                }
            }

            GroupingOptions.BY_CATEGORY -> {
                val groupIdMap = mutableStateMapOf<Int, TandoorSupermarketCategory>()
                entries
                    .onEach {
                        it.food.supermarket_category?.let { category ->
                            groupIdMap[category.id ?: -1] = category
                        }
                    }
                    .sortedBy {
                        if(moveDoneToBottom && it.checked) {
                            "\uffff\uFFFF\uFFFF" // last character in lexicographic order
                        } else if(it.food.supermarket_category == null) {
                            "!!!" // first character in lexicographic order
                        } else if(supermarketCategoryIdToOrder != null) {
                            supermarketCategoryIdToOrder[it.food.supermarket_category!!.id]
                                ?.withLeadingZeros(length = maxOrderIntDigitCount)
                        } else {
                            it.food.supermarket_category!!.name
                        }
                    }
                    .groupBy {
                        if(moveDoneToBottom && it.checked) {
                            Int.MAX_VALUE
                        } else {
                            it.food.supermarket_category?.id ?: -1
                        }
                    }
                    .forEach {
                        if(it.key == Int.MAX_VALUE) {
                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = getString(Res.string.shopping_list_items_done)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        } else {
                            val category = groupIdMap[it.key]

                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = category?.name ?: getString(Res.string.common_ungrouped)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        }
                    }
            }

            GroupingOptions.BY_RECIPE -> {
                val groupIdMap = mutableStateMapOf<Int, String>()
                entries
                    .onEach {
                        it.list_recipe_data?.let { data ->
                            if (data.recipe == null || data.recipe_data == null) return@let
                            groupIdMap[data.recipe] = data.recipe_data.name
                        }
                    }
                    .sortedBy {
                        if(moveDoneToBottom && it.checked) {
                            "\uffff\uFFFF\uFFFF" // last character in lexicographic order
                        } else {
                            it.list_recipe_data?.recipe_data?.name ?: "0"
                        }
                    }
                    .groupBy {
                        if(moveDoneToBottom && it.checked) {
                            Int.MAX_VALUE
                        } else {
                            it.list_recipe_data?.recipe ?: -1
                        }
                    }
                    .forEach {
                        if(it.key == Int.MAX_VALUE) {
                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = getString(Res.string.shopping_list_items_done)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        } else {
                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = groupIdMap[it.key]
                                        ?: getString(Res.string.common_ungrouped)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        }
                    }
            }

            GroupingOptions.BY_CREATOR -> {
                val groupIdMap = mutableStateMapOf<Int, String>()
                entries
                    .onEach {
                        it.created_by.let { createdBy ->
                            groupIdMap[createdBy.id] = createdBy.display_name
                        }
                    }
                    .sortedBy {
                        if(moveDoneToBottom && it.checked) {
                            "\uffff\uFFFF\uFFFF" // last character in lexicographic order
                        } else {
                            it.created_by.display_name
                        }
                    }
                    .groupBy {
                        if(moveDoneToBottom && it.checked) {
                            Int.MAX_VALUE
                        } else {
                            it.created_by.id
                        }
                    }
                    .forEach {
                        if(it.key == Int.MAX_VALUE) {
                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = getString(Res.string.shopping_list_items_done)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        } else {
                            items.add(
                                GroupHeaderShoppingListItemModel(
                                    id = it.key,
                                    label = groupIdMap[it.key]
                                        ?: getString(Res.string.common_ungrouped)
                                )
                            )

                            combineEntriesByFood(it.key, it.value)
                        }
                    }
            }
        }

        if(!hideDelayed && laterEntries.isNotEmpty()) {
            items.add(
                GroupHeaderShoppingListItemModel(
                    id = LATER_GROUP_ID,
                    label = getString(Res.string.shopping_list_items_later)
                )
            )

            combineEntriesByFood(LATER_GROUP_ID, laterEntries)
        }

        if(items.lastOrNull() is GroupDividerShoppingListItemModel)
            items.removeLastOrNull()
    }

    /** re-renders once the next delay runs out so the entry moves back out of "Later" */
    private fun scheduleDelayExpiryRender(now: Instant) {
        delayExpiryJob?.cancel()
        delayExpiryJob = null

        val nextExpiry = entries.mapNotNull { it.delayedUntil() }
            .filter { it > now }
            .minOrNull() ?: return

        delayExpiryJob = viewModelScope.launch {
            delay(nextExpiry - now)
            delayExpiryJob = null
            renderItems()
        }
    }

    private fun combineEntriesByFood(
        groupId: Int,
        entries: List<TandoorShoppingListEntry>
    ) {
        val foodIdMap = mutableMapOf<Int, TandoorShoppingListEntryFood>()
        entries
            .onEach { foodIdMap[it.food.id] = it.food }
            .sortedBy { it.food.name.lowercase() }
            .groupBy { it.food.id }
            .forEach { entry ->
                foodIdMap[entry.key]?.let { food ->
                    items.add(
                        GroupedFoodShoppingListItemModel(
                            groupId = groupId,
                            food = food,
                            entries = entry.value
                        )
                    )
                }
            }

        items.add(
            GroupDividerShoppingListItemModel(
                groupId = groupId
            )
        )
    }
}
