@file:OptIn(ExperimentalTime::class)

package de.kitshn.ui.component.shopping

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.kitshn.api.tandoor.model.shopping.TandoorShoppingList
import de.kitshn.api.tandoor.model.shopping.TandoorSupermarket
import de.kitshn.model.route.ShoppingViewModel
import de.kitshn.settings.KEY_SETTINGS_SHOPPING_GROUP_BY
import de.kitshn.settings.KEY_SETTINGS_SHOPPING_LISTS
import de.kitshn.settings.KEY_SETTINGS_SHOPPING_SUPERMARKET
import de.kitshn.settings.SettingsRepo
import de.kitshn.ui.component.shopping.chips.GroupingOptions
import de.kitshn.ui.component.shopping.chips.GroupingSettingChip
import de.kitshn.ui.component.shopping.chips.ShoppingListSettingChip
import de.kitshn.ui.component.shopping.chips.SupermarketSettingChip
import de.kitshn.util.json
import kotlin.time.Clock
import kotlin.time.ExperimentalTime

@Composable
fun rememberAdditionalShoppingSettingsChipRowState(
    settings: SettingsRepo
): AdditionalShoppingSettingsChipRowState {
    return remember {
        AdditionalShoppingSettingsChipRowState(settings)
    }
}

class AdditionalShoppingSettingsChipRowState(
    val settings: SettingsRepo
) {

    var updateState by mutableLongStateOf(0L)
    fun update() {
        updateState = Clock.System.now().toEpochMilliseconds()
    }

    var grouping by mutableStateOf(GroupingOptions.BY_CATEGORY)
    var supermarket by mutableStateOf<TandoorSupermarket?>(null)
    var shoppingLists = mutableStateListOf<TandoorShoppingList>()

    init {
        settings.settings.getStringOrNull(KEY_SETTINGS_SHOPPING_GROUP_BY)?.let {
            grouping = GroupingOptions.valueOf(it)
        }

        settings.settings.getStringOrNull(KEY_SETTINGS_SHOPPING_SUPERMARKET)?.let {
            supermarket = json.decodeFromString<TandoorSupermarket>(it)
        }

        settings.settings.getStringOrNull(KEY_SETTINGS_SHOPPING_LISTS)?.let {
            shoppingLists.addAll(json.decodeFromString<List<TandoorShoppingList>>(it))
        }
    }

}

@Composable
fun AdditionalShoppingSettingsChipRow(
    vm: ShoppingViewModel,
    state: AdditionalShoppingSettingsChipRowState,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
    ) {
        Spacer(Modifier.width(8.dp))

        GroupingSettingChip(state)
        if (vm.client != null) {
            SupermarketSettingChip(state)
            ShoppingListSettingChip(state)
        }

        Spacer(Modifier.width(8.dp))
    }
}