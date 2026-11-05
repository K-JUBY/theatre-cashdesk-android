package ru.volgin.kassa

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Тесты ролей, `seedCashier` и интерфейса [StaffScreen].
 */
@RunWith(AndroidJUnit4::class)
class UsersTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var targetContext: Context
    private lateinit var testDbName: String
    private lateinit var dbHelper: TestUsersDbHelper
    private lateinit var db: SQLiteDatabase
    private lateinit var accounts: Accounts

    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        testDbName = "users-test-${UUID.randomUUID()}.db"
        dbHelper = TestUsersDbHelper(targetContext, testDbName)
        db = dbHelper.writableDatabase
        accounts = Accounts(db)
    }

    @After
    fun tearDown() {
        dbHelper.close()
        targetContext.deleteDatabase(testDbName)
    }

    @Test
    fun roleTitlesAndUserFlagsMatchExpectedValues() {
        assertEquals("Зритель", Role.VIEWER.title)
        assertEquals("Кассир", Role.CASHIER.title)
        assertEquals("Администратор", Role.ADMIN.title)

        val viewer = User(1L, "viewer", "Зритель", Role.VIEWER)
        assertFalse(viewer.admin)
        assertFalse(viewer.cashier)

        val cashier = User(2L, "cashier", "Кассир", Role.CASHIER)
        assertFalse(cashier.admin)
        assertTrue(cashier.cashier)

        val admin = User(3L, "admin", "Администратор", Role.ADMIN)
        assertTrue(admin.admin)
        assertFalse(admin.cashier)
    }

    @Test
    fun seedCashierCreatesCashierAndIsIdempotentWithoutOverwriting() {
        Accounts.seedCashier(db)

        val cashier = accounts.login("cashier", "cashier123")
        assertEquals("cashier", cashier.login)
        assertEquals("Кассир", cashier.name)
        assertEquals(Role.CASHIER, cashier.role)
        assertTrue(cashier.cashier)
        assertFalse(cashier.admin)

        accounts.rename(cashier.id, "Старший кассир")

        Accounts.seedCashier(db)

        val cashiers = queryCashiers()
        assertEquals(listOf("cashier" to "Старший кассир"), cashiers)
    }

    @Test
    fun seedCashierUsesAnotherLoginWhenCashierLoginIsTaken() {
        val existingViewer = accounts.register("Cashier", "Игорь", "viewerpass")

        Accounts.seedCashier(db)
        Accounts.seedCashier(db)

        val stillViewer = accounts.login("cashier", "viewerpass")
        assertEquals(existingViewer.id, stillViewer.id)
        assertEquals(Role.VIEWER, stillViewer.role)
        assertEquals("Игорь", stillViewer.name)

        val cashiers = queryCashiers()
        assertEquals(1, cashiers.size)
        val (seededLogin, _) = cashiers.single()
        assertEquals("cashier2", seededLogin)
        assertEquals(seededLogin, accounts.login("cashier2", "cashier123").login)
    }

    @Test
    fun staffScreenShowsOnlyCashiersAndRevokesWithConfirmation() = with(compose) {
        val calls = mutableListOf<Pair<Long, Boolean>>()
        val cashier = User(1L, "anna", "Анна Смирнова", Role.CASHIER)
        val viewer = User(2L, "ivan", "Иван Петров", Role.VIEWER)
        val admin = User(3L, "admin", "Администратор", Role.ADMIN)

        setContent {
            MaterialTheme(colorScheme = theaterColors) {
                StaffScreen(
                    users = listOf(cashier, viewer, admin),
                    busy = false,
                    onSetCashier = { id, isCashier -> calls.add(id to isCashier) },
                )
            }
        }

        onNodeWithText("Анна Смирнова").assertExists()
        onNodeWithText("Логин: anna").assertExists()
        onNodeWithText("Иван Петров").assertDoesNotExist()
        onNodeWithText("Администратор").assertDoesNotExist()

        onNodeWithText("Снять роль").performClick()
        onNodeWithText("Снять роль кассира?").assertExists()
        onNodeWithText("Отмена").performClick()
        assertTrue(calls.isEmpty())

        onNodeWithText("Снять роль").performClick()
        onNode(hasText("Снять роль") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf(cashier.id to false), calls)
    }

    @Test
    fun staffScreenPickerSearchesByNameAndLoginAndConfirmsAssignment() = with(compose) {
        val calls = mutableListOf<Pair<Long, Boolean>>()
        val cashier = User(1L, "anna", "Анна Смирнова", Role.CASHIER)
        val ivan = User(2L, "ivan_p", "Иван Петров", Role.VIEWER)
        val olga = User(3L, "olga_k", "Ольга Кузнецова", Role.VIEWER)
        val admin = User(4L, "admin", "Администратор", Role.ADMIN)

        setContent {
            MaterialTheme(colorScheme = theaterColors) {
                StaffScreen(
                    users = listOf(cashier, ivan, olga, admin),
                    busy = false,
                    onSetCashier = { id, isCashier -> calls.add(id to isCashier) },
                )
            }
        }

        onNodeWithText("Назначить кассира").performClick()
        onNodeWithText("Выбрать зрителя").assertExists()
        onNodeWithText("Иван Петров").assertExists()
        onNodeWithText("Ольга Кузнецова").assertExists()
        onNode(hasText("Анна Смирнова") and hasAnyAncestor(isDialog())).assertDoesNotExist()
        onNode(hasText("Администратор") and hasAnyAncestor(isDialog())).assertDoesNotExist()

        onNode(hasSetTextAction()).performTextInput("ольг")
        onNodeWithText("Ольга Кузнецова").assertExists()
        onNodeWithText("Иван Петров").assertDoesNotExist()

        onNode(hasSetTextAction()).performTextReplacement("IVAN_P")
        onNodeWithText("Иван Петров").assertExists()
        onNodeWithText("Ольга Кузнецова").assertDoesNotExist()

        onNode(hasSetTextAction()).performTextReplacement("нет-такого")
        onNodeWithText("Ничего не найдено").assertExists()

        onNode(hasSetTextAction()).performTextReplacement("ivan_p")
        onNodeWithText("Иван Петров").performClick()
        onNodeWithText("Назначить кассиром?").assertExists()

        onNodeWithText("Отмена").performClick()
        assertTrue(calls.isEmpty())
        onNodeWithText("Выбрать зрителя").assertExists()

        onNodeWithText("Иван Петров").performClick()
        onNodeWithText("Назначить").performClick()
        assertEquals(listOf(ivan.id to true), calls)
    }

    @Test
    fun staffScreenDisablesControlsWhenBusy() = with(compose) {
        val cashier = User(1L, "anna", "Анна Смирнова", Role.CASHIER)
        val viewer = User(2L, "ivan", "Иван Петров", Role.VIEWER)

        setContent {
            MaterialTheme(colorScheme = theaterColors) {
                StaffScreen(
                    users = listOf(cashier, viewer),
                    busy = true,
                    onSetCashier = { _, _ -> },
                )
            }
        }

        onNodeWithText("Назначить кассира").assertIsNotEnabled()
        onNodeWithText("Снять роль").assertIsNotEnabled()
        Unit
    }

    @Test
    fun staffScreenShowsEmptyStateAndEmptyPicker() = with(compose) {
        setContent {
            MaterialTheme(colorScheme = theaterColors) {
                StaffScreen(
                    users = emptyList(),
                    busy = false,
                    onSetCashier = { _, _ -> },
                )
            }
        }

        onNodeWithText("Кассиров пока нет").assertExists()
        onNodeWithText("Назначить кассира").performClick()
        onNodeWithText("Выбрать зрителя").assertExists()
        onNodeWithText("Свободных зрителей нет").assertExists()
        Unit
    }

    private fun queryCashiers(): List<Pair<String, String>> {
        return db.rawQuery(
            "SELECT login, name FROM users WHERE role = ? ORDER BY id ASC",
            arrayOf(Role.CASHIER.name),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(0) to cursor.getString(1))
                }
            }
        }
    }

    private class TestUsersDbHelper(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 3) {

        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    login TEXT NOT NULL UNIQUE CHECK(length(trim(login)) > 0),
                    name TEXT NOT NULL CHECK(length(trim(name)) > 0),
                    role TEXT NOT NULL CHECK(role IN ('VIEWER', 'CASHIER', 'ADMIN')),
                    password_salt TEXT NOT NULL DEFAULT '',
                    password_hash TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent(),
            )
            val demo = ContentValues().apply {
                put("login", "demo")
                put("name", "Демозритель")
                put("role", "VIEWER")
            }
            db.insertOrThrow("users", null, demo)
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }
}
