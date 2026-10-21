package ru.volgin.kassa

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/**
 * Экран управления кассирами. Зрители доступны только в диалоге назначения.
 *
 * @param users список кассиров и зрителей, доступных для смены роли.
 * @param busy блокировка кнопок на время записи в базу.
 * @param onSetCashier обработчик изменения роли по идентификатору пользователя и флагу кассира.
 */
@Composable
fun StaffScreen(users: List<User>, busy: Boolean, onSetCashier: (Long, Boolean) -> Unit) {
    val cashiers = users.filter { it.cashier }
    var picking by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var pendingId by rememberSaveable { mutableStateOf<Long?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Button(
                onClick = { query = ""; picking = true },
                enabled = !busy,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text("Назначить кассира") }
        }
        if (cashiers.isEmpty()) {
            item { EmptyState("Кассиров пока нет", "Назначьте зрителя, чтобы открыть ему доступ к кассе.") }
        }
        items(cashiers, key = { it.id }) { cashier ->
            OutlinedCard(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(start = 16.dp, end = 6.dp, top = 14.dp, bottom = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    StaffName(cashier, Modifier.weight(1f))
                    TextButton(onClick = { pendingId = cashier.id }, enabled = !busy) {
                        Text("Снять роль", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    val pending = users.find { it.id == pendingId }
    if (pending != null) {
        val grant = !pending.cashier
        val action = if (grant) "получит доступ к кассе" else "снова станет зрителем и потеряет доступ к кассе"
        AlertDialog(
            onDismissRequest = { pendingId = null },
            title = { Text(if (grant) "Назначить кассиром?" else "Снять роль кассира?", fontFamily = FontFamily.Serif) },
            text = { Text("${pending.name} (${pending.login}) $action.") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    pendingId = null
                    picking = false
                    onSetCashier(pending.id, grant)
                }) { Text(if (grant) "Назначить" else "Снять роль") }
            },
            dismissButton = { TextButton(onClick = { pendingId = null }) { Text("Отмена") } },
        )
    } else if (picking) {
        ViewerPicker(
            viewers = users.filter { it.role == Role.VIEWER },
            query = query,
            onQuery = { query = it },
            onSelect = { pendingId = it.id },
            onDismiss = { picking = false },
        )
    }
}

@Composable
private fun StaffName(user: User, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(user.name, style = MaterialTheme.typography.titleMedium, fontFamily = FontFamily.Serif)
        Text("Логин: ${user.login}", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ViewerPicker(
    viewers: List<User>,
    query: String,
    onQuery: (String) -> Unit,
    onSelect: (User) -> Unit,
    onDismiss: () -> Unit,
) {
    val search = query.trim()
    val matches = viewers.filter {
        it.name.contains(search, ignoreCase = true) || it.login.contains(search, ignoreCase = true)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Выбрать зрителя", fontFamily = FontFamily.Serif) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQuery,
                    label = { Text("Поиск по имени или логину") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                when {
                    viewers.isEmpty() -> Text("Свободных зрителей нет")
                    matches.isEmpty() -> Text("Ничего не найдено")
                    else -> LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(matches, key = { it.id }) { viewer ->
                            Surface(onClick = { onSelect(viewer) }, color = MaterialTheme.colorScheme.surface) {
                                StaffName(viewer, Modifier.fillMaxWidth().padding(12.dp))
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
