package ru.volgin.kassa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal val RuLocale: Locale = Locale.forLanguageTag("ru-RU")

internal val MonthShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM", RuLocale)
internal val WeekdayShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EE", RuLocale)
internal val DayMonthFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", RuLocale)
internal val TimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", RuLocale)
internal val FullDateTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM, HH:mm", RuLocale)


@Composable
internal fun EmptyState(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 48.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Serif,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

internal fun showDateTime(epochSeconds: Long): ZonedDateTime =
    Instant.ofEpochSecond(epochSeconds).atZone(MoscowZone)

internal fun showDate(epochSeconds: Long): LocalDate =
    showDateTime(epochSeconds).toLocalDate()

internal fun formatFullDateTime(epochSeconds: Long): String =
    showDateTime(epochSeconds).format(FullDateTimeFormatter)

internal fun seatRow(seat: Int, seatsPerRow: Int = 5): Int = (seat - 1) / seatsPerRow + 1

internal fun seatInRow(seat: Int, seatsPerRow: Int = 5): Int = (seat - 1) % seatsPerRow + 1

internal fun formatSeatShort(seat: Int, seatsPerRow: Int = 5): String =
    "р.${seatRow(seat, seatsPerRow)} м.${seatInRow(seat, seatsPerRow)}"

internal fun formatSeatFull(seat: Int, seatsPerRow: Int = 5): String =
    "Ряд ${seatRow(seat, seatsPerRow)}, место ${seatInRow(seat, seatsPerRow)}"

internal fun formatPrice(amount: Int): String = "$amount ₽"

@Composable
internal fun ChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surface
    }
    val contentColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .alpha(if (enabled) 1f else 0.55f)
            .heightIn(min = 36.dp)
            .semantics { semanticsSelected = selected }
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
