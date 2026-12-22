package de.kitshn.ui.view.settings

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RateReview
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import de.kitshn.ui.component.settings.SettingsListItem
import de.kitshn.ui.component.settings.SettingsListItemPosition
import de.kitshn.util.launchMarketPageHandler
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_review
import kitshn.shared.generated.resources.settings_section_about_item_review_ios_description
import org.jetbrains.compose.resources.stringResource

actual fun LazyListScope.platformSpecificItems() {
    item {
        val launchMarketPlace = launchMarketPageHandler()

        SettingsListItem(
            position = SettingsListItemPosition.SINGULAR,
            label = { Text(stringResource(Res.string.common_review)) },
            description = { Text(stringResource(Res.string.settings_section_about_item_review_ios_description)) },
            icon = Icons.Rounded.RateReview,
            contentDescription = stringResource(Res.string.common_review),
            onClick = {
                launchMarketPlace()
            }
        )
    }

    item {
        Spacer(Modifier.height(16.dp))
    }
}