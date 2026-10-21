package ru.volgin.kassa

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType

/** Диалог добавления или изменения зала с проверкой названия, рядов и мест в ряду. */
@Composable
internal fun HallFormDialog(
    initial: Hall?,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Hall) -> Unit
) {
    val hallId = initial?.id ?: 0L
    var name by rememberSaveable(hallId) { mutableStateOf(initial?.name.orEmpty()) }
    var rowsText by rememberSaveable(hallId) { mutableStateOf(initial?.rows?.toString() ?: "4") }
    var seatsPerRowText by rememberSaveable(hallId) {
        mutableStateOf(initial?.seatsPerRow?.toString() ?: "5")
    }

    var nameError by rememberSaveable(hallId) { mutableStateOf<String?>(null) }
    var rowsError by rememberSaveable(hallId) { mutableStateOf<String?>(null) }
    var seatsPerRowError by rememberSaveable(hallId) { mutableStateOf<String?>(null) }

    val clearExternalError = { if (error != null) clearError() }
    val parsedRows = rowsText.toIntOrNull()?.takeIf { it in 1..MaxRows }
    val parsedSeatsPerRow = seatsPerRowText.toIntOrNull()?.takeIf { it in 1..MaxSeatsPerRow }

    AdminFormDialog(
        title = if (initial == null) "Новый зал" else "Изменить зал",
        busy = busy,
        error = error,
        confirmEnabled = true,
        onDismiss = onDismiss,
        onConfirm = {
            clearExternalError()
            val trimmedName = name.trim()
            val rows = rowsText.toIntOrNull()
            val seatsPerRow = seatsPerRowText.toIntOrNull()

            nameError = if (trimmedName.isEmpty()) "Введите название зала" else null
            rowsError = if (rows == null || rows !in 1..MaxRows) "От 1 до $MaxRows" else null
            seatsPerRowError = if (seatsPerRow == null || seatsPerRow !in 1..MaxSeatsPerRow) {
                "От 1 до $MaxSeatsPerRow"
            } else null

            if (nameError == null && rowsError == null && seatsPerRowError == null &&
                rows != null && seatsPerRow != null
            ) {
                onSave(
                    Hall(
                        id = hallId,
                        name = trimmedName,
                        rows = rows,
                        seatsPerRow = seatsPerRow
                    )
                )
            }
        }
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                nameError = null
                clearExternalError()
            },
            label = { Text("Название") },
            enabled = !busy,
            singleLine = true,
            isError = nameError != null,
            supportingText = nameError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = rowsText,
            onValueChange = { value ->
                if (value.all { it.isDigit() }) {
                    rowsText = value
                    rowsError = null
                    clearExternalError()
                }
            },
            label = { Text("Рядов") },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = rowsError != null,
            supportingText = rowsError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )

        OutlinedTextField(
            value = seatsPerRowText,
            onValueChange = { value ->
                if (value.all { it.isDigit() }) {
                    seatsPerRowText = value
                    seatsPerRowError = null
                    clearExternalError()
                }
            },
            label = { Text("Мест в ряду") },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = seatsPerRowError != null,
            supportingText = seatsPerRowError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )

        if (parsedRows != null && parsedSeatsPerRow != null) {
            Text(
                text = "Вместимость: ${parsedRows * parsedSeatsPerRow} мест",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
