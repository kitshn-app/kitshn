package de.kitshn.version

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.QuestionMark
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.tandoor_compatibility_full_compatibility_description
import kitshn.shared.generated.resources.tandoor_compatibility_full_compatibility_label
import kitshn.shared.generated.resources.tandoor_compatibility_incompatible_description
import kitshn.shared.generated.resources.tandoor_compatibility_incompatible_label
import kitshn.shared.generated.resources.tandoor_compatibility_mixed_compatibility_description
import kitshn.shared.generated.resources.tandoor_compatibility_mixed_compatibility_label
import kitshn.shared.generated.resources.tandoor_compatibility_not_checkable_description
import kitshn.shared.generated.resources.tandoor_compatibility_not_checkable_label
import kitshn.shared.generated.resources.tandoor_compatibility_unknown_description
import kitshn.shared.generated.resources.tandoor_compatibility_unknown_label
import org.jetbrains.compose.resources.StringResource

enum class TandoorServerVersionCompatibilityState(
    val label: StringResource,
    val description: StringResource,
    val icon: ImageVector,
    val iconTint: @Composable () -> Color,
    val tint: @Composable () -> Color,
    val hideCompatibleVersionsList: Boolean = false,
    val disableDismiss: Boolean = false
) {
    INCOMPATIBLE(
        label = Res.string.tandoor_compatibility_incompatible_label,
        description = Res.string.tandoor_compatibility_incompatible_description,
        icon = Icons.Rounded.Block,
        iconTint = { MaterialTheme.colorScheme.error },
        tint = { MaterialTheme.colorScheme.error },
        disableDismiss = true
    ),
    UNKNOWN(
        label = Res.string.tandoor_compatibility_unknown_label,
        description = Res.string.tandoor_compatibility_unknown_description,
        icon = Icons.Rounded.QuestionMark,
        iconTint = { Color.Gray },
        tint = { Color.Gray }
    ),
    MIXED_COMPATIBILITY(
        label = Res.string.tandoor_compatibility_mixed_compatibility_label,
        description = Res.string.tandoor_compatibility_mixed_compatibility_description,
        icon = Icons.Rounded.WarningAmber,
        iconTint = { Color(0xFFBA8E23) }, // darker yellow
        tint = { Color.Yellow }
    ),
    FULL_COMPATIBILITY(
        label = Res.string.tandoor_compatibility_full_compatibility_label,
        description = Res.string.tandoor_compatibility_full_compatibility_description,
        icon = Icons.Rounded.Check,
        iconTint = { Color(0xFF06402B) }, // darker green
        tint = { Color.Green },
        hideCompatibleVersionsList = true
    ),
    NOT_CHECKABLE(
        label = Res.string.tandoor_compatibility_not_checkable_label,
        description = Res.string.tandoor_compatibility_not_checkable_description,
        icon = Icons.Rounded.QuestionMark,
        iconTint = { Color.Gray },
        tint = { Color.Gray }
    )
}

enum class TandoorServerVersionCompatibility(
    val version: String,
    val state: TandoorServerVersionCompatibilityState
) {
    V2_0_0("2.0.0", TandoorServerVersionCompatibilityState.INCOMPATIBLE),
    V2_1_0("2.1.0", TandoorServerVersionCompatibilityState.INCOMPATIBLE),
    V2_2_0("2.2.0", TandoorServerVersionCompatibilityState.INCOMPATIBLE),
    V2_3_0("2.3.0", TandoorServerVersionCompatibilityState.INCOMPATIBLE),
    V2_4_0("2.4.0", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY), // adding shopping entries with new foods fails server-side (fixed in 2.5.1)
    V2_4_1("2.4.1", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY), // adding shopping entries with new foods fails server-side (fixed in 2.5.1)
    V2_5_0("2.5.0", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY), // adding shopping entries with new foods fails server-side (fixed in 2.5.1)
    V2_5_1("2.5.1", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_5_2("2.5.2", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_5_3("2.5.3", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    // 2.6.x: sorting recipes by cooking frequency fails server-side (seen on 2.6.15, works again in 2.7)
    V2_6_0("2.6.0", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY),
    V2_6_1("2.6.1", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY),
    V2_6_2("2.6.2", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY),
    V2_6_3("2.6.3", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY),
    V2_6_4("2.6.4", TandoorServerVersionCompatibilityState.MIXED_COMPATIBILITY),
    V2_7_0("2.7.0", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_1("2.7.1", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_2("2.7.2", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_3("2.7.3", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_4("2.7.4", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_5("2.7.5", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_6("2.7.6", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_7("2.7.7", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_8("2.7.8", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_9("2.7.9", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_10("2.7.10", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY),
    V2_7_11("2.7.11", TandoorServerVersionCompatibilityState.FULL_COMPATIBILITY);

    fun getLabel(): String {
        return this.name.substring(1).replace("_", ".")
    }

    companion object {
        private fun parseVersion(version: String): TandoorServerVersionCompatibility {
            return entries.find { it.version == version } ?: throw NullPointerException()
        }

        fun getCompatibilityStateOfVersion(version: String): TandoorServerVersionCompatibilityState {
            // versions precedence:
            // 1. Version found in version matrix -> use that
            // 2. walk patch to 0 -> if found something use that
            //    (patch releases rarely change the API)
            // else Unknown: a new minor release hasn't been checked yet (see e2e/taste),
            // so no compatibility is assumed from older minors

            val parts = version.split(".").map { it.toIntOrNull() ?: return TandoorServerVersionCompatibilityState.UNKNOWN }
            if (parts.size != 3) return TandoorServerVersionCompatibilityState.UNKNOWN

            val (major, minor, patch) = parts

            try { return parseVersion(version).state } catch (_: NullPointerException) {}

            // walk down bugfix and use that
            for (p in (patch - 1) downTo 0){
                try { return parseVersion("$major.$minor.$p").state } catch (_: NullPointerException) {}
            }

            return TandoorServerVersionCompatibilityState.UNKNOWN
        }
    }
}