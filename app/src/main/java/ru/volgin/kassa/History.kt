package ru.volgin.kassa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Экран истории покупок со списком оформленных билетов.
 *
 * @param receipts список заказов пользователя.
 * @param cashier `true`, если экран открыт в режиме продаж кассира.
 */
@Composable
fun History(receipts: List<Receipt>, cashier: Boolean = false) {
    var hallId by rememberSaveable { mutableStateOf<Long?>(null) }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (receipts.isEmpty()) {
            item(key = "empty_history") {
                EmptyState(
                    title = if (cashier) "Продаж пока нет" else "Купленных билетов пока нет",
                    subtitle = if (cashier) "Откройте кассу и нажмите «Новая продажа»."
                        else "После покупки места из афиши билеты появятся здесь."
                )
            }
        } else {
            item { HallFilter(receipts.map { it.show.hall }, hallId) { hallId = it } }
            items(receipts.filter { hallId == null || it.show.hall.id == hallId }, key = { it.id }) { receipt ->
                TicketCard(receipt = receipt)
            }
        }
    }
}


@Composable
private fun TicketCard(receipt: Receipt) {
    val startText = remember(receipt.show.startsAt) { formatFullDateTime(receipt.show.startsAt) }
    val colors = MaterialTheme.colorScheme
    val stubColor = colors.secondaryContainer.copy(alpha = 0.25f)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(colors.primary)
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ЗАКАЗ № ${receipt.id}",
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.sp,
                        color = colors.primary,
                        maxLines = 1,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = receipt.show.genre,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = receipt.show.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$startText МСК · ${receipt.show.hall.name}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            TicketPerforation(stubColor = stubColor)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(stubColor)
                    .padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    receipt.tickets.forEach { ticket ->
                        val muted = ticket.status != "SOLD"
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "Билет № ${ticket.id} · ${ticketStatus(ticket.status)}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Medium,
                                color = if (muted) colors.onSurfaceVariant else colors.onSurface
                            )
                            Text(
                                text = formatSeatFull(ticket.seat, receipt.show.hall.seatsPerRow),
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
                HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.45f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Итого",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant
                    )
                    Text(
                        text = formatPrice(receipt.total),
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 18.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary
                    )
                }
            }
        }
    }
}

@Composable
private fun TicketPerforation(stubColor: Color) {
    val backgroundColor = MaterialTheme.colorScheme.background
    val surfaceColor = MaterialTheme.colorScheme.surface
    val lineColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(14.dp)
    ) {
        val cy = size.height / 2f
        val notchRadius = 7.dp.toPx()
        drawRect(
            color = surfaceColor,
            topLeft = Offset.Zero,
            size = Size(size.width, cy)
        )
        drawRect(
            color = stubColor,
            topLeft = Offset(0f, cy),
            size = Size(size.width, size.height - cy)
        )
        drawLine(
            color = lineColor,
            start = Offset(notchRadius + 4.dp.toPx(), cy),
            end = Offset(size.width - notchRadius - 4.dp.toPx(), cy),
            strokeWidth = 1.dp.toPx(),
            pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(5.dp.toPx(), 4.dp.toPx()),
                0f
            )
        )
        drawCircle(color = backgroundColor, radius = notchRadius, center = Offset(0f, cy))
        drawCircle(color = backgroundColor, radius = notchRadius, center = Offset(size.width, cy))
    }
}
