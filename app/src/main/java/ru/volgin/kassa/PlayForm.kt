package ru.volgin.kassa

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

/** Диалог добавления или изменения спектакля с выбором жанра, длительности и возраста. */
@Composable
internal fun PlayFormDialog(
    initial: Play?,
    genres: List<Genre>,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (Play) -> Unit
) {
    val playId = initial?.id ?: 0L
    var title by rememberSaveable(playId) { mutableStateOf(initial?.title.orEmpty()) }
    var description by rememberSaveable(playId) { mutableStateOf(initial?.description.orEmpty()) }
    var genreId by rememberSaveable(playId) {
        mutableLongStateOf(initial?.genreId ?: genres.firstOrNull()?.id ?: 0L)
    }
    var durationText by rememberSaveable(playId) {
        mutableStateOf(initial?.duration?.toString() ?: "90")
    }
    var age by rememberSaveable(playId) {
        mutableIntStateOf(initial?.age?.takeIf { it in AgeRatings } ?: 0)
    }

    var titleError by rememberSaveable(playId) { mutableStateOf<String?>(null) }
    var genreError by rememberSaveable(playId) { mutableStateOf<String?>(null) }
    var durationError by rememberSaveable(playId) { mutableStateOf<String?>(null) }

    val selectedGenre = genres.find { it.id == genreId }
    val clearExternalError = { if (error != null) clearError() }

    AdminFormDialog(
        title = if (initial == null) "Новый спектакль" else "Изменить спектакль",
        busy = busy,
        error = error,
        confirmEnabled = genres.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = {
            clearExternalError()
            val trimmedTitle = title.trim()
            val duration = durationText.toIntOrNull()
            val validGenre = genres.any { it.id == genreId }

            titleError = if (trimmedTitle.isEmpty()) "Введите название спектакля" else null
            genreError = if (!validGenre) "Выберите жанр" else null
            durationError = if (duration == null || duration !in 1..MaxDurationMinutes) {
                "От 1 до $MaxDurationMinutes мин"
            } else null

            if (titleError == null && genreError == null && durationError == null && duration != null) {
                onSave(
                    Play(
                        id = playId,
                        title = trimmedTitle,
                        description = description.trim(),
                        genreId = genreId,
                        duration = duration,
                        age = age
                    )
                )
            }
        }
    ) {
        if (genres.isEmpty()) {
            FormErrorText("Сначала добавьте жанр на вкладке «Жанры».")
        }

        OutlinedTextField(
            value = title,
            onValueChange = {
                title = it
                titleError = null
                clearExternalError()
            },
            label = { Text("Название") },
            enabled = !busy,
            singleLine = true,
            isError = titleError != null,
            supportingText = titleError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )

        AdminDropdownField(
            label = "Жанр",
            selectedLabel = selectedGenre?.name.orEmpty(),
            items = genres,
            itemLabel = { it.name },
            onSelect = {
                genreId = it.id
                genreError = null
                clearExternalError()
            },
            enabled = !busy && genres.isNotEmpty(),
            error = genreError
        )

        OutlinedTextField(
            value = durationText,
            onValueChange = { value ->
                if (value.all { it.isDigit() }) {
                    durationText = value
                    durationError = null
                    clearExternalError()
                }
            },
            label = { Text("Длительность, мин") },
            enabled = !busy,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            isError = durationError != null,
            supportingText = durationError?.let { msg -> { Text(msg) } },
            modifier = Modifier.fillMaxWidth()
        )

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Возрастное ограничение",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AgeRatings.forEach { rating ->
                    ChoiceChip(
                        label = "$rating+",
                        selected = age == rating,
                        onClick = {
                            age = rating
                            clearExternalError()
                        },
                        enabled = !busy
                    )
                }
            }
        }

        OutlinedTextField(
            value = description,
            onValueChange = {
                description = it
                clearExternalError()
            },
            label = { Text("Описание") },
            enabled = !busy,
            minLines = 2,
            maxLines = 4,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
