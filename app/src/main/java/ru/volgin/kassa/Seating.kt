package ru.volgin.kassa

import androidx.compose.ui.semantics.selected as semanticsSelected
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant

/**
 * Экран выбора мест в зале с подсчётом суммы и подтверждением покупки.
 *
 * @param show выбранный показ.
 * @param sold номера уже проданных мест (1..show.hall.capacity).
 * @param selected номера временно выбранных мест (1..show.hall.capacity).
 * @param onToggle обработчик выбора или снятия выбора места.
 * @param onBuy переход ко входу или оформление подтверждённого заказа.
 * @param schedule расписание выбранной постановки.
 * @param onShow переход на другой показ.
 * @param user текущий пользователь или null для гостя.
 * @param busy блокировка действий при записи заказа.
 */
@Composable
fun Seating(
    show: Show,
    sold: Set<Int>,
    selected: Set<Int>,
    onToggle: (Int) -> Unit,
    onBuy: () -> Unit,
    schedule: List<Show>,
    onShow: (Show) -> Unit,
    user: User?,
    busy: Boolean
) {
    val hall = show.hall
    val seatsPerRow = hall.seatsPerRow
    val isStarted = Instant.now().epochSecond >= show.startsAt
    val selectedSeats = remember(selected) { selected.sorted() }
    val total = ticketTotal(show.price, selectedSeats.size)
    val canChoose = !busy && !isStarted
    val canBuy = canChoose && selectedSeats.isNotEmpty()
    var confirming by rememberSaveable(show.id) { mutableStateOf(false) }
    if (confirming && canBuy) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text(if (user?.cashier == true) "Подтвердите продажу" else "Подтвердите покупку", fontFamily = FontFamily.Serif) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(show.title, fontWeight = FontWeight.SemiBold)
                    Text("${formatFullDateTime(show.startsAt)} МСК")
                    Text(hall.name)
                    selectedSeats.forEach { Text(formatSeatFull(it, seatsPerRow)) }
                    Text("Итого ${formatPrice(total)}", fontWeight = FontWeight.SemiBold)
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirming = false
                    onBuy()
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("Отмена") } }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            ShowDetails(show, schedule, isStarted, busy, onShow)
            SeatGrid(hall, sold, selected, canChoose, onToggle)
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        PurchaseBar(selectedSeats, seatsPerRow, total, user, canBuy) {
            if (user == null) onBuy() else confirming = true
        }
    }
}

@Composable
private fun ShowDetails(
    show: Show,
    schedule: List<Show>,
    isStarted: Boolean,
    busy: Boolean,
    onShow: (Show) -> Unit
) {
    val startText = remember(show.startsAt) { formatFullDateTime(show.startsAt) }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "${show.genre}, ${show.duration} мин, ${show.age}+",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            letterSpacing = 0.8.sp
        )
        Text(
            text = show.title,
            style = MaterialTheme.typography.headlineSmall,
            fontFamily = FontFamily.Serif,
            color = MaterialTheme.colorScheme.onBackground
        )
        Text(
            text = "$startText МСК, ${formatPrice(show.price)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = show.hall.name,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        if (show.description.isNotBlank()) {
            Text(
                text = show.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        }
    }

    if (schedule.size > 1) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            schedule.forEach { item ->
                ChoiceChip(
                    selected = item.id == show.id,
                    enabled = !busy,
                    onClick = { if (item.id != show.id) onShow(item) },
                    label = "${formatFullDateTime(item.startsAt)} · ${item.hall.name}"
                )
            }
        }
    }
    if (isStarted) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = "Продажа закрыта: показ уже начался",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@Composable
private fun SeatGrid(
    hall: Hall,
    sold: Set<Int>,
    selected: Set<Int>,
    enabled: Boolean,
    onToggle: (Int) -> Unit
) {
    val rows = hall.rows
    val seatsPerRow = hall.seatsPerRow
    if (rows <= 0 || seatsPerRow <= 0) return

    val horizontalScroll = rememberScrollState()
    LaunchedEffect(hall.id) { horizontalScroll.scrollTo(0) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .height(30.dp),
            shape = RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp, topStart = 4.dp, topEnd = 4.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = "СЦЕНА",
                    style = MaterialTheme.typography.labelSmall,
                    letterSpacing = 3.sp,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val rowLabelWidth = 56.dp
            val seatSpacing = 6.dp
            val rowSpacing = 10.dp
            val minSeatWidth = 44.dp
            val maxSeatWidth = 88.dp
            val seatHeight = 48.dp
            val maxCompactWidth = 520.dp

            val minSeatsWidth = minSeatWidth * seatsPerRow + seatSpacing * (seatsPerRow - 1)
            val contentMaxWidth = (maxWidth - rowLabelWidth - seatSpacing).coerceAtLeast(0.dp)
            val isWide = minSeatsWidth > contentMaxWidth
            val maxSeatsWidth = maxOf(
                minSeatsWidth,
                minOf(
                    maxCompactWidth - rowLabelWidth - seatSpacing,
                    maxSeatWidth * seatsPerRow + seatSpacing * (seatsPerRow - 1)
                )
            )
            val seatsAreaWidth = if (isWide) minSeatsWidth else minOf(contentMaxWidth, maxSeatsWidth)
            val seatWidth = if (isWide) {
                minSeatWidth
            } else {
                ((seatsAreaWidth - seatSpacing * (seatsPerRow - 1)) / seatsPerRow)
                    .coerceIn(minSeatWidth, maxSeatWidth)
            }

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = if (isWide) Modifier.fillMaxWidth() else Modifier,
                    horizontalArrangement = Arrangement.spacedBy(seatSpacing),
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.width(rowLabelWidth),
                        verticalArrangement = Arrangement.spacedBy(rowSpacing)
                    ) {
                        for (row in 0 until rows) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(seatHeight),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                Text(
                                    text = "Ряд ${row + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    Column(
                        modifier = if (isWide) {
                            Modifier.weight(1f).horizontalScroll(horizontalScroll)
                        } else {
                            Modifier
                        },
                        verticalArrangement = Arrangement.spacedBy(rowSpacing)
                    ) {
                        for (row in 0 until rows) {
                            Row(
                                modifier = Modifier.height(seatHeight),
                                horizontalArrangement = Arrangement.spacedBy(seatSpacing),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                for (col in 0 until seatsPerRow) {
                                    val seat = row * seatsPerRow + col + 1
                                    SeatButton(
                                        seat = seat,
                                        seatsPerRow = seatsPerRow,
                                        isSold = seat in sold,
                                        isSelected = seat in selected,
                                        enabled = enabled && seat !in sold,
                                        onClick = { onToggle(seat) },
                                        modifier = Modifier.width(seatWidth).height(seatHeight)
                                    )
                                }
                            }
                        }
                    }
                }

                if (isWide) {
                    Text(
                        text = "Листайте схему по горизонтали",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        SeatLegend()
    }
}

@Composable
private fun PurchaseBar(
    selectedSeats: List<Int>,
    seatsPerRow: Int,
    total: Int,
    user: User?,
    canBuy: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (selectedSeats.isEmpty()) {
                        "Выберите места в зале"
                    } else {
                        selectedSeats.joinToString(", ") { formatSeatShort(it, seatsPerRow) }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selectedSeats.isEmpty()) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 12.dp)
                )
                if (selectedSeats.isNotEmpty()) {
                    Text(
                        text = formatPrice(total),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Button(
                onClick = onClick,
                enabled = canBuy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
            ) {
                Text(
                    text = when {
                        selectedSeats.isEmpty() -> "Выберите места"
                        user == null -> "Войти для покупки"
                        user.cashier -> "Продать за ${formatPrice(total)}"
                        else -> "Купить за ${formatPrice(total)}"
                    },
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun SeatButton(
    seat: Int,
    seatsPerRow: Int,
    isSold: Boolean,
    isSelected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val seatShape = RoundedCornerShape(
        topStart = 12.dp,
        topEnd = 12.dp,
        bottomStart = 4.dp,
        bottomEnd = 4.dp
    )
    val containerColor = when {
        isSold -> MaterialTheme.colorScheme.surfaceVariant
        isSelected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.surface
    }
    val contentColor = when {
        isSold -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
        isSelected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val border = when {
        isSold -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        isSelected -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
    }

    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = seatShape,
        color = containerColor,
        border = border,
        modifier = modifier
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = formatSeatFull(seat, seatsPerRow)
                semanticsSelected = isSelected
            }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = seatInRow(seat, seatsPerRow).toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SeatLegend() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        LegendItem(
            label = "Свободно",
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
        )
        LegendItem(
            label = "Выбрано",
            color = MaterialTheme.colorScheme.primary,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
        )
        LegendItem(
            label = "Продано",
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
        )
    }
}

@Composable
private fun LegendItem(
    label: String,
    color: Color,
    border: BorderStroke
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Surface(
            modifier = Modifier.size(16.dp),
            shape = RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp, bottomStart = 2.dp, bottomEnd = 2.dp),
            color = color,
            border = border
        ) {}
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
