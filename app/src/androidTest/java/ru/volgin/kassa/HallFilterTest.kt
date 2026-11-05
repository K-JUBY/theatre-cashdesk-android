package ru.volgin.kassa

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class HallFilterTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val large = Hall(2, "Большой зал", 6, 8)
    private val smallShow = Show(1, "Чайка", "Драма", "", 1800000000, 1200)
    private val largeShow = smallShow.copy(id = 2, title = "Ревизор", hall = large)

    private fun select(name: String) {
        compose.onNode(hasContentDescription("Зал", substring = true) and hasClickAction()).performScrollTo().performClick()
        compose.onNode(hasText(name) and isSelectable()).performClick()
    }

    @Test fun searchLongListsAndPickLastDayOfMonth() = with(compose) {
        val month = java.time.YearMonth.of(2030, 1)
        val shows = (1..31).map { day ->
            smallShow.copy(
                id = day.toLong(), title = "Спектакль №$day",
                startsAt = month.atDay(day).atTime(19, 0).atZone(MoscowZone).toEpochSecond(),
                hall = Hall(day.toLong(), "Площадка $day", 4, 5), genre = "Жанр $day",
            )
        }
        setContent { MaterialTheme { Poster(false, shows) {} } }
        onNodeWithContentDescription("Дата").performClick()
        onNode(hasText("31", substring = true) and isSelectable() and hasClickAction()).performClick()
        onNodeWithText("Выбрать").performClick()
        onNodeWithText("Спектакль №31").assertExists()
        onNodeWithText("Спектакль №1").assertDoesNotExist()
        for ((filter, name) in listOf("Зал" to "Площадка 31", "Жанр" to "Жанр 31")) {
            onNodeWithContentDescription(filter).performClick()
            onNode(hasSetTextAction()).performTextInput("НЕТ")
            onNodeWithText("Ничего не найдено").assertExists()
            onNode(hasSetTextAction()).performTextReplacement(name.uppercase())
            onNode(hasText(name) and isSelectable()).performClick()
            onNodeWithContentDescription("$filter, $name").assertExists()
        }
        onNodeWithText("Спектакль №31").assertExists()
        onNodeWithText("Сбросить фильтры").performClick()
        onNodeWithText("Спектакль №1").assertExists()
        Unit
    }

    @Test fun historyFiltersOrdersByHall() = with(compose) {
        val receipts = listOf(
            Receipt(1, smallShow, listOf(Ticket(1, 1, 1200, "SOLD"))),
            Receipt(2, largeShow, listOf(Ticket(2, 48, 1200, "USED"))),
        )
        setContent { MaterialTheme { History(receipts) } }
        select(large.name)
        onNodeWithText("Чайка").assertDoesNotExist()
        onNodeWithText("Ряд 6, место 8").assertExists()
        select(SmallHall.name)
        onNodeWithText("Ревизор").assertDoesNotExist()
        onNodeWithText("Ряд 1, место 1").assertExists()
        Unit
    }

    @Test fun deskUsesCapacityOfFilteredHall() = with(compose) {
        val data = listOf(smallShow, largeShow).map {
            Occupancy(it.id, it.title, it.startsAt, 2, 1, it.hall)
        }
        setContent { MaterialTheme { DeskScreen(null, data, false, {}, {}, {}, {}) } }
        select(large.name)
        onNodeWithText("Занято 2 из 48 · Прошли 1").assertExists()
        onNodeWithText("Занято 2 из 20 · Прошли 1").assertDoesNotExist()
        select("Все залы")
        onNodeWithText("Занято 2 из 20 · Прошли 1").assertExists()
        Unit
    }
}
