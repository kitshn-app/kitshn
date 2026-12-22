package de.kitshn.ui.component.snackbar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp

/** Snackbar content with an optional leading icon, see [showKitshnSnackbar]. */
class KitshnSnackbarVisuals(
    override val message: String,
    val icon: ImageVector? = null,
    override val duration: SnackbarDuration = SnackbarDuration.Short
) : SnackbarVisuals {
    override val actionLabel: String? = null
    override val withDismissAction: Boolean = false
}

suspend fun SnackbarHostState.showKitshnSnackbar(message: String, icon: ImageVector? = null) =
    showSnackbar(KitshnSnackbarVisuals(message, icon))

/** Drop-in replacement for [SnackbarHost] that shows [KitshnSnackbar]s. */
@Composable
fun KitshnSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        KitshnSnackbar(data.visuals)
    }
}

/**
 * kitshn's snackbar: a dark, fully rounded pill (similar to Android's system toasts) that is only
 * as wide as its text and wraps at the screen width, or 560 dp on large screens. The host centers it.
 *
 * Plain [SnackbarVisuals] are shown without icon; use [KitshnSnackbarVisuals] for one.
 */
@Composable
fun KitshnSnackbar(
    visuals: SnackbarVisuals,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .widthIn(max = 560.dp),
        // fully round for a single line, a rounded box when the text wraps
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.inverseSurface,
        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
        // lifts it off list items and cards
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, end = 20.dp, top = 12.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            (visuals as? KitshnSnackbarVisuals)?.icon?.let { icon ->
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.inversePrimary
                )
            }

            Text(
                text = visuals.message,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
