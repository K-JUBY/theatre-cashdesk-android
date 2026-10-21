package ru.volgin.kassa

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate

/**
 * Экран афиши со списком показов и одновременной фильтрацией по жанру, дате и залу (время МСК).
 *
 * @param busy признак загрузки данных.
 * @param shows список доступных показов.
 * @param onOpen обработчик перехода к выбору мест для выбранного показа.
 */
@Composable
fun Poster(busy: Boolean, shows: List<Show>, onOpen: (Show) -> Unit) {
    var selectedGenre by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedDateIso by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedHallId by rememberSaveable { mutableStateOf<Long?>(null) }

    val genres = remember(shows) {
        shows.map { it.genre }.distinct().sorted()
    }
    val dates = remember(shows) {
        shows.map { showDate(it.startsAt) }.distinct().sorted()
    }
    val halls = remember(shows) {
        shows.map { it.hall }.distinctBy { it.id }.sortedWith(compareBy({ it.name }, { it.id }))
    }
    LaunchedEffect(genres, dates, halls) {
        if (genres.none { it == selectedGenre }) selectedGenre = null
        if (dates.none { it.toString() == selectedDateIso }) selectedDateIso = null
        if (halls.none { it.id == selectedHallId }) selectedHallId = null
    }
    val filteredShows = remember(shows, selectedGenre, selectedDateIso, selectedHallId) {
        val selectedDate = selectedDateIso?.let(LocalDate::parse)
        shows.filter { show ->
            (selectedGenre == null || show.genre == selectedGenre) &&
                (selectedDate == null || showDate(show.startsAt) == selectedDate) &&
                (selectedHallId == null || show.hall.id == selectedHallId)
        }.sortedBy { it.startsAt }
    }
    val hasActiveFilter = selectedGenre != null || selectedDateIso != null || selectedHallId != null
    val listState = rememberLazyListState()
    val resetFilters = {
        listState.requestScrollToItem(0)
        selectedGenre = null
        selectedDateIso = null
        selectedHallId = null
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (shows.isNotEmpty()) {
            stickyHeader(key = "filters") {
                PosterFilters(
                    enabled = !busy,
                    genres = genres,
                    dates = dates,
                    halls = halls,
                    selectedGenre = selectedGenre,
                    selectedDateIso = selectedDateIso,
                    selectedHallId = selectedHallId,
                    filteredCount = filteredShows.size,
                    showReset = hasActiveFilter && filteredShows.isNotEmpty(),
                    onGenreChange = { selectedGenre = it; listState.requestScrollToItem(0) },
                    onDateChange = { selectedDateIso = it; listState.requestScrollToItem(0) },
                    onHallChange = { selectedHallId = it; listState.requestScrollToItem(0) },
                    onReset = resetFilters
                )
            }
        }

        if (shows.isEmpty()) {
            item(key = "empty_all") {
                EmptyState(
                    title = "Показов пока нет",
                    subtitle = "Загляните позже — афиша обновится."
                )
            }
        } else if (filteredShows.isEmpty()) {
            item(key = "empty_filtered") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 40.dp, horizontal = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "По выбранным фильтрам показов нет",
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )
                    if (hasActiveFilter) {
                        OutlinedButton(
                            enabled = !busy,
                            onClick = resetFilters
                        ) {
                            Text("Сбросить фильтры")
                        }
                    }
                }
            }
        } else {
            items(filteredShows, key = { it.id }) { show ->
                ShowPosterCard(show = show, enabled = !busy, onClick = { onOpen(show) })
            }
        }
    }
}

@Composable
private fun PosterFilters(
    enabled: Boolean,
    genres: List<String>,
    dates: List<LocalDate>,
    halls: List<Hall>,
    selectedGenre: String?,
    selectedDateIso: String?,
    selectedHallId: Long?,
    filteredCount: Int,
    showReset: Boolean,
    onGenreChange: (String?) -> Unit,
    onDateChange: (String?) -> Unit,
    onHallChange: (Long?) -> Unit,
    onReset: () -> Unit
) {
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            DateFilter(dates, selectedDateIso?.let(LocalDate::parse), Modifier.weight(1f), enabled) {
                onDateChange(it?.toString())
            }
            OptionFilter("Жанр", "Все жанры", genres, selectedGenre, { it },
                Modifier.weight(1f), enabled, onGenreChange)
            HallFilter(halls, selectedHallId, Modifier.weight(1.2f), enabled, onHallChange)
        }
        if (showReset) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Найдено: $filteredCount",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(
                    enabled = enabled,
                    onClick = onReset,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.heightIn(min = 32.dp)
                ) {
                    Text(
                        text = "Сбросить фильтры",
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }
    }
}

@Composable
private fun ShowPosterCard(show: Show, enabled: Boolean, onClick: () -> Unit) {
    val dateTime = remember(show.startsAt) { showDateTime(show.startsAt) }
    val day = dateTime.dayOfMonth.toString()
    val month = dateTime.format(MonthShortFormatter).trimEnd('.').uppercase(RuLocale)
    val weekday = dateTime.format(WeekdayShortFormatter).trimEnd('.').lowercase(RuLocale)
    val time = dateTime.format(TimeFormatter)
    val colors = MaterialTheme.colorScheme

    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(68.dp)
                    .fillMaxHeight()
                    .background(colors.secondaryContainer.copy(alpha = 0.25f))
                    .padding(horizontal = 4.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = day,
                        fontSize = 26.sp,
                        lineHeight = 28.sp,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.primary
                    )
                    Text(
                        text = "$month, $weekday",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = time,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(vertical = 10.dp)
                    .width(1.dp)
                    .background(colors.outlineVariant.copy(alpha = 0.55f))
            )

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = show.genre,
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 0.6.sp,
                        color = colors.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "·",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                    Text(
                        text = show.hall.name,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = show.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 18.sp,
                    lineHeight = 22.sp,
                    fontFamily = FontFamily.Serif,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (show.description.isNotBlank()) {
                    Text(
                        text = show.description,
                        style = MaterialTheme.typography.bodySmall,
                        lineHeight = 16.sp,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = formatPrice(show.price),
                        style = MaterialTheme.typography.titleMedium,
                        fontFamily = FontFamily.Serif,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )
                    Text(
                        text = "Выбрать места",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = colors.primary
                    )
                }
            }
        }
    }
}
