package ru.volgin.kassa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** Общий каркас диалога каталога с прокруткой, показом ошибки и блокировкой на время записи. */
@Composable
internal fun AdminFormDialog(
    title: String,
    busy: Boolean,
    error: String?,
    confirmEnabled: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            Text(text = title, fontFamily = FontFamily.Serif)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                content()
                error?.let { FormErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(enabled = confirmEnabled && !busy, onClick = onConfirm) {
                Text("Сохранить")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

@Composable
internal fun FormErrorText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error
    )
}

/** Диалог добавления или изменения жанра с проверкой названия. */
@Composable
internal fun GenreFormDialog(
    initial: Genre?,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Genre) -> Unit
) {
    val genreId = initial?.id ?: 0L
    var name by rememberSaveable(genreId) { mutableStateOf(initial?.name.orEmpty()) }
    var nameError by rememberSaveable(genreId) { mutableStateOf<String?>(null) }

    AdminFormDialog(
        title = if (initial == null) "Новый жанр" else "Изменить жанр",
        busy = busy,
        error = error,
        confirmEnabled = true,
        onDismiss = onDismiss,
        onConfirm = {
            if (error != null) clearError()
            val trimmed = name.trim()
            if (trimmed.isEmpty()) {
                nameError = "Введите название жанра"
            } else {
                onSave(Genre(id = genreId, name = trimmed))
            }
        }
    ) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                name = it
                nameError = null
                if (error != null) clearError()
            },
            label = { Text("Название") },
            enabled = !busy,
            singleLine = true,
            isError = nameError != null,
            supportingText = nameError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun <T> AdminDropdownField(
    label: String,
    selectedLabel: String,
    items: List<T>,
    itemLabel: (T) -> String,
    onSelect: (T) -> Unit,
    enabled: Boolean,
    error: String?
) {
    var expanded by remember { mutableStateOf(false) }

    ExposedDropdownMenuBox(
        expanded = expanded && enabled,
        onExpandedChange = { if (enabled) expanded = it }
    ) {
        OutlinedTextField(
            value = selectedLabel,
            onValueChange = {},
            readOnly = true,
            enabled = enabled,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded && enabled) },
            isError = error != null,
            supportingText = error?.let { msg -> { Text(msg) } },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable, enabled = enabled)
        )
        ExposedDropdownMenu(
            expanded = expanded && enabled,
            onDismissRequest = { expanded = false }
        ) {
            items.forEach { item ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = itemLabel(item),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    onClick = {
                        onSelect(item)
                        expanded = false
                    }
                )
            }
        }
    }
}
