package ru.volgin.kassa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

private val SlotDateInputFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("dd.MM.yyyy", RuLocale)

private const val PastDateTimeMessage = "Выберите дату и время позже текущих (МСК)"

/**
 * Диалог добавления или изменения показа с выбором спектакля, зала, будущей даты и времени (МСК)
 * и цены. Для показов с проданными билетами доступна только смена цены.
 */
@Composable
internal fun SlotFormDialog(
    initial: Slot?,
    plays: List<Play>,
    halls: List<Hall>,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Slot) -> Unit
) {
    val slotId = initial?.id ?: 0L
    val hasTickets = initial?.hasTickets == true
    val defaultHallId = halls.find { it.id == 1L }?.id ?: halls.firstOrNull()?.id ?: 1L
    val defaultDateTime = remember(slotId, initial?.startsAt) {
        if (initial != null) {
            showDateTime(initial.startsAt)
        } else {
            val tomorrow = ZonedDateTime.now(MoscowZone).toLocalDate().plusDays(1)
            LocalDateTime.of(tomorrow, LocalTime.of(19, 0)).atZone(MoscowZone)
        }
    }

    var playId by rememberSaveable(slotId) {
        mutableLongStateOf(initial?.playId ?: plays.firstOrNull()?.id ?: 0L)
    }
    var hallId by rememberSaveable(slotId) {
        mutableLongStateOf(initial?.hallId ?: defaultHallId)
    }
    var dateIso by rememberSaveable(slotId) {
        mutableStateOf(defaultDateTime.toLocalDate().toString())
    }
    var hour by rememberSaveable(slotId) { mutableIntStateOf(defaultDateTime.hour) }
    var minute by rememberSaveable(slotId) { mutableIntStateOf(defaultDateTime.minute) }
    var priceText by rememberSaveable(slotId) {
        mutableStateOf(initial?.price?.toString() ?: "1000")
    }

    var playError by rememberSaveable(slotId) { mutableStateOf<String?>(null) }
    var hallError by rememberSaveable(slotId) { mutableStateOf<String?>(null) }
    var dateTimeError by rememberSaveable(slotId) { mutableStateOf<String?>(null) }
    var priceError by rememberSaveable(slotId) { mutableStateOf<String?>(null) }

    var showDatePicker by rememberSaveable(slotId) { mutableStateOf(false) }
    var showTimePicker by rememberSaveable(slotId) { mutableStateOf(false) }

    val selectedPlay = plays.find { it.id == playId }
    val selectedHall = halls.find { it.id == hallId }
    val selectedDate = remember(dateIso) { LocalDate.parse(dateIso) }
    val selectedTime = remember(hour, minute) { LocalTime.of(hour, minute) }
    val clearExternalError = { if (error != null) clearError() }

    AdminFormDialog(
        title = if (initial == null) "Новый показ" else "Изменить показ",
        busy = busy,
        error = error,
        confirmEnabled = hasTickets || (plays.isNotEmpty() && halls.isNotEmpty()),
        onDismiss = onDismiss,
        onConfirm = {
            clearExternalError()
            val price = priceText.toIntOrNull()
            val validPlay = hasTickets || plays.any { it.id == playId }
            val validHall = hasTickets || halls.any { it.id == hallId }
            val startsAt = if (hasTickets) {
                initial.startsAt
            } else {
                slotEpochSecond(selectedDate, selectedTime)
            }

            playError = if (!validPlay) "Выберите спектакль" else null
            hallError = if (!validHall) "Выберите зал" else null
            dateTimeError = if (!hasTickets && isInPast(startsAt)) PastDateTimeMessage else null
            priceError = if (price == null || price !in 1..MaxPriceRubles) {
                "От 1 до $MaxPriceRubles ₽"
            } else null

            if (playError == null && hallError == null && dateTimeError == null && priceError == null && price != null) {
                val updated = if (initial != null) {
                    initial.copy(
                        playId = if (hasTickets) initial.playId else playId,
                        startsAt = startsAt,
                        price = price,
                        hallId = if (hasTickets) initial.hallId else hallId
                    )
                } else {
                    Slot(
                        id = 0L,
                        playId = playId,
                        startsAt = startsAt,
                        price = price,
                        hallId = hallId
                    )
                }
                onSave(updated)
            }
        }
    ) {
        if (hasTickets) {
            Text(
                text = "На показ уже проданы билеты: можно изменить только цену.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            if (plays.isEmpty()) {
                FormErrorText("Сначала добавьте спектакль на вкладке «Спектакли».")
            }
            if (halls.isEmpty()) {
                FormErrorText("Сначала добавьте зал на вкладке «Залы».")
            }
        }

        AdminDropdownField(
            label = "Спектакль",
            selectedLabel = selectedPlay?.title.orEmpty(),
            items = plays,
            itemLabel = { "${it.title} (${it.duration} мин, ${it.age}+)" },
            onSelect = {
                playId = it.id
                playError = null
                clearExternalError()
            },
            enabled = !busy && !hasTickets && plays.isNotEmpty(),
            error = playError
        )

        AdminDropdownField(
            label = "Зал",
            selectedLabel = selectedHall?.name.orEmpty(),
            items = halls,
            itemLabel = { "${it.name} (${it.capacity} мест)" },
            onSelect = {
                hallId = it.id
                hallError = null
                clearExternalError()
            },
            enabled = !busy && !hasTickets && halls.isNotEmpty(),
            error = hallError
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Дата и время (МСК)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showDatePicker = true },
                    enabled = !busy && !hasTickets,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1.35f).heightIn(min = 44.dp)
                ) {
                    Text(
                        text = selectedDate.format(SlotDateInputFormatter),
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    enabled = !busy && !hasTickets,
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                ) {
                    Text(
                        text = selectedTime.format(TimeFormatter),
                        maxLines = 1
                    )
                }
            }
            dateTimeError?.let { FormErrorText(it) }
        }

        OutlinedTextField(
            value = priceText,
            onValueChange = { value ->
                if (value.all { it.isDigit() }) {
                    priceText = value
                    priceError = null
                    clearExternalError()
                }
            },
            label = { Text("Цена, ₽") },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = priceError != null,
            supportingText = priceError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )
    }

    if (showDatePicker && !busy && !hasTickets) {
        DatePickerModal(
            initialDate = selectedDate,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                dateIso = picked.toString()
                dateTimeError = if (isInPast(slotEpochSecond(picked, selectedTime))) {
                    PastDateTimeMessage
                } else null
                clearExternalError()
                showDatePicker = false
            }
        )
    }

    if (showTimePicker && !busy && !hasTickets) {
        TimePickerModal(
            initialTime = selectedTime,
            selectedDate = selectedDate,
            onDismiss = { showTimePicker = false },
            onConfirm = { picked ->
                hour = picked.hour
                minute = picked.minute
                dateTimeError = null
                clearExternalError()
                showTimePicker = false
            }
        )
    }
}

private fun slotEpochSecond(date: LocalDate, time: LocalTime): Long =
    LocalDateTime.of(date, time).atZone(MoscowZone).toEpochSecond()

private fun isInPast(epochSecond: Long): Boolean =
    epochSecond <= Instant.now().epochSecond

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DatePickerModal(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit
) {
    // DatePickerState работает с полночью UTC, поэтому переводим дату через ZoneOffset.UTC.
    val todayMsk = remember { ZonedDateTime.now(MoscowZone).toLocalDate() }
    val minMillis = remember(todayMsk) {
        todayMsk.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }
    val initialMillis = remember(initialDate, minMillis) {
        maxOf(initialDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), minMillis)
    }
    val selectableDates = remember(todayMsk, minMillis) {
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long): Boolean = utcTimeMillis >= minMillis
            override fun isSelectableYear(year: Int): Boolean = year >= todayMsk.year
        }
    }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initialMillis,
        selectableDates = selectableDates
    )
    val selectedMillis = state.selectedDateMillis

    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = selectedMillis != null && selectedMillis >= minMillis,
                onClick = {
                    selectedMillis?.let { millis ->
                        val picked = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
                        onConfirm(picked)
                    }
                }
            ) {
                Text("Выбрать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    ) {
        DatePicker(state = state)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimePickerModal(
    initialTime: LocalTime,
    selectedDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalTime) -> Unit
) {
    val state = rememberTimePickerState(
        initialHour = initialTime.hour,
        initialMinute = initialTime.minute,
        is24Hour = true
    )
    val pickedTime = LocalTime.of(state.hour, state.minute)
    val pastSelection = isInPast(slotEpochSecond(selectedDate, pickedTime))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Время показа (МСК)", fontFamily = FontFamily.Serif) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TimePicker(state = state)
                if (pastSelection) {
                    FormErrorText("Выберите время позже текущего (МСК)")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !pastSelection,
                onClick = { onConfirm(pickedTime) }
            ) {
                Text("Выбрать")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Отмена") }
        }
    )
}
