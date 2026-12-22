@file:OptIn(ExperimentalTime::class)

package de.kitshn.util

import androidx.compose.runtime.Composable
import kitshn.shared.generated.resources.Res
import kitshn.shared.generated.resources.common_day_after_tomorrow
import kitshn.shared.generated.resources.common_day_before_yesterday
import kitshn.shared.generated.resources.common_hour_short
import kitshn.shared.generated.resources.common_minute_min
import kitshn.shared.generated.resources.common_today
import kitshn.shared.generated.resources.common_tomorrow
import kitshn.shared.generated.resources.common_tomorrow_inline
import kitshn.shared.generated.resources.common_yesterday
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.format
import kotlinx.datetime.format.FormatStringsInDatetimeFormats
import kotlinx.datetime.format.byUnicodePattern
import kotlinx.datetime.toLocalDateTime
import org.jetbrains.compose.resources.stringResource
import kotlin.time.Clock
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

@OptIn(FormatStringsInDatetimeFormats::class)
fun String.parseTandoorDate(): LocalDate {
    if(this.length > 14) {
        return Instant.parse(this).toLocalDateTime(TimeZone.currentSystemDefault()).date
    }

    // legacy for version < 1.15.18
    return LocalDate.parse(this, LocalDate.Format { byUnicodePattern("yyyy-MM-dd") })
}

fun String.parseIsoTime(): LocalDateTime {
    return Instant.parse(this).toLocalDateTime(TimeZone.currentSystemDefault())
}

fun LocalDate.toStartOfDayString(): String {
    return this.atStartOfDayIn(TimeZone.currentSystemDefault())
        .toLocalDateTime(TimeZone.UTC)
        .format(LocalDateTime.Formats.ISO) + "Z"
}

fun Long.toLocalDate(
    timeZone: TimeZone = TimeZone.currentSystemDefault()
): LocalDate {
    return Instant.fromEpochMilliseconds(this)
        .toLocalDateTime(timeZone).date
}

enum class TimePrecision { NONE, SECONDS, MINUTES, HOURS, DAY, MONTH, YEAR}

/**
 * Provides a rounded date and time.
 */
fun getRoundedDateTime(
    precision: TimePrecision = TimePrecision.NONE,
    clock: Clock = Clock.System,
    timeZone: TimeZone = TimeZone.currentSystemDefault()
): LocalDateTime {
    val now = clock.now().toLocalDateTime(timeZone)

    return when (precision) {
        TimePrecision.NONE    -> now
        TimePrecision.SECONDS -> LocalDateTime(now.year, now.monthNumber, now.dayOfMonth, now.hour, now.minute, now.second)
        TimePrecision.MINUTES -> LocalDateTime(now.year, now.monthNumber, now.dayOfMonth, now.hour, now.minute)
        TimePrecision.HOURS   -> LocalDateTime(now.year, now.monthNumber, now.dayOfMonth, now.hour, 0)
        TimePrecision.DAY     -> LocalDateTime(now.year, now.monthNumber, now.dayOfMonth, 0, 0)
        TimePrecision.MONTH   -> LocalDateTime(now.year, now.monthNumber, 1, 0, 0)
        TimePrecision.YEAR    -> LocalDateTime(now.year, 1, 1, 0, 0)
    }
}

@Composable
expect fun LocalDate.format(pattern: String): String

@Composable
fun LocalDate.toHumanReadableDateLabel(): String {
    val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
    val diff = this.toEpochDays() - today.toEpochDays()

    var label = when(diff) {
        2L -> stringResource(Res.string.common_day_after_tomorrow)
        1L -> stringResource(Res.string.common_tomorrow)
        0L -> stringResource(Res.string.common_today)
        -1L -> stringResource(Res.string.common_yesterday)
        -2L -> stringResource(Res.string.common_day_before_yesterday)
        else -> { null }
    }

    if(label == "null") label = null

    return label ?: if(diff in 0L..6L) {
        this.format("EEEE")
    }else if(this.year == today.year) {
        this.format("EE, dd. MMM")
    } else {
        this.format("dd. MMMM yyyy")
    }
}

/**
 * Phrased for use inside a sentence (e.g. "until %s"): "18:30" for today, "tomorrow, 09:00",
 * then weekdays / dates. Avoids the capitalized standalone labels like "Morgen" / "Übermorgen".
 */
@Composable
fun Instant.toHumanReadableDateTimeLabel(): String {
    val timeZone = TimeZone.currentSystemDefault()
    val dateTime = toLocalDateTime(timeZone)
    val today = Clock.System.now().toLocalDateTime(timeZone).date

    val time = "${dateTime.hour.toString().padStart(2, '0')}:${dateTime.minute.toString().padStart(2, '0')}"
    val date = when(dateTime.date.toEpochDays() - today.toEpochDays()) {
        0L -> return time
        1L -> stringResource(Res.string.common_tomorrow_inline)
        in 2L..6L -> dateTime.date.format("EEEE")
        else -> dateTime.date.toHumanReadableDateLabel()
    }

    return "$date, $time"
}

@Composable
fun Int.formatDuration(): String {
    val components = mutableListOf<String>()
    if(this > 59) components.add("${this / 60} ${stringResource(Res.string.common_hour_short)}")
    (this % 60).takeIf { it > 0 }?.let {
        components.add("$it ${stringResource(Res.string.common_minute_min)}")
    }
    return components.joinToString(separator = " ")
}
