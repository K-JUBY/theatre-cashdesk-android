package ru.volgin.kassa

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountsTest {
    private lateinit var targetContext: Context
    private lateinit var testDbName: String
    private lateinit var dbHelper: TestUsersDbHelper
    private lateinit var db: SQLiteDatabase
    private lateinit var accounts: Accounts

    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        testDbName = "accounts-test-${UUID.randomUUID()}.db"
        dbHelper = TestUsersDbHelper(targetContext, testDbName)
        db = dbHelper.writableDatabase
        Accounts.migrate(db)
        accounts = Accounts(db)
    }

    @After
    fun tearDown() {
        dbHelper.close()
        targetContext.deleteDatabase(testDbName)
    }

    @Test
    fun migrateSeedsDemoAndAdminWithHashedPasswords() {
        val demo = accounts.login("demo", "viewer123")
        assertEquals("demo", demo.login)
        assertEquals("Демозритель", demo.name)
        assertEquals(Role.VIEWER, demo.role)
        assertFalse(demo.admin)
        assertFalse(demo.cashier)

        val admin = accounts.login("admin", "admin123")
        assertEquals("admin", admin.login)
        assertEquals(Role.ADMIN, admin.role)
        assertTrue(admin.admin)
        assertFalse(admin.cashier)

        val (demoSalt, demoHash) = readCredentials("demo")
        assertTrue(demoSalt.isNotBlank())
        assertTrue(demoHash.isNotBlank())
        assertNotEquals("viewer123", demoHash)

        val (adminSalt, adminHash) = readCredentials("admin")
        assertTrue(adminSalt.isNotBlank())
        assertTrue(adminHash.isNotBlank())
        assertNotEquals("admin123", adminHash)
    }

    @Test
    fun migrateIsIdempotent() {
        val before = readCredentials("demo")

        Accounts.migrate(db)

        val after = readCredentials("demo")
        assertEquals(before, after)
        assertEquals(1, countUsersByLogin("admin"))
        assertEquals("admin", accounts.login("admin", "admin123").login)
    }

    @Test
    fun migrateKeepsV2SchemaWithoutCashier() {
        assertEquals(0, countUsersByLogin("cashier"))

        val demo = accounts.login("demo", "viewer123")
        val admin = accounts.login("admin", "admin123")
        assertEquals(listOf(demo), accounts.staffCandidates(admin.id))

        assertThrows(IllegalArgumentException::class.java) {
            accounts.staffCandidates(demo.id)
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.setCashier(admin.id, demo.id, true)
        }
    }

    @Test
    fun loginAcceptsTrimmedAndCaseInsensitiveLogin() {
        val demo = accounts.login("  Demo  ", "viewer123")
        assertEquals("demo", demo.login)
    }

    @Test
    fun loginRejectsInvalidCredentialsAndBlankFields() {
        assertThrows(IllegalArgumentException::class.java) {
            accounts.login("demo", "wrongpass")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.login("nobody", "viewer123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.login("   ", "viewer123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.login("demo", "")
        }
    }

    @Test
    fun registerCreatesViewerAndRejectsDuplicatesAndInvalidInput() {
        val created = accounts.register("ivan", "Иван Петров", "secret123")
        assertEquals("ivan", created.login)
        assertEquals("Иван Петров", created.name)
        assertEquals(Role.VIEWER, created.role)
        assertFalse(created.admin)
        assertFalse(created.cashier)

        assertEquals(created, accounts.login("ivan", "secret123"))

        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("ivan", "Другой", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("IVAN", "Другой", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("demo", "Дубль", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("ab", "Короткий", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("bad login", "Пробел", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("maria", "   ", "secret123")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("maria", "Мария", "12345")
        }
    }

    @Test
    fun renameUpdatesNameAndRejectsBlankOrUnknownUser() {
        val created = accounts.register("anna", "Анна", "pass123")

        val renamed = accounts.rename(created.id, "  Анна Смирнова  ")
        assertEquals(created.copy(name = "Анна Смирнова"), renamed)
        assertEquals("Анна Смирнова", accounts.login("anna", "pass123").name)

        assertThrows(IllegalArgumentException::class.java) {
            accounts.rename(created.id, "   ")
        }
        assertThrows(IllegalArgumentException::class.java) {
            accounts.rename(created.id + 999, "Неизвестный")
        }
    }

    @Test
    fun staffCandidatesAndSetCashierSwitchRolesAndEnforceRights() {
        BoxOffice(targetContext, null).use { office ->
            val officeAccounts = Accounts(office.db)
            val admin = officeAccounts.login("admin", "admin123")
            val cashier = officeAccounts.login("cashier", "cashier123")
            val demo = officeAccounts.login("demo", "viewer123")
            val anna = officeAccounts.register("anna", "Анна", "pass123")
            val boris = officeAccounts.register("boris", "Борис", "pass123")
            val secondAdmin = officeAccounts.register("boss", "Второй админ", "pass123")
            setRoleRaw(office.db, secondAdmin.id, Role.ADMIN)

            // Сначала кассиры, затем зрители; администраторов в списке нет.
            assertEquals(
                listOf(cashier, anna, boris, demo),
                officeAccounts.staffCandidates(admin.id),
            )

            // Доступ к списку и смене роли есть только у действующего администратора.
            for (nonAdminId in listOf(demo.id, cashier.id, admin.id + 999)) {
                assertThrows(IllegalArgumentException::class.java) {
                    officeAccounts.staffCandidates(nonAdminId)
                }
                assertThrows(IllegalArgumentException::class.java) {
                    officeAccounts.setCashier(nonAdminId, anna.id, true)
                }
            }

            // Нельзя менять роль администраторов (ни свою, ни чужую) или несуществующей учётки.
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(admin.id, admin.id, false)
            }
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(admin.id, secondAdmin.id, true)
            }
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(admin.id, secondAdmin.id, false)
            }
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(admin.id, secondAdmin.id + 999, true)
            }
            assertEquals(Role.ADMIN, officeAccounts.login("boss", "pass123").role)

            // VIEWER -> CASHIER
            officeAccounts.setCashier(admin.id, anna.id, true)
            val promoted = officeAccounts.login("anna", "pass123")
            assertEquals(Role.CASHIER, promoted.role)
            assertTrue(promoted.cashier)
            assertEquals(
                listOf(promoted, cashier, boris, demo),
                officeAccounts.staffCandidates(admin.id),
            )
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(promoted.id, boris.id, true)
            }

            // CASHIER -> VIEWER
            officeAccounts.setCashier(admin.id, cashier.id, false)
            val demoted = officeAccounts.login("cashier", "cashier123")
            assertEquals(Role.VIEWER, demoted.role)
            assertFalse(demoted.cashier)
            assertEquals(
                listOf(promoted, boris, demoted, demo),
                officeAccounts.staffCandidates(admin.id),
            )

            // Роли перепроверяются в БД на момент вызова.
            setRoleRaw(office.db, boris.id, Role.ADMIN)
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(admin.id, boris.id, true)
            }
            assertEquals(Role.ADMIN, officeAccounts.login("boris", "pass123").role)

            setRoleRaw(office.db, secondAdmin.id, Role.VIEWER)
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.staffCandidates(secondAdmin.id)
            }
            assertThrows(IllegalArgumentException::class.java) {
                officeAccounts.setCashier(secondAdmin.id, demo.id, true)
            }
        }
    }

    private fun setRoleRaw(database: SQLiteDatabase, userId: Long, role: Role) {
        val values = ContentValues().apply { put("role", role.name) }
        assertEquals(1, database.update("users", values, "id = ?", arrayOf(userId.toString())))
    }

    private fun readCredentials(login: String): Pair<String, String> {
        return db.rawQuery(
            "SELECT password_salt, password_hash FROM users WHERE login = ?",
            arrayOf(login),
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getString(0) to cursor.getString(1)
        }
    }

    private fun countUsersByLogin(login: String): Int {
        return db.rawQuery(
            "SELECT COUNT(*) FROM users WHERE login = ?",
            arrayOf(login),
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
    }

    private class TestUsersDbHelper(context: Context, name: String) :
        SQLiteOpenHelper(context, name, null, 1) {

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
                    role TEXT NOT NULL CHECK(role IN ('VIEWER', 'ADMIN'))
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
