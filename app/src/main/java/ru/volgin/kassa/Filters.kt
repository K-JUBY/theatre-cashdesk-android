package ru.volgin.kassa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role as UiRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterButton(
    title: String,
    value: String?,
    modifier: Modifier,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (value == null) colors.outlineVariant else colors.primary),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (value == null) colors.surface else colors.primaryContainer,
            contentColor = if (value == null) colors.onSurface else colors.onPrimaryContainer,
        ),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        modifier = modifier.heightIn(min = 48.dp).semantics {
            contentDescription = if (value == null) title else "$title, $value"
        },
    ) {
        Text(value ?: title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        ExposedDropdownMenuDefaults.TrailingIcon(expanded = false)
    }
}

@Composable
internal fun HallFilter(
    halls: List<Hall>,
    selectedId: Long?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Long?) -> Unit,
) {
    val options = remember(halls) {
        halls.distinctBy { it.id }.sortedBy { it.name.lowercase(RuLocale) }
    }
    OptionFilter("Зал", "Все залы", options, options.find { it.id == selectedId },
        { it.name }, modifier.fillMaxWidth(), enabled) { onSelect(it?.id) }
}

@Composable
internal fun <T : Any> OptionFilter(
    title: String,
    all: String,
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    modifier: Modifier,
    enabled: Boolean,
    onSelect: (T?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilterButton(title, selected?.let(label), modifier, enabled && options.isNotEmpty()) { open = true }
    if (!open) return

    var query by rememberSaveable { mutableStateOf("") }
    val results = options.filter { label(it).contains(query.trim(), ignoreCase = true) }
    fun choose(item: T?) {
        open = false
        onSelect(item)
    }

    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(title) },
        text = {
            Column {
                if (options.size > 6) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        label = { Text("Поиск по названию") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OptionRow(all, selected == null) { choose(null) }
                HorizontalDivider()
                if (results.isEmpty()) Text("Ничего не найдено", Modifier.padding(vertical = 16.dp))
                key(query) {
                    LazyColumn(Modifier.heightIn(max = 320.dp)) {
                        items(results) { item ->
                            OptionRow(label(item), selected == item) { choose(item) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Отмена") } },
    )
}

@Composable
private fun OptionRow(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected, role = UiRole.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(vertical = 8.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DateFilter(
    dates: List<LocalDate>,
    selected: LocalDate?,
    modifier: Modifier,
    enabled: Boolean,
    onSelect: (LocalDate?) -> Unit,
) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilterButton("Дата", selected?.format(DayMonthFormatter)?.trimEnd('.'), modifier, enabled) { open = true }
    if (!open || dates.isEmpty()) return

    // DatePicker кодирует календарный день как полночь UTC, даже для московской афиши.
    fun LocalDate.midnight() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val available = remember(dates) {
        val days = dates.map { it.midnight() }.toSet()
        object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis in days
        }
    }
    val today = LocalDate.now(MoscowZone)
    val initial = selected ?: dates.firstOrNull { it >= today } ?: dates.last()
    val state = remember(dates, selected) {
        DatePickerState(
            locale = RuLocale,
            initialSelectedDateMillis = selected?.midnight(),
            initialDisplayedMonthMillis = initial.midnight(),
            yearRange = dates.first().year..dates.last().year,
            selectableDates = available,
        )
    }
    DatePickerDialog(
        onDismissRequest = { open = false },
        confirmButton = {
            TextButton(
                enabled = state.selectedDateMillis != null,
                onClick = {
                    onSelect(dates.first { it.midnight() == state.selectedDateMillis })
                    open = false
                }
            ) { Text("Выбрать") }
        },
        dismissButton = {
            TextButton(onClick = { open = false; onSelect(null) }) { Text("Все даты") }
            TextButton(onClick = { open = false }) { Text("Отмена") }
        },
    ) {
        DatePicker(state, title = null, headline = null, showModeToggle = false)
    }
}
