package de.kitshn.ui.dialog

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import de.kitshn.UiStateModel
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_done
import kitshn.shared.generated.resources.sync_pending_transition
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun PendingMutationNotice(uiState: UiStateModel) {
    if (uiState.pendingChangesPreventSignOut) PendingMutationNotice { uiState.pendingChangesPreventSignOut = false }
}

@Composable
internal fun PendingMutationNotice(dismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        text = { Text(stringResource(Res.string.sync_pending_transition)) },
        confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.common_done)) } },
    )
}
