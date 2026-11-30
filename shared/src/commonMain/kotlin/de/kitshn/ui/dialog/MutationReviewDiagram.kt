package de.kitshn.ui.dialog

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.kitshn.sync.MutationType
import kitshn.shared.generated.resources.*
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import nl.jacobras.humanreadable.HumanReadable
import org.jetbrains.compose.resources.stringResource

internal data class ReviewValue(val value: String, val label: String? = null)

internal data class ReviewVersion(
    val source: String,
    val icon: ImageVector,
    val values: List<ReviewValue>,
    val action: String?,
    val choice: ReviewChoice,
    val destructive: Boolean = false,
)

@Composable
internal fun ReviewComparison(
    local: ReviewVersion,
    other: ReviewVersion?,
    previous: ReviewValue?,
    enabled: Boolean,
    activeChoice: ReviewChoice?,
    confirmed: Boolean,
    onChoose: (ReviewChoice) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sideBySide = maxWidth >= 326.dp && LocalDensity.current.fontScale <= 1.15f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (previous != null) {
                val colors = MaterialTheme.colorScheme
                Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerHigh) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                stringResource(Res.string.mutation_review_previous),
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSurfaceVariant,
                            )
                            Text(previous.value, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (sideBySide && other != null) ReviewBranches() else Spacer(Modifier.height(12.dp))
            }

            if (sideBySide && other != null) {
                Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReviewVersionCard(local, enabled, activeChoice, confirmed,
                        Modifier.weight(1f).fillMaxHeight()) { onChoose(local.choice) }
                    ReviewVersionCard(other, enabled, activeChoice, confirmed,
                        Modifier.weight(1f).fillMaxHeight()) { onChoose(other.choice) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ReviewVersionCard(local, enabled, activeChoice, confirmed,
                        Modifier.fillMaxWidth()) { onChoose(local.choice) }
                    if (other != null) {
                        ReviewVersionCard(other, enabled, activeChoice, confirmed,
                            Modifier.fillMaxWidth()) { onChoose(other.choice) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewBranches() {
    val color = MaterialTheme.colorScheme.outlineVariant
    Canvas(Modifier.fillMaxWidth().height(28.dp)) {
        val center = size.width / 2
        val inset = 3.dp.toPx()
        val path = Path().apply {
            for (end in listOf(size.width / 4 - inset, size.width * 3 / 4 + inset)) {
                moveTo(center, 0f)
                cubicTo(center, size.height * .8f, end, size.height * .35f, end, size.height)
            }
        }
        drawPath(path, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

private enum class ReviewCardIcon { ARROW, PROGRESS, CHECK }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ReviewVersionCard(
    version: ReviewVersion,
    enabled: Boolean,
    activeChoice: ReviewChoice?,
    confirmed: Boolean,
    modifier: Modifier = Modifier,
    onChoose: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val (container, content, accent) = when {
        version.destructive -> Triple(colors.errorContainer, colors.onErrorContainer, colors.error)
        version.choice == ReviewChoice.OTHER -> Triple(colors.tertiaryContainer, colors.onTertiaryContainer, colors.tertiary)
        else -> Triple(colors.secondaryContainer, colors.onSecondaryContainer, colors.secondary)
    }
    val action = version.action
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val motion = MaterialTheme.motionScheme
    val selected = activeChoice == version.choice
    val iconState = when {
        selected && confirmed -> ReviewCardIcon.CHECK
        selected -> ReviewCardIcon.PROGRESS
        else -> ReviewCardIcon.ARROW
    }
    val shapeSize by animateDpAsState(
        if (pressed) 16.dp else if (selected) 32.dp else 26.dp,
        animationSpec = motion.fastSpatialSpec(),
        label = "Version card corners",
    )
    val scale by animateFloatAsState(
        if (pressed) .97f else if (selected) 1.025f else 1f,
        animationSpec = motion.fastSpatialSpec(),
        label = "Version card press",
    )
    val opacity by animateFloatAsState(
        if (activeChoice == null || selected) 1f else .62f,
        animationSpec = motion.fastEffectsSpec(),
        label = "Unselected version",
    )
    val cardColor by animateColorAsState(
        if (selected) lerp(container, accent, .16f) else container,
        animationSpec = motion.defaultEffectsSpec(),
        label = "Selected version tint",
    )
    val haptics = LocalHapticFeedback.current
    val applied = if (iconState == ReviewCardIcon.CHECK) stringResource(Res.string.mutation_review_applied) else null

    Surface(
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            alpha = opacity
        },
        shape = RoundedCornerShape(shapeSize),
        color = cardColor,
        contentColor = content,
    ) {
        Column(
            modifier = Modifier.then(if (action == null) Modifier else Modifier.clickable(
                interactionSource = interactions,
                indication = ripple(),
                enabled = enabled,
                onClickLabel = action,
                role = Role.Button,
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onChoose()
                },
            )).then(if (applied == null) Modifier else Modifier.semantics {
                stateDescription = applied
                liveRegion = LiveRegionMode.Polite
            }).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(version.icon, contentDescription = null, modifier = Modifier.size(19.dp))
                Text(version.source, style = MaterialTheme.typography.labelLarge)
            }
            version.values.firstOrNull()?.let { primary ->
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    primary.label?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    Text(primary.value, style = MaterialTheme.typography.headlineSmall)
                }
            }
            for (detail in version.values.drop(1)) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    detail.label?.let { Text(it, style = MaterialTheme.typography.labelMedium) }
                    Text(detail.value, style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (action != null) {
                Spacer(Modifier.weight(1f))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        action,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Surface(
                        shape = CircleShape,
                        color = if (enabled || selected) accent else content.copy(alpha = .14f),
                        contentColor = if (enabled || selected) colors.contentColorFor(accent) else content,
                    ) {
                        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                            AnimatedContent(
                                targetState = iconState,
                                transitionSpec = {
                                    (scaleIn(motion.fastSpatialSpec(), initialScale = .55f) +
                                        fadeIn(motion.fastEffectsSpec<Float>()))
                                        .togetherWith(fadeOut(motion.fastEffectsSpec<Float>()))
                                },
                                contentAlignment = Alignment.Center,
                                label = "Apply version",
                            ) { state ->
                                when (state) {
                                    ReviewCardIcon.ARROW -> Icon(Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = null, modifier = Modifier.size(16.dp))
                                    ReviewCardIcon.PROGRESS -> CircularProgressIndicator(
                                        Modifier.size(16.dp), strokeWidth = 2.dp,
                                        color = colors.contentColorFor(accent))
                                    ReviewCardIcon.CHECK -> Icon(Icons.Rounded.Check, contentDescription = null,
                                        modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val namedReviewFields = setOf("food", "unit", "supermarket_category", "properties_food_unit", "recipe")
private val reviewFieldOrder = listOf(
    "amount", "unit", "supermarket_category", "checked", "name", "food", "description",
    "plural_name", "properties_food_amount", "properties_food_unit", "recipe", "base_unit",
    "full_name", "url", "ignore_shopping", "shopping_lists",
)

internal fun reviewFields(type: MutationType, local: JsonObject, other: JsonObject): List<String> {
    val changed = reviewFieldOrder.filter { key ->
        val a = local[key] ?: return@filter false
        val b = other[key] ?: return@filter false
        val aId = (a as? JsonObject)?.get("id")
        val bId = (b as? JsonObject)?.get("id")
        if (key in namedReviewFields && aId != null && bId != null) aId != bId else a != b
    }
    val bothHaveAmounts = "amount" in local && "amount" in other
    return when {
        bothHaveAmounts && "unit" in changed -> (listOf("amount") + changed).distinct() - "unit"
        changed.isNotEmpty() -> changed
        type == MutationType.SHOPPING && "amount" in local -> listOf("amount")
        else -> listOf("name")
    }
}

internal fun reviewName(value: JsonElement?): String? =
    (when (value) {
        is JsonObject -> value["name"] as? JsonPrimitive
        is JsonPrimitive -> value
        else -> null
    })?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }

@Composable
internal fun reviewSummary(values: JsonObject, fields: List<String>): List<ReviewValue> {
    val unknown = stringResource(Res.string.common_unknown)
    val none = stringResource(Res.string.common_none)
    return fields.map { key ->
        val value = values[key]
        val formatted = when (value) {
            null -> unknown
            JsonNull -> none
            is JsonObject -> reviewName(value) ?: unknown
            is JsonArray -> value.mapNotNull(::reviewName).joinToString().ifBlank { none }
            is JsonPrimitive -> when {
                key == "amount" || key == "properties_food_amount" -> localizedAmount(value)
                key == "checked" -> when (value.booleanOrNull) {
                    true -> stringResource(Res.string.common_done)
                    false -> stringResource(Res.string.mutation_review_unchecked)
                    null -> unknown
                }
                key == "ignore_shopping" -> when (value.booleanOrNull) {
                    true -> stringResource(Res.string.mutation_review_on)
                    false -> stringResource(Res.string.mutation_review_off)
                    null -> unknown
                }
                else -> value.content.ifBlank { none }
            }
        }
        val suffix = if (key == "amount" && value != JsonNull && value != null) {
            reviewName(values["unit"])?.let { " $it" }.orEmpty()
        } else ""
        ReviewValue(formatted + suffix, label = stringResource(when (key) {
            "amount", "properties_food_amount" -> Res.string.common_amount
            "unit", "properties_food_unit" -> Res.string.common_unit
            "supermarket_category" -> Res.string.mutation_review_category
            "checked" -> Res.string.mutation_review_status
            "name" -> Res.string.common_name
            "food" -> Res.string.common_food
            "description" -> Res.string.common_description
            "plural_name" -> Res.string.mutation_review_plural_name
            "recipe" -> Res.string.common_recipe
            "base_unit" -> Res.string.mutation_review_base_unit
            "full_name" -> Res.string.mutation_review_full_name
            "url" -> Res.string.common_recipe_url
            "ignore_shopping" -> Res.string.mutation_review_ignore_shopping
            else -> Res.string.common_shopping_list
        }))
    }
}

private fun localizedAmount(value: JsonPrimitive): String {
    val number = value.doubleOrNull ?: return value.content
    val mantissa = value.content.substringBefore('e').substringBefore('E')
    val exponent = value.content.substring(mantissa.length).drop(1).toIntOrNull() ?: 0
    val scale = (mantissa.substringAfter('.', "").trimEnd('0').length - exponent).coerceIn(0, 16)
    return runCatching { HumanReadable.number(number, scale) }.getOrDefault(value.content)
}
