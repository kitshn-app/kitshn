package de.kitshn.ui.dialog

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.SyncProblem
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import de.kitshn.BackHandler
import de.kitshn.api.tandoor.rememberTandoorRequestState
import de.kitshn.db.entity.MutationEntity
import de.kitshn.db.entity.MutationOperation
import de.kitshn.db.entity.MutationState
import de.kitshn.sync.MutationQueue
import de.kitshn.sync.MutationType
import de.kitshn.sync.fieldsFromJson
import de.kitshn.ui.TandoorRequestErrorHandler
import kitshn.shared.generated.resources.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.JsonObject
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import kotlin.time.Duration.Companion.milliseconds

internal enum class ReviewChoice { LOCAL, OTHER, LINK }

private data class ReviewSubmission(
    val issue: MutationEntity,
    val choice: ReviewChoice,
    val remoteId: Int?,
    val confirmed: Boolean = false,
)

internal data class MutationReviewPresentation(
    val showing: Boolean = false,
    val hasIssues: Boolean = false,
    val reopen: () -> Unit = {},
)

internal val LocalMutationReview = compositionLocalOf { MutationReviewPresentation() }

private enum class ReviewKind { CONFLICT, COLLISION, MISSING, AMBIGUOUS, UNCERTAIN, ERROR }

private fun MutationEntity.reviewKind(): ReviewKind = when (error) {
    "create_identity_collision" -> ReviewKind.COLLISION
    "remote_missing" -> ReviewKind.MISSING
    "multiple_identity_owners" -> ReviewKind.AMBIGUOUS
    else -> when (state) {
        MutationState.UNCERTAIN_CREATE -> ReviewKind.UNCERTAIN
        MutationState.ERROR -> ReviewKind.ERROR
        else -> ReviewKind.CONFLICT
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MutationReviewHost(enabled: Boolean, content: @Composable () -> Unit) {
    val queue = koinInject<MutationQueue>()
    val request = rememberTandoorRequestState()
    val replayRequest = rememberTandoorRequestState()
    LaunchedEffect(queue, enabled) {
        if (enabled) {
            queue.requestErrors.collect { error -> replayRequest.wrapRequest<Unit> { throw error } }
        }
    }

    val loadedIssues by queue.issues.collectAsState(initial = emptyList())
    val issueKeys = remember(loadedIssues) { loadedIssues.map { it.type to it.localId }.toSet() }
    var deferred by remember { mutableStateOf(emptySet<Pair<MutationType, Int>>()) }
    LaunchedEffect(issueKeys) { deferred = deferred.intersect(issueKeys) }

    var submission by remember { mutableStateOf<ReviewSubmission?>(null) }
    val issue = if (enabled) {
        submission?.issue ?: loadedIssues.firstOrNull { (it.type to it.localId) !in deferred }
    } else null
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var lastIssue by remember { mutableStateOf<MutationEntity?>(null) }
    LaunchedEffect(issue) {
        if (issue != null) {
            val reopening = lastIssue != null && sheetState.targetValue == SheetValue.Hidden
            lastIssue = issue
            if (reopening && sheetState.hasExpandedState) sheetState.show()
        } else {
            submission = null
            if (lastIssue != null) sheetState.hide()
            lastIssue = null
        }
    }

    val visibleIssue = issue ?: lastIssue
    CompositionLocalProvider(
        LocalMutationReview provides MutationReviewPresentation(
            showing = visibleIssue != null,
            hasIssues = loadedIssues.isNotEmpty(),
            reopen = { deferred = emptySet() },
        ),
        content = content,
    )
    BackHandler(enabled = visibleIssue != null) {}
    if (visibleIssue == null) {
        if (enabled) TandoorRequestErrorHandler(replayRequest)
        return
    }

    val motion = MaterialTheme.motionScheme
    ModalBottomSheet(
        onDismissRequest = {},
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        sheetGesturesEnabled = false,
        dragHandle = null,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = false,
            shouldDismissOnClickOutside = false,
        ),
    ) {
        AnimatedContent(
            targetState = visibleIssue,
            contentKey = { it.type to it.localId },
            transitionSpec = {
                (fadeIn(motion.defaultEffectsSpec<Float>()) +
                    slideInVertically(motion.defaultSpatialSpec<IntOffset>()) { it / 12 })
                    .togetherWith(fadeOut(motion.fastEffectsSpec<Float>()))
            },
            label = "Next sync issue",
        ) { item ->
            key(item) {
                val versions by produceState<Pair<JsonObject, JsonObject>?>(null) {
                    value = queue.reviewValues(item)
                }
                var linkFailed by remember { mutableStateOf(false) }
                var actionFailed by remember { mutableStateOf(false) }
                val selection = submission?.takeIf { it.issue == item }
                LaunchedEffect(selection) {
                    if (selection == null) return@LaunchedEffect
                    if (selection.confirmed) {
                        val motionScale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
                        delay((360 * motionScale).toLong().milliseconds)
                        submission = null
                        return@LaunchedEffect
                    }

                    val applied = request.wrapRequest {
                        if (selection.choice == ReviewChoice.LINK) {
                            queue.link(item, requireNotNull(selection.remoteId))
                        } else {
                            queue.resolve(item, keepLocal = selection.choice == ReviewChoice.LOCAL)
                            queue.issues.first().none { it.type == item.type && it.localId == item.localId }
                        }
                    }
                    if (applied == true) {
                        submission = selection.copy(confirmed = true)
                    } else {
                        linkFailed = selection.choice == ReviewChoice.LINK
                        actionFailed = !linkFailed
                        submission = null
                    }
                }
                MutationReviewContent(
                    issue = item,
                    versions = versions,
                    selectedChoice = selection?.choice,
                    confirmed = selection?.confirmed == true,
                    enabled = item == issue && submission == null,
                    canDefer = item == issue,
                    linkFailed = linkFailed,
                    actionFailed = actionFailed,
                    onDefer = {
                        deferred = issueKeys
                        submission = null
                    },
                    onChoose = { choice, remoteId ->
                        if (item == issue && submission == null) {
                            linkFailed = false
                            actionFailed = false
                            submission = ReviewSubmission(item, choice, remoteId)
                        }
                    },
                )
            }
        }
    }
}

@Composable
internal fun MutationReviewContent(
    issue: MutationEntity,
    versions: Pair<JsonObject, JsonObject>?,
    onDefer: () -> Unit,
    onChoose: (choice: ReviewChoice, remoteId: Int?) -> Unit,
    selectedChoice: ReviewChoice? = null,
    confirmed: Boolean = false,
    enabled: Boolean = true,
    canDefer: Boolean = true,
    linkFailed: Boolean = false,
    actionFailed: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val kind = issue.reviewKind()
    val title = stringResource(when (kind) {
        ReviewKind.CONFLICT, ReviewKind.COLLISION, ReviewKind.MISSING -> Res.string.mutation_review_resolve
        else -> Res.string.mutation_review_attention
    })
    val instruction = stringResource(when (kind) {
        ReviewKind.CONFLICT -> Res.string.mutation_review_choose
        ReviewKind.COLLISION -> Res.string.mutation_review_collision
        ReviewKind.MISSING -> Res.string.mutation_review_missing
        ReviewKind.AMBIGUOUS -> Res.string.mutation_review_multiple_owners
        ReviewKind.UNCERTAIN -> Res.string.mutation_review_create
        ReviewKind.ERROR -> Res.string.mutation_review_error
    })

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .animateContentSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = RoundedCornerShape(18.dp),
                color = colors.secondaryContainer,
                contentColor = colors.onSecondaryContainer,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.SyncProblem, contentDescription = null, modifier = Modifier.size(26.dp))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
                Text(
                    reviewSubject(issue.type, versions),
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Text(instruction, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)

        if (versions == null) {
            Box(Modifier.fillMaxWidth().heightIn(min = 116.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp))
            }
            if (canDefer) ReviewLaterAction(onDefer)
            return@Column
        }

        val (local, other) = versions
        val before = remember(issue.baseline) { runCatching { fieldsFromJson(issue.baseline) }.getOrNull() }
        val fields = remember(local, other, issue.type) { reviewFields(issue.type, local, other) }
        val deleting = issue.operation == MutationOperation.DELETE
        val localAction = when (kind) {
            ReviewKind.MISSING, ReviewKind.AMBIGUOUS -> null
            ReviewKind.ERROR -> Res.string.mutation_review_retry
            ReviewKind.UNCERTAIN -> Res.string.mutation_review_create_again
            else -> if (deleting) Res.string.mutation_review_confirm_delete else Res.string.mutation_review_keep
        }
        val otherAction = when (kind) {
            ReviewKind.CONFLICT -> if (deleting) Res.string.mutation_review_keep_item else Res.string.mutation_review_use_remote
            ReviewKind.COLLISION -> Res.string.mutation_review_keep_canonical
            ReviewKind.MISSING -> Res.string.mutation_review_remove_local
            else -> null
        }
        val localCard = ReviewVersion(
            source = stringResource(Res.string.mutation_review_local),
            icon = Icons.Rounded.PhoneAndroid,
            values = if (deleting) listOf(ReviewValue(stringResource(Res.string.action_delete)))
                else reviewSummary(local, fields),
            action = localAction?.let { stringResource(it) },
            choice = ReviewChoice.LOCAL,
            destructive = deleting,
        )
        val otherCard = otherAction?.let {
            ReviewVersion(
                source = stringResource(if (kind == ReviewKind.COLLISION) Res.string.mutation_review_canonical
                    else Res.string.mutation_review_remote),
                icon = if (kind == ReviewKind.COLLISION) Icons.Rounded.PhoneAndroid else Icons.Rounded.Cloud,
                values = if (kind == ReviewKind.MISSING) listOf(ReviewValue(stringResource(Res.string.mutation_review_removed)))
                    else reviewSummary(other, fields),
                action = stringResource(it),
                choice = ReviewChoice.OTHER,
                destructive = kind == ReviewKind.MISSING,
            )
        }

        if (kind == ReviewKind.UNCERTAIN) {
            var remoteId by remember { mutableStateOf("") }
            val validId = remoteId.toIntOrNull()?.takeIf { it > 0 }
            OutlinedTextField(
                value = remoteId,
                onValueChange = { remoteId = it },
                modifier = Modifier.fillMaxWidth(),
                enabled = enabled,
                label = { Text(stringResource(Res.string.mutation_review_id)) },
                supportingText = if (linkFailed) {
                    { Text(stringResource(Res.string.mutation_review_link_failed)) }
                } else null,
                isError = linkFailed,
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                shape = RoundedCornerShape(16.dp),
            )
            ReviewVersionCard(
                version = ReviewVersion(
                    source = stringResource(Res.string.mutation_review_remote),
                    icon = Icons.Rounded.Link,
                    values = emptyList(),
                    action = stringResource(Res.string.mutation_review_link),
                    choice = ReviewChoice.LINK,
                ),
                enabled = enabled && validId != null,
                activeChoice = selectedChoice,
                confirmed = confirmed,
                modifier = Modifier.fillMaxWidth(),
                onChoose = { onChoose(ReviewChoice.LINK, validId) },
            )
        }

        val previous = if (kind == ReviewKind.CONFLICT && !deleting && before != null) {
            val field = fields.firstOrNull()
            if (field != null && field in before) reviewSummary(before, listOf(field)).firstOrNull()
                ?.takeUnless { it.value == localCard.values.firstOrNull()?.value ||
                    it.value == otherCard?.values?.firstOrNull()?.value }
            else null
        } else null
        ReviewComparison(
            local = localCard,
            other = otherCard,
            previous = previous,
            enabled = enabled,
            activeChoice = selectedChoice,
            confirmed = confirmed,
            onChoose = { onChoose(it, null) },
        )
        if (actionFailed) Text(
            stringResource(Res.string.mutation_review_action_failed),
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodyMedium,
            color = colors.error,
        )
        if (canDefer) ReviewLaterAction(onDefer)
    }
}

@Composable
private fun ReviewLaterAction(onDefer: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    AnimatedContent(targetState = confirming, label = "Review later") { confirm ->
        if (confirm) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                    Text(
                        stringResource(Res.string.mutation_review_later_description),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    ) {
                        TextButton(onClick = onDefer) {
                            Text(stringResource(Res.string.mutation_review_later))
                        }
                        FilledTonalButton(onClick = { confirming = false }) {
                            Text(stringResource(Res.string.mutation_review_resume))
                        }
                    }
                }
            }
        } else {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                TextButton(onClick = { confirming = true }) {
                    Text(
                        stringResource(Res.string.mutation_review_later),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun reviewSubject(type: MutationType, versions: Pair<JsonObject, JsonObject>?): String {
    val area = stringResource(when (type) {
        MutationType.FOOD -> Res.string.common_food
        MutationType.UNIT -> Res.string.common_unit
        MutationType.CATEGORY -> Res.string.mutation_review_category
        MutationType.SHOPPING -> Res.string.common_shopping_list
    })
    val field = if (type == MutationType.SHOPPING) "food" else "name"
    val name = reviewName(versions?.first?.get(field)) ?: reviewName(versions?.second?.get(field))
    return when {
        name == null -> area
        type == MutationType.SHOPPING -> stringResource(Res.string.mutation_review_shopping_subject, name)
        else -> stringResource(Res.string.mutation_review_named_subject, name, area)
    }
}
