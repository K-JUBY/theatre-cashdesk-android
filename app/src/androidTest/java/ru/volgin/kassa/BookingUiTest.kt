package ru.volgin.kassa

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.*
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.junit.Before
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test

class BookingUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Before fun start() {
        val app = compose.activity.application
        // Имя null создаёт отдельную базу в памяти на время каждого теста.
        val factory = viewModelFactory {
            initializer { BookingViewModel(app, BoxOffice(app, null)) }
        }
        val model = ViewModelProvider(compose.activity, factory)[BookingViewModel::class.java]
        compose.setContent { MaterialTheme(colorScheme = theaterColors) { Kassa(model) } }
        awaitText("Чайка")
    }

    @Test fun filtersSurviveBack() = with(compose) {
        onNodeWithContentDescription("Жанр").performClick()
        onNode(hasText("Комедия") and isSelectable()).performClick()
        onNodeWithText("Ревизор").performClick()
        awaitText("Выбор мест")
        onNodeWithContentDescription("Назад").performClick()
        awaitText("Дата")
        onNodeWithContentDescription("Жанр, Комедия").assertExists()
        onNodeWithText("Чайка").assertDoesNotExist()
    }


    @Test fun selectingAndRemovingSeatChangesPrice() = with(compose) {
        onAllNodesWithText("Чайка")[0].performClick()
        waitUntil(45000) { onAllNodesWithContentDescription("Ряд 1, место 1").fetchSemanticsNodes().isNotEmpty() }
        val seat = onNodeWithContentDescription("Ряд 1, место 1")
        onNodeWithText("Выберите места").assertIsNotEnabled()
        seat.performScrollTo().performClick()
        onNodeWithText("Войти для покупки").assertIsEnabled()
        onNodeWithText("Войти для покупки").performClick()
        signIn("demo", "viewer123")
        awaitText("Купить за 1200 ₽")
        onNodeWithText("Купить за 1200 ₽").performClick()
        onNodeWithText("Отмена").performClick()
        seat.performScrollTo().performClick()
        onNodeWithText("Выберите места").assertIsNotEnabled()
        seat.performClick()
        onNodeWithText("Купить за 1200 ₽").performClick()
        onNodeWithText("Подтвердить").performClick()
        awaitText("Итого")
        onNodeWithText("Ряд 1, место 1").assertExists()
        openTab("Афиша")
        openTab("Кабинет")
        openTab("Мои билеты")
        awaitText("Итого")
        openTab("Кабинет")
        onNodeWithText("Выйти").assertExists()
        Unit
    }

    @Test fun adminCanOpenAllSections() = with(compose) {
        awaitText("Чайка")
        openTab("Кабинет")
        signIn("admin", "admin123")
        awaitText("Управление")
        openTab("Управление")
        awaitText("Жанры")
        onNodeWithText("Спектакли").performClick()
        onNodeWithText("Добавить спектакль").assertExists()
        onNodeWithText("Показы").performClick()
        onNodeWithText("Добавить показ").performClick()
        onNodeWithText("1000").performTextReplacement("1710")
        onNodeWithText("Сохранить").performClick()
        awaitText("Показ пересекается с другим показом в зале.")
        onNodeWithText("Новый показ").assertExists()
        onNodeWithText("1710").assertExists()
        onNodeWithText("Отмена").performClick()
        onNodeWithText("Новый показ").assertDoesNotExist()
        onNodeWithText("Жанры").performClick()
        onNodeWithText("Добавить жанр").performClick()
        onNode(hasSetTextAction()).performTextInput("Авангард")
        onNodeWithText("Сохранить").performClick()
        awaitText("Авангард")
        waitUntil(10000) { onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isEmpty() }
        onNodeWithText("Авангард").assertExists()
        Unit
    }

    @Test fun registrationClearsLoginError() = with(compose) {
        openTab("Кабинет")
        signIn("demo", "wrongPassword")
        awaitText("Неверный логин или пароль.")
        onNodeWithText("Регистрация").performClick()
        onNodeWithText("Неверный логин или пароль.").assertDoesNotExist()
        onNodeWithText("Новый зритель").assertExists()
        Unit
    }

    @Test fun cashierSellsAndChecksTicket() = with(compose) {
        openTab("Кабинет")
        signIn("cashier", "cashier123")
        awaitText("Касса")
        openTab("Касса")
        awaitText("Новая продажа")
        onNodeWithText("Новая продажа").performClick()
        awaitText("Дата")
        onAllNodesWithText("Чайка")[0].performClick()
        awaitText("Выбор мест")
        onNodeWithContentDescription("Ряд 1, место 1").performScrollTo().performClick()
        onNodeWithText("Продать за 1200 ₽").performClick()
        onNodeWithText("Подтвердить").performClick()
        awaitText("Билет № 1 · Продан")
        openTab("Касса")
        awaitText("Найти билет")
        onNode(hasSetTextAction()).performTextInput("1")
        onNodeWithText("Найти билет").performClick()
        awaitText("Отметить проход")
        onNodeWithText("Отметить проход").performScrollTo().performClick()
        awaitText("Билет № 1 · Использован")
        onNodeWithText("Оформить возврат").assertDoesNotExist()
        Unit
    }

    @Test fun cashierRefundsOneTicketFromViewerOrder() = with(compose) {
        onAllNodesWithText("Чайка")[0].performClick()
        awaitText("Выбор мест")
        for (seat in 1..2) {
            onNodeWithContentDescription("Ряд 1, место $seat").performScrollTo().performClick()
        }
        onNodeWithText("Войти для покупки").performClick()
        signIn("demo", "viewer123")
        awaitText("Купить за 2400 ₽")
        onNodeWithText("Купить за 2400 ₽").performClick()
        onNodeWithText("Подтвердить").performClick()
        awaitText("Билет № 2 · Продан")
        openTab("Афиша")
        openTab("Кабинет")
        onNodeWithText("Выйти").performScrollTo().performClick()
        signIn("cashier", "cashier123")
        awaitText("Касса")
        openTab("Касса")
        awaitText("Найти билет")
        onNode(hasSetTextAction()).performTextInput("2")
        onNodeWithText("Найти билет").performClick()
        awaitText("Оформить возврат")
        onNodeWithText("Оформить возврат").performScrollTo().performClick()
        onNodeWithText("Вернуть 1200 ₽").performClick()
        awaitText("Билет № 2 · Возвращён")
        onNodeWithText("Отметить проход").assertDoesNotExist()
        openTab("Кабинет")
        onNodeWithText("Выйти").performScrollTo().performClick()
        signIn("demo", "viewer123")
        awaitText("Мои билеты")
        openTab("Мои билеты")
        awaitText("Билет № 2 · Возвращён")
        onNodeWithText("Билет № 1 · Продан").assertExists()
        onNodeWithText("1200 ₽").assertExists()
        Unit
    }

    @Test fun adminOpensManagementAndCanRevokeCashierAccess() = with(compose) {
        openTab("Кабинет")
        signIn("admin", "admin123")
        awaitText("Жанры")
        onNode(hasText("Управление") and isSelected()).assertExists()
        onNodeWithText("Афиша").assertDoesNotExist()
        openTab("Сотрудники")
        onNodeWithText("Снять роль").performClick()
        onNode(hasText("Снять роль") and hasAnyAncestor(isDialog())).performClick()
        awaitText("Кассиров пока нет")
        openTab("Кабинет")
        onNodeWithText("Выйти").performScrollTo().performClick()
        signIn("cashier", "cashier123")
        awaitText("Мои билеты")
        onNodeWithText("Касса").assertDoesNotExist()
        Unit
    }

    @Test fun adminCanPromoteViewer() = with(compose) {
        openTab("Кабинет")
        signIn("admin", "admin123")
        awaitText("Жанры")
        openTab("Сотрудники")
        onNodeWithText("Назначить кассира").performClick()
        onNode(hasSetTextAction()).performTextInput("dem")
        onNodeWithText("Логин: demo").performClick()
        onNodeWithText("Назначить").performClick()
        awaitText("Демозритель")
        openTab("Кабинет")
        onNodeWithText("Выйти").performScrollTo().performClick()
        signIn("demo", "viewer123")
        awaitText("Касса")
        openTab("Касса")
        onNodeWithText("Новая продажа").assertExists()
        Unit
    }

    @Test fun demoAccountsFillBothFieldsAndWaitForConfirmation() = with(compose) {
        openTab("Кабинет")
        onNodeWithText("Регистрация").performClick()
        val accounts = listOf(
            Triple("Зритель · demo", "demo", "Мои билеты"),
            Triple("Кассир · cashier", "cashier", "Касса"),
            Triple("Администратор · admin", "admin", "Управление"),
        )
        for ((label, login, action) in accounts) {
            onNodeWithText("Демоаккаунты").performScrollTo().performClick()
            onNodeWithText(label).performClick()
            onNodeWithText("Вход в аккаунт").assertExists()
            onNodeWithText(login).assertExists()
            onNodeWithText("Войти").assertIsEnabled().performScrollTo().performClick()
            awaitText(action)
            if (login == "admin") openTab("Кабинет")
            onNodeWithText("Выйти").performScrollTo().performClick()
        }
    }

    @Test fun combineHallGenreAndSelectLastSeat() = with(compose) {
        fun choose(filter: String, label: String) {
            onNodeWithContentDescription(filter).performClick()
            onNode(hasText(label) and isSelectable()).performScrollTo().performClick()
        }
        choose("Жанр", "Комедия")
        choose("Зал", "Малый зал")
        onNodeWithText("По выбранным фильтрам показов нет").assertExists()
        choose("Зал, Малый зал", "Большой зал")
        onNodeWithText("Ревизор").performScrollTo().performClick()
        awaitText("Выбор мест")
        // В широком зале на компактном экране схема прокручивается по двум осям,
        // а performScrollTo() прокручивает только ближайший scroll-контейнер.
        onNodeWithText("Свободно").performScrollTo()
        onNodeWithText("Ряд 6").performScrollTo()
        val lastSeat = onNodeWithContentDescription("Ряд 6, место 8")
        lastSeat.performScrollTo().assertIsDisplayed().performClick()
        lastSeat.assertIsSelected()
        onNodeWithText("р.6 м.8").assertExists()
        onNodeWithText("1000 ₽").assertExists()
        onNodeWithText("Войти для покупки").assertIsEnabled()
        onNodeWithContentDescription("Назад").performClick()
        awaitText("Дата")
        onNodeWithContentDescription("Зал, Большой зал").assertExists()
        onNodeWithText("Сбросить фильтры").performClick()
        onNodeWithContentDescription("Зал").assertExists()
        Unit
    }

    @Test fun adminCanCreateHall() = with(compose) {
        openTab("Кабинет")
        signIn("admin", "admin123")
        awaitText("Управление")
        openTab("Управление")
        awaitText("Залы")
        onNodeWithText("Залы").performScrollTo().performClick()
        onNodeWithText("Добавить зал").performClick()
        onAllNodes(hasSetTextAction())[0].performTextInput("Авансцена")
        onNodeWithText("Сохранить").performClick()
        awaitText("Авансцена")
        onNodeWithText("Показы").performClick()
        onNodeWithContentDescription("Зал").performScrollTo().performClick()
        onNode(hasText("Авансцена") and isSelectable()).performScrollTo().performClick()
        onNodeWithContentDescription("Зал, Авансцена").assertExists()
        Unit
    }

    @Test fun nestedLoginReturnsToSelectionWithoutBottomBar() = with(compose) {
        onNode(hasText("Афиша") and isSelected()).assertExists()
        onNode(hasText("Мои билеты") and isSelectable()).assertDoesNotExist()
        onAllNodesWithText("Чайка")[0].performClick()
        awaitText("Выбор мест")
        onNode(hasText("Кабинет") and isSelectable()).assertDoesNotExist()
        onNodeWithContentDescription("Ряд 1, место 1").performScrollTo().performClick()
        onNodeWithText("Войти для покупки").performClick()
        onNode(hasText("Афиша") and isSelectable()).assertDoesNotExist()
        onNodeWithContentDescription("Назад").performClick()
        onNodeWithText("Войти для покупки").assertIsEnabled()
        runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("Дата")
        onNode(hasText("Афиша") and isSelected()).assertExists()
        Unit
    }

    @Test fun cashierTabsDisappearOnLogout() = with(compose) {
        openTab("Кабинет")
        signIn("cashier", "cashier123")
        awaitText("Касса")
        openTab("Продажи")
        onNodeWithText("Продаж пока нет").assertExists()
        openTab("Касса")
        openTab("Афиша")
        openTab("Кабинет")
        onNodeWithText("Выйти").performScrollTo().performClick()
        onNodeWithText("Продажи").assertDoesNotExist()
        onNodeWithText("Касса").assertDoesNotExist()
        signIn("admin", "admin123")
        awaitText("Сотрудники")
        onNodeWithText("Касса").assertDoesNotExist()
        openTab("Управление")
        openTab("Сотрудники")
        runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        awaitText("Жанры")
        onNode(hasText("Управление") and isSelected()).assertExists()
        onNodeWithText("Афиша").assertDoesNotExist()
        Unit
    }

    private fun openTab(label: String) = with(compose) {
        val tab = hasText(label) and isSelectable()
        onNode(tab).performClick()
        waitUntil(10000) { onAllNodes(tab and isSelected()).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun signIn(login: String, password: String) = with(compose) {
        val fields = onAllNodes(hasSetTextAction())
        fields[0].performTextInput(login)
        fields[1].performTextInput(password)
        onNodeWithText("Войти").performScrollTo().performClick()
    }

    private fun awaitText(text: String) = with(compose) {
        waitUntil(45000) { onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    }
}
