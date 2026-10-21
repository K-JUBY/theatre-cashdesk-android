package ru.volgin.kassa

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private enum class AdminTab(val title: String, val addLabel: String) {
    Genres("Жанры", "Добавить жанр"),
    Plays("Спектакли", "Добавить спектакль"),
    Slots("Показы", "Добавить показ"),
    Halls("Залы", "Добавить зал")
}

private data class PendingDelete(
    val label: String,
    val onConfirm: (Catalog) -> Unit
)

/**
 * Экран управления каталогом: вкладки жанров, спектаклей, показов и залов с добавлением,
 * редактированием и подтверждаемым удалением.
 *
 * @param data текущие жанры, спектакли, показы и залы.
 * @param busy блокирует действия на время операции с базой.
 * @param error сообщение об ошибке, отображаемое внутри открытого диалога.
 * @param saved счётчик успешных сохранений; при увеличении закрывает открытый диалог.
 * @param clearError сбрасывает текущую ошибку.
 * @param onSave запуск операции записи в [Catalog].
 */
@Composable
fun Admin(
    data: CatalogData,
    busy: Boolean,
    error: String?,
    saved: Int,
    clearError: () -> Unit,
    onSave: ((Catalog) -> Unit) -> Unit
) {
    var tab by rememberSaveable { mutableStateOf(AdminTab.Genres) }
    var editingTab by rememberSaveable { mutableStateOf<AdminTab?>(null) }
    var editingId by rememberSaveable { mutableLongStateOf(0L) }
    var deleteTab by rememberSaveable { mutableStateOf<AdminTab?>(null) }
    var deleteId by rememberSaveable { mutableLongStateOf(0L) }
    var selectedHallId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(data.halls) {
        if (selectedHallId != null && data.halls.none { it.id == selectedHallId }) {
            selectedHallId = null
        }
    }

    var handledSaved by rememberSaveable { mutableIntStateOf(saved) }
    LaunchedEffect(saved) {
        if (saved != handledSaved) {
            handledSaved = saved
            editingTab = null
            editingId = 0L
            deleteTab = null
            deleteId = 0L
        }
    }

    val resetError = { if (error != null) clearError() }
    val openForm = { targetTab: AdminTab, id: Long ->
        if (!busy) {
            resetError()
            editingId = id
            editingTab = targetTab
        }
    }
    val openDelete = { targetTab: AdminTab, id: Long ->
        if (!busy) {
            resetError()
            deleteId = id
            deleteTab = targetTab
        }
    }
    val closeForm = {
        if (!busy) {
            resetError()
            editingTab = null
            editingId = 0L
        }
    }
    val closeDelete = {
        if (!busy) {
            resetError()
            deleteTab = null
            deleteId = 0L
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        AdminTabRow(
            selectedTab = tab,
            enabled = !busy,
            onSelect = { tab = it }
        )

        AdminCatalogList(
            tab = tab,
            data = data,
            busy = busy,
            selectedHallId = selectedHallId,
            onSelectHall = { if (!busy) selectedHallId = it },
            onAdd = { openForm(tab, 0L) },
            onEdit = openForm,
            onDelete = openDelete
        )
    }

    AdminEditDialog(
        tab = editingTab,
        editingId = editingId,
        data = data,
        busy = busy,
        error = error,
        clearError = clearError,
        onDismiss = closeForm,
        onSave = onSave
    )

    AdminDeleteDialog(
        tab = deleteTab,
        deleteId = deleteId,
        data = data,
        busy = busy,
        error = error,
        onDismiss = closeDelete,
        onConfirm = onSave
    )
}

@Composable
private fun AdminTabRow(
    selectedTab: AdminTab,
    enabled: Boolean,
    onSelect: (AdminTab) -> Unit
) {
    PrimaryScrollableTabRow(
        selectedTabIndex = AdminTab.entries.indexOf(selectedTab),
        edgePadding = 8.dp,
        containerColor = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.primary
    ) {
        AdminTab.entries.forEach { item ->
            val selected = selectedTab == item
            Tab(
                selected = selected,
                enabled = enabled,
                onClick = { if (enabled) onSelect(item) },
                text = {
                    Text(
                        text = item.title,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false
                    )
                },
                selectedContentColor = MaterialTheme.colorScheme.primary,
                unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun AdminCatalogList(
    tab: AdminTab,
    data: CatalogData,
    busy: Boolean,
    selectedHallId: Long?,
    onSelectHall: (Long?) -> Unit,
    onAdd: () -> Unit,
    onEdit: (AdminTab, Long) -> Unit,
    onDelete: (AdminTab, Long) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "add_${tab.name}") {
            Button(
                onClick = onAdd,
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
            ) {
                Text(text = tab.addLabel, style = MaterialTheme.typography.labelLarge)
            }
        }

        when (tab) {
            AdminTab.Genres -> {
                if (data.genres.isEmpty()) {
                    item(key = "empty_genres") {
                        EmptyState(
                            title = "Жанров пока нет",
                            subtitle = "Добавьте первый жанр, чтобы создавать спектакли."
                        )
                    }
                } else {
                    items(data.genres, key = { "genre_${it.id}" }) { genre ->
                        GenreCard(
                            genre = genre,
                            busy = busy,
                            onEdit = { onEdit(AdminTab.Genres, genre.id) },
                            onDelete = { onDelete(AdminTab.Genres, genre.id) }
                        )
                    }
                }
            }

            AdminTab.Plays -> {
                if (data.plays.isEmpty()) {
                    item(key = "empty_plays") {
                        EmptyState(
                            title = "Спектаклей пока нет",
                            subtitle = "Добавьте постановку с жанром, длительностью и возрастом."
                        )
                    }
                } else {
                    items(data.plays, key = { "play_${it.id}" }) { play ->
                        PlayCard(
                            play = play,
                            genreName = data.genreById[play.genreId]?.name ?: "Без жанра",
                            busy = busy,
                            onEdit = { onEdit(AdminTab.Plays, play.id) },
                            onDelete = { onDelete(AdminTab.Plays, play.id) }
                        )
                    }
                }
            }

            AdminTab.Slots -> {
                if (data.slots.isEmpty()) {
                    item(key = "empty_slots") {
                        EmptyState(
                            title = "Показов пока нет",
                            subtitle = "Назначьте зал, дату, время по Москве и цену билета."
                        )
                    }
                } else {
                    if (data.halls.isNotEmpty()) {
                        item(key = "hall_filter") {
                            HallFilter(
                                halls = data.halls,
                                selectedId = selectedHallId,
                                enabled = !busy,
                                onSelect = onSelectHall
                            )
                        }
                    }
                    val visibleSlots = if (selectedHallId == null) {
                        data.slots
                    } else {
                        data.slots.filter { it.hallId == selectedHallId }
                    }
                    if (visibleSlots.isEmpty()) {
                        item(key = "empty_slots_filtered") {
                            EmptyState(
                                title = "В этом зале показов нет",
                                subtitle = "Выберите другой зал или добавьте показ."
                            )
                        }
                    } else {
                        items(visibleSlots, key = { "slot_${it.id}" }) { slot ->
                            SlotCard(
                                slot = slot,
                                play = data.playById[slot.playId],
                                hallName = data.hallById[slot.hallId]?.name ?: "Зал #${slot.hallId}",
                                busy = busy,
                                onEdit = { onEdit(AdminTab.Slots, slot.id) },
                                onDelete = {
                                    if (!slot.hasTickets) onDelete(AdminTab.Slots, slot.id)
                                }
                            )
                        }
                    }
                }
            }

            AdminTab.Halls -> {
                if (data.halls.isEmpty()) {
                    item(key = "empty_halls") {
                        EmptyState(
                            title = "Залов пока нет",
                            subtitle = "Добавьте зал с количеством рядов и мест в ряду."
                        )
                    }
                } else {
                    items(data.halls, key = { "hall_${it.id}" }) { hall ->
                        HallCard(
                            hall = hall,
                            busy = busy,
                            onEdit = { onEdit(AdminTab.Halls, hall.id) },
                            onDelete = { onDelete(AdminTab.Halls, hall.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AdminEditDialog(
    tab: AdminTab?,
    editingId: Long,
    data: CatalogData,
    busy: Boolean,
    error: String?,
    clearError: () -> Unit,
    onDismiss: () -> Unit,
    onSave: ((Catalog) -> Unit) -> Unit
) {
    when (tab) {
        AdminTab.Genres -> {
            val initial = if (editingId == 0L) null else data.genreById[editingId]
            if (editingId == 0L || initial != null) {
                GenreFormDialog(
                    initial = initial,
                    busy = busy,
                    error = error,
                    clearError = clearError,
                    onDismiss = onDismiss,
                    onSave = { item -> onSave { it.saveGenre(item) } }
                )
            }
        }

        AdminTab.Plays -> {
            val initial = if (editingId == 0L) null else data.playById[editingId]
            if (editingId == 0L || initial != null) {
                PlayFormDialog(
                    initial = initial,
                    genres = data.genres,
                    busy = busy,
                    error = error,
                    clearError = clearError,
                    onDismiss = onDismiss,
                    onSave = { item -> onSave { it.savePlay(item) } }
                )
            }
        }

        AdminTab.Slots -> {
            val initial = if (editingId == 0L) null else data.slotById[editingId]
            if (editingId == 0L || initial != null) {
                SlotFormDialog(
                    initial = initial,
                    plays = data.plays,
                    halls = data.halls,
                    busy = busy,
                    error = error,
                    clearError = clearError,
                    onDismiss = onDismiss,
                    onSave = { item -> onSave { it.saveSlot(item) } }
                )
            }
        }

        AdminTab.Halls -> {
            val initial = if (editingId == 0L) null else data.hallById[editingId]
            if (editingId == 0L || initial != null) {
                HallFormDialog(
                    initial = initial,
                    busy = busy,
                    error = error,
                    clearError = clearError,
                    onDismiss = onDismiss,
                    onSave = { item -> onSave { it.saveHall(item) } }
                )
            }
        }

        null -> Unit
    }
}

@Composable
private fun AdminDeleteDialog(
    tab: AdminTab?,
    deleteId: Long,
    data: CatalogData,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
    onConfirm: ((Catalog) -> Unit) -> Unit
) {
    val target = pendingDelete(tab, deleteId, data) ?: return

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(text = "Подтверждение", fontFamily = FontFamily.Serif)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(text = target.label, style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = "Это действие нельзя отменить.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                error?.let { FormErrorText(it) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = { onConfirm(target.onConfirm) },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Text("Удалить")
            }
        },
        dismissButton = {
            TextButton(enabled = !busy, onClick = onDismiss) {
                Text("Отмена")
            }
        }
    )
}

private fun pendingDelete(
    tab: AdminTab?,
    deleteId: Long,
    data: CatalogData,
): PendingDelete? = when (tab) {
    AdminTab.Genres -> data.genreById[deleteId]?.let { genre ->
        PendingDelete(
            label = "Удалить жанр «${genre.name}»?",
            onConfirm = { it.deleteGenre(genre.id) }
        )
    }

    AdminTab.Plays -> data.playById[deleteId]?.let { play ->
        PendingDelete(
            label = "Удалить спектакль «${play.title}»?",
            onConfirm = { it.deletePlay(play.id) }
        )
    }

    AdminTab.Slots -> data.slotById[deleteId]?.takeIf { !it.hasTickets }?.let { slot ->
        val playTitle = data.playById[slot.playId]?.title ?: "Показ"
        val whenText = formatFullDateTime(slot.startsAt)
        PendingDelete(
            label = "Удалить показ «$playTitle» ($whenText МСК)?",
            onConfirm = { it.deleteSlot(slot.id) }
        )
    }

    AdminTab.Halls -> data.hallById[deleteId]?.let { hall ->
        PendingDelete(
            label = "Удалить зал «${hall.name}»?",
            onConfirm = { it.deleteHall(hall.id) }
        )
    }

    null -> null
}
