package de.kitshn.ui.dialog

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import de.kitshn.api.tandoor.rememberTandoorRequestState
import de.kitshn.db.entity.MutationState
import de.kitshn.sync.MutationType
import nl.jacobras.humanreadable.HumanReadable
import de.kitshn.sync.MutationQueue
import de.kitshn.ui.TandoorRequestErrorHandler
import kitshn.shared.generated.resources.*
import kotlinx.coroutines.launch
import kotlinx.serialization.json.*
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

@Composable
internal fun MutationReviewDialog(onClosed: (() -> Unit)? = null) {
    val queue = koinInject<MutationQueue>()
    val request = rememberTandoorRequestState()
    if (onClosed == null) {
        LaunchedEffect(queue) {
            queue.requestErrors.collect { error -> request.wrapRequest<Unit> { throw error } }
        }
    }
    TandoorRequestErrorHandler(request)
    val issues by queue.issues.collectAsState(initial = null)
    var deferred by remember { mutableStateOf(emptySet<de.kitshn.db.entity.MutationEntity>()) }
    val loadedIssues = issues ?: return
    val issue = loadedIssues.firstOrNull { it !in deferred }
    if (issue == null) {
        LaunchedEffect(onClosed, issues) { if (loadedIssues.isEmpty()) onClosed?.invoke() }
        return
    }
    val scope = rememberCoroutineScope()
    var remoteId by remember(issue) { mutableStateOf("") }
    var linkFailed by remember(issue) { mutableStateOf(false) }
    val values by produceState<Pair<Map<String, JsonElement>, Map<String, JsonElement>>?>(
        initialValue = null, key1 = issue
    ) { value = queue.reviewValues(issue) }
    val uncertain = issue.state == MutationState.UNCERTAIN_CREATE
    val collision = issue.error == "create_identity_collision"
    val missing = issue.error == "remote_missing"
    val ambiguous = issue.error == "multiple_identity_owners"
    val type = stringResource(when (issue.type) {
        MutationType.FOOD -> Res.string.common_food
        MutationType.UNIT -> Res.string.common_unit
        MutationType.CATEGORY -> Res.string.mutation_review_category
        MutationType.SHOPPING -> Res.string.common_shopping
    })
    val dismiss = { if (onClosed == null) deferred = deferred + issue else onClosed() }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(stringResource(Res.string.mutation_review_title, type, issue.localId)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (collision) Text(stringResource(Res.string.mutation_review_collision))
                else if (uncertain) Text(stringResource(Res.string.mutation_review_create))
                else if (ambiguous) Text(stringResource(Res.string.mutation_review_multiple_owners))
                else if (missing) Text(stringResource(Res.string.mutation_review_missing))
                values?.let { (local, remote) ->
                    Text(stringResource(Res.string.mutation_review_local))
                    local.forEach { (key, value) -> Text("${reviewField(key)} · ${reviewValue(key, value)}") }
                    if (remote.isNotEmpty()) Text(stringResource(if (collision) Res.string.mutation_review_canonical else Res.string.mutation_review_remote))
                    remote.forEach { (key, value) -> Text("${reviewField(key)} · ${reviewValue(key, value)}") }
                }
                if (uncertain) {
                    OutlinedTextField(remoteId, { remoteId = it }, singleLine = true,
                        label = { Text(stringResource(Res.string.mutation_review_id)) })
                    TextButton(enabled = remoteId.toIntOrNull()?.let { it > 0 } == true, onClick = {
                        val chosenId = remoteId.toIntOrNull()
                        if (chosenId != null) scope.launch {
                            request.wrapRequest { linkFailed = !queue.link(issue, chosenId) }
                        }
                    }) { Text(stringResource(Res.string.mutation_review_link)) }
                    if (linkFailed) Text(stringResource(Res.string.mutation_review_link_failed))
                } else if (issue.state == MutationState.CONFLICT && !ambiguous) {
                    TextButton(onClick = { scope.launch { request.wrapRequest { queue.resolve(issue, false) } } }) {
                        Text(stringResource(if (collision) Res.string.mutation_review_keep_canonical else Res.string.mutation_review_use_remote))
                    }
                }
            }
        },
        confirmButton = {
            if (!missing && !ambiguous) TextButton(onClick = { scope.launch { request.wrapRequest { queue.resolve(issue, true) } } }) {
                Text(stringResource(if (uncertain) Res.string.mutation_review_create_again else Res.string.mutation_review_keep))
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(stringResource(Res.string.mutation_review_later)) } },
    )
}

@Composable
private fun reviewField(key: String): String = when (key) {
    "name" -> stringResource(Res.string.common_name)
    "food" -> stringResource(Res.string.common_food)
    "amount" -> stringResource(Res.string.common_amount)
    "unit", "properties_food_unit" -> stringResource(Res.string.common_unit)
    "supermarket_category" -> stringResource(Res.string.mutation_review_category)
    "checked" -> stringResource(Res.string.shopping_list_items_done)
    else -> key
}

private fun reviewValue(key: String, value: JsonElement): String = when (value) {
    JsonNull -> "—"
    is JsonObject -> value["name"]?.jsonPrimitive?.contentOrNull ?: value.toString()
    is JsonPrimitive -> if (key == "amount") localizedAmount(value) else value.content
    else -> value.toString()
}

private fun localizedAmount(value: JsonPrimitive): String {
    val number = value.doubleOrNull ?: return value.content
    val mantissa = value.content.substringBefore('e').substringBefore('E')
    val exponent = value.content.substring(mantissa.length).drop(1).toIntOrNull() ?: 0
    val scale = (mantissa.substringAfter('.', "").trimEnd('0').length - exponent).coerceIn(0, 16)
    return runCatching { HumanReadable.number(number, scale) }.getOrDefault(value.content)
}
