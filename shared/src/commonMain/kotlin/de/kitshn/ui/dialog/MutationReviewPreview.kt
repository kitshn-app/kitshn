package de.kitshn.ui.dialog

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.tooling.preview.AndroidUiModes
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationOperation
import de.kitshn.db.entity.MutationState
import de.kitshn.sync.MutationType
import de.kitshn.sync.fieldsFromJson
import de.kitshn.ui.theme.Typography
import de.kitshn.ui.theme.custom.AvailableColorSchemes

@Preview(name = "Shopping conflict", group = "Sync review", widthDp = 412, showBackground = true)
@Preview(name = "Shopping conflict · Dark", group = "Sync review", widthDp = 412,
    uiMode = AndroidUiModes.UI_MODE_NIGHT_YES, showBackground = true)
@Composable
private fun ShoppingConflictPreview() {
    ShoppingConflictSample("Milk")
}

@Preview(name = "Einkaufskonflikt", group = "Sync review", widthDp = 393, locale = "de", showBackground = true)
@Composable
private fun GermanShoppingConflictPreview() {
    ShoppingConflictSample("Milch")
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ShoppingConflictSample(product: String) {
    var selection by remember { mutableStateOf<ReviewChoice?>(null) }
    val versions = remember(product) {
        fieldsFromJson("""{"food":{"id":8,"name":"$product"},"amount":2,"unit":{"id":5,"name":"l"}}""") to
            fieldsFromJson("""{"food":{"id":8,"name":"$product"},"amount":3,"unit":{"id":5,"name":"l"}}""")
    }
    val issue = remember {
        MutationEntity(
            type = MutationType.SHOPPING,
            localId = 13,
            remoteId = 42,
            operation = MutationOperation.UPDATE,
            baseline = """{"amount":1,"unit":{"id":5,"name":"l"}}""",
            desired = """{"amount":2}""",
            state = MutationState.CONFLICT,
        )
    }

    MaterialExpressiveTheme(
        colorScheme = requireNotNull(AvailableColorSchemes.DEFAULT.generate(isSystemInDarkTheme(), Color.Yellow)),
        typography = Typography(),
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Column {
                MutationReviewContent(
                    issue = issue,
                    versions = versions,
                    onDefer = { selection = null },
                    onChoose = { choice, _ -> selection = choice },
                    selectedChoice = selection,
                    confirmed = selection != null,
                )
            }
        }
    }
}
