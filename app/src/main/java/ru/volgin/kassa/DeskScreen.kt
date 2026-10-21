package ru.volgin.kassa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant

internal fun ticketStatus(status: String) = when (status) {
    "SOLD" -> "Продан"
    "USED" -> "Использован"
    "REFUNDED" -> "Возвращён"
    else -> "Неизвестный статус"
}

/**
 * Экран рабочего места кассира: поиск билета по номеру, отметка прохода,
 * оформление возврата и список заполняемости залов.
 *
 * @param ticket найденный или только что обработанный билет либо `null`.
 * @param occupancy показатели заполняемости по каждому показу.
 * @param busy признак выполняемой операции с базой.
 * @param onFind обработчик поиска билета по номеру.
 * @param onAdmit обработчик отметки прохода по билету.
 * @param onRefund обработчик подтверждённого возврата билета.
 * @param onSale переход к афише для новой продажи.
 */
@Composable
fun DeskScreen(
    ticket: TicketInfo?,
    occupancy: List<Occupancy>,
    busy: Boolean,
    onFind: (Long) -> Unit,
    onAdmit: (Long) -> Unit,
    onRefund: (Long) -> Unit,
    onSale: () -> Unit,
) {
    var number by rememberSaveable { mutableStateOf("") }
    var hallId by rememberSaveable { mutableStateOf<Long?>(null) }
    val focus = LocalFocusManager.current
    val id = number.toLongOrNull()
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Button(onClick = onSale, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                Text("Новая продажа")
            }
        }
        item {
            OutlinedTextField(
                value = number,
                onValueChange = { if (it.length <= 19 && it.all(Char::isDigit)) number = it },
                label = { Text("Номер билета") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                enabled = !busy,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedButton(
                onClick = {
                    focus.clearFocus()
                    if (id != null) onFind(id)
                },
                enabled = !busy && id != null && id > 0,
                modifier = Modifier.fillMaxWidth()
            ) { Text("Найти билет") }
        }
        if (ticket != null && ticket.id == id) {
            item { TicketDetails(ticket, busy, onAdmit, onRefund) }
        }
        item { Text("Заполняемость зала", style = MaterialTheme.typography.titleLarge) }
        item { HallFilter(occupancy.map { it.hall }, hallId) { hallId = it } }
        items(occupancy.filter { hallId == null || it.hall.id == hallId }, key = { it.showId }) { show ->
            Column {
                Text("${show.title} · ${show.hall.name}", style = MaterialTheme.typography.titleMedium)
                Text("${formatFullDateTime(show.startsAt)} МСК")
                Text("Занято ${show.sold} из ${show.hall.capacity} · Прошли ${show.used}")
                HorizontalDivider(Modifier.padding(top = 12.dp))
            }
        }
    }
}

@Composable
private fun TicketDetails(ticket: TicketInfo, busy: Boolean, onAdmit: (Long) -> Unit, onRefund: (Long) -> Unit) {
    var refund by rememberSaveable(ticket.id) { mutableStateOf(false) }
    OutlinedCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Билет № ${ticket.id} · ${ticketStatus(ticket.status)}", style = MaterialTheme.typography.titleMedium)
            Text("${ticket.title} · ${ticket.hall.name}")
            Text("${formatFullDateTime(ticket.startsAt)} МСК")
            Text("${formatSeatFull(ticket.seat, ticket.hall.seatsPerRow)} · ${formatPrice(ticket.price)}")
            if (ticket.status == "SOLD") {
                Button(onClick = { onAdmit(ticket.id) }, enabled = !busy) { Text("Отметить проход") }
                if (Instant.now().epochSecond < ticket.startsAt) {
                    TextButton(onClick = { refund = true }, enabled = !busy) { Text("Оформить возврат") }
                }
            }
        }
    }
    if (refund) {
        AlertDialog(
            onDismissRequest = { refund = false },
            title = { Text("Вернуть билет № ${ticket.id}?") },
            text = { Text("${ticket.title}, ${formatSeatFull(ticket.seat, ticket.hall.seatsPerRow)}. Место снова поступит в продажу.") },
            confirmButton = {
                Button(onClick = { refund = false; onRefund(ticket.id) }, enabled = !busy) {
                    Text("Вернуть ${formatPrice(ticket.price)}")
                }
            },
            dismissButton = { TextButton(onClick = { refund = false }) { Text("Отмена") } }
        )
    }
}
