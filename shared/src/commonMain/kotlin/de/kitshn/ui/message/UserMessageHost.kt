package de.kitshn.ui.message

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarVisuals
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import de.kitshn.api.tandoor.TandoorApiException
import de.kitshn.crash.crashReportHandler
import de.kitshn.ui.component.snackbar.KitshnSnackbarHost
import de.kitshn.ui.component.snackbar.KitshnSnackbarVisuals
import de.kitshn.ui.theme.Typography
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_okay
import kitshn.shared.generated.resources.error
import kitshn.shared.generated.resources.error_dialog_auth_text
import kitshn.shared.generated.resources.error_dialog_auth_title
import kitshn.shared.generated.resources.error_dialog_hide_details
import kitshn.shared.generated.resources.error_dialog_parse_text
import kitshn.shared.generated.resources.error_dialog_parse_title
import kitshn.shared.generated.resources.error_dialog_refused_no_reason
import kitshn.shared.generated.resources.error_dialog_refused_text
import kitshn.shared.generated.resources.error_dialog_refused_title
import kitshn.shared.generated.resources.error_dialog_send_report
import kitshn.shared.generated.resources.error_dialog_server_text
import kitshn.shared.generated.resources.error_dialog_server_title
import kitshn.shared.generated.resources.error_dialog_show_details
import kitshn.shared.generated.resources.error_dialog_tls_text
import kitshn.shared.generated.resources.error_dialog_tls_title
import kitshn.shared.generated.resources.error_dialog_while_syncing
import kitshn.shared.generated.resources.message_tandoor_timeout
import kitshn.shared.generated.resources.message_tandoor_unreachable
import kotlinx.coroutines.launch
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * Shows the [UserMessageCenter]'s messages one after another: snackbars for short hints,
 * [TandoorErrorSheet] for errors that need to be read. Place it once at the app root.
 */
@Composable
fun UserMessageHost(
    modifier: Modifier = Modifier,
    center: UserMessageCenter = koinInject()
) {
    val messages by center.messages.collectAsState()
    val current = messages.firstOrNull()
    val snackbarHostState = remember { SnackbarHostState() }

    if(current != null) when(current.style) {
        UserMessageStyle.SNACKBAR -> LaunchedEffect(current) {
            snackbarHostState.showSnackbar(current.snackbarVisuals())
            center.dismiss(current)
        }

        UserMessageStyle.SHEET -> TandoorErrorSheet(
            message = current,
            onDismiss = { center.dismiss(current) }
        )
    }

    KitshnSnackbarHost(hostState = snackbarHostState, modifier = modifier)
}

private suspend fun UserMessage.snackbarVisuals(): SnackbarVisuals = when(this) {
    is UserMessage.Hint -> KitshnSnackbarVisuals(text, Icons.Rounded.Info)
    is UserMessage.ApiFailure -> when((error as? TandoorApiException.Network)?.kind) {
        TandoorApiException.Network.Kind.TIMEOUT ->
            KitshnSnackbarVisuals(getString(Res.string.message_tandoor_timeout), Icons.Rounded.Schedule)

        else -> KitshnSnackbarVisuals(getString(Res.string.message_tandoor_unreachable), Icons.Rounded.CloudOff)
    }
}

internal class ErrorDialogContent(
    val icon: ImageVector,
    val title: StringResource,
    val text: StringResource,
    /** Tandoor's own explanation, shown highlighted */
    val detail: String? = null,
    /** errors that are likely bugs (in kitshn or Tandoor) can be reported */
    val reportable: Boolean = false
)

internal fun TandoorApiException.dialogContent(): ErrorDialogContent = when(this) {
    is TandoorApiException.Network -> ErrorDialogContent(
        icon = Icons.Rounded.Lock,
        title = Res.string.error_dialog_tls_title,
        text = Res.string.error_dialog_tls_text
    )

    is TandoorApiException.Http -> when {
        isAuthError -> ErrorDialogContent(
            icon = Icons.Rounded.Block,
            title = Res.string.error_dialog_auth_title,
            text = Res.string.error_dialog_auth_text,
            detail = detail
        )

        status.value >= 500 -> ErrorDialogContent(
            icon = Icons.Rounded.CloudOff,
            title = Res.string.error_dialog_server_title,
            text = Res.string.error_dialog_server_text,
            reportable = true
        )

        else -> ErrorDialogContent(
            icon = Icons.Rounded.ErrorOutline,
            title = Res.string.error_dialog_refused_title,
            text = Res.string.error_dialog_refused_text,
            detail = detail ?: ""
        )
    }

    is TandoorApiException.Parse -> ErrorDialogContent(
        icon = Icons.Rounded.BugReport,
        title = Res.string.error_dialog_parse_title,
        text = Res.string.error_dialog_parse_text,
        reportable = true
    )
}

/**
 * Explains a failed request depending on what went wrong, laid out like kitshn's other info sheets
 * (see TandoorServerVersionCompatibilityDialog).
 * Tandoor's own explanation is highlighted; the technical details (message and stack trace) are
 * collapsed by default.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TandoorErrorSheet(
    message: UserMessage,
    onDismiss: () -> Unit
) {
    val failure = message as? UserMessage.ApiFailure ?: return
    val error = failure.error
    val crashReportHandler = crashReportHandler()

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()
    fun close() {
        coroutineScope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        TandoorErrorSheetContent(
            failure = failure,
            onClose = ::close,
            onReport = crashReportHandler?.let { report -> { report(error.cause ?: error) } }
        )
    }
}

/** Content of [TandoorErrorSheet]; separate so it can be previewed and rendered on its own. */
@Composable
internal fun TandoorErrorSheetContent(
    failure: UserMessage.ApiFailure,
    onClose: () -> Unit,
    /** `null` hides the report button (no crash reporting on this platform) */
    onReport: (() -> Unit)?,
    startExpanded: Boolean = false
) {
    val error = failure.error
    val content = error.dialogContent()
    var showDetails by remember { mutableStateOf(startExpanded) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            modifier = Modifier
                .padding(16.dp)
                .size(48.dp),
            imageVector = content.icon,
            tint = MaterialTheme.colorScheme.error,
            contentDescription = stringResource(Res.string.error)
        )

        Text(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            text = stringResource(content.title),
            style = Typography().displaySmall,
            textAlign = TextAlign.Center
        )

        failure.subtitle()?.let {
            Text(
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp),
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        Spacer(Modifier.height(16.dp))

        Text(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            text = stringResource(content.text),
            textAlign = TextAlign.Center
        )

        content.detail?.let { detail ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 16.dp),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer
            ) {
                // selectable, e.g. to copy a field error or look it up
                SelectionContainer {
                    Text(
                        text = detail.ifBlank { stringResource(Res.string.error_dialog_refused_no_reason) },
                        modifier = Modifier.padding(16.dp),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))

        Row(
            modifier = Modifier.padding(start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // an actual action, so it stands out from the "show details" toggle below
            if(content.reportable && onReport != null) OutlinedButton(
                onClick = onReport,
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(Res.string.error_dialog_send_report))
            }

            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                )
            ) {
                Text(stringResource(Res.string.common_okay))
            }
        }

        TextButton(onClick = { showDetails = !showDetails }) {
            Text(
                stringResource(
                    if(showDetails) Res.string.error_dialog_hide_details
                    else Res.string.error_dialog_show_details
                )
            )
            Icon(
                imageVector = if(showDetails) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null
            )
        }

        if(showDetails) Surface(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 240.dp)
                .padding(start = 16.dp, end = 16.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest
        ) {
            // selectable, so the details can be copied into a bug report
            SelectionContainer {
                Text(
                    text = error.message + "\n\n" + (error.cause ?: error).stackTraceToString(),
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                        .padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    softWrap = false
                )
            }
        }

        Spacer(Modifier.height(16.dp))
    }
}

/** "While syncing in the background" or e.g. "403 · PATCH /api/recipe/12/" */
@Composable
private fun UserMessage.ApiFailure.subtitle(): String? = when {
    background -> stringResource(Res.string.error_dialog_while_syncing)
    error is TandoorApiException.Http -> "${error.status.value} · ${error.method.value} ${error.path}"
    else -> null
}
