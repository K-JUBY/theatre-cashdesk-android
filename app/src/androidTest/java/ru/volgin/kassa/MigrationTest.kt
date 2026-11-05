package ru.volgin.kassa

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MigrationTest {
    private lateinit var targetContext: Context
    private lateinit var migratedDbName: String
    private lateinit var freshDbName: String
    private var migratedOffice: BoxOffice? = null
    private var freshOffice: BoxOffice? = null

    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString()
        migratedDbName = "kassa-migrated-$suffix.db"
        freshDbName = "kassa-fresh-$suffix.db"
    }

    @After
    fun tearDown() {
        migratedOffice?.close()
        freshOffice?.close()
        targetContext.deleteDatabase(migratedDbName)
        targetContext.deleteDatabase(freshDbName)
    }

    @Test
    fun v1DatabaseWithOrderMigratesToV5PreservingOrderAndCredentials() {
        createV1DatabaseWithOrder()

        val office = BoxOffice(targetContext, migratedDbName).also { migratedOffice = it }
        assertEquals(5, office.db.version)

        assertEquals(setOf(6, 7), office.sold(11L))
        val receipt = office.history(7L).single()
        assertEquals(19L, receipt.id)
        assertEquals(listOf(6, 7), receipt.seats)
        assertEquals(2200, receipt.total)
        assertEquals(11L, receipt.show.id)
        assertEquals(1100, receipt.show.price)
        assertEquals("Чайка", receipt.show.title)
        assertEquals(120, receipt.show.duration)
        assertEquals(12, receipt.show.age)

        val playsByTitle = office.shows().associateBy { it.title }
        assertEquals(120 to 12, playsByTitle.getValue("Чайка").let { it.duration to it.age })
        assertEquals(120 to 12, playsByTitle.getValue("Ревизор").let { it.duration to it.age })
        assertEquals(105 to 6, playsByTitle.getValue("Щелкунчик").let { it.duration to it.age })
        assertEquals(150 to 12, playsByTitle.getValue("Евгений Онегин").let { it.duration to it.age })

        val accounts = Accounts(office.db)
        val demo = accounts.login("demo", "viewer123")
        assertEquals(7L, demo.id)
        assertEquals("Демозритель", demo.name)
        assertFalse(demo.admin)

        val admin = accounts.login("admin", "admin123")
        assertEquals("admin", admin.login)
        assertEquals("Администратор", admin.name)
        assertTrue(admin.admin)
    }

    @Test
    fun migratedV1SchemaMatchesFreshV5SchemaAndSeededData() {
        createV1DatabaseWithOrder()

        val migrated = BoxOffice(targetContext, migratedDbName).also { migratedOffice = it }
        val fresh = BoxOffice(targetContext, freshDbName).also { freshOffice = it }

        assertEquals(readSchema(fresh.db), readSchema(migrated.db))
        assertEquals(readUsers(fresh.db), readUsers(migrated.db))

        val freshAdmin = Accounts(fresh.db).login("admin", "admin123")
        val migratedAdmin = Accounts(migrated.db).login("admin", "admin123")
        val freshCatalog = Catalog(fresh.db, freshAdmin.id).read()
        val migratedCatalog = Catalog(migrated.db, migratedAdmin.id).read()

        assertEquals(freshCatalog.genres, migratedCatalog.genres)
        assertEquals(freshCatalog.plays, migratedCatalog.plays)
        assertEquals(
            fresh.shows().map { showSummary(it) },
            migrated.shows().map { showSummary(it) },
        )
    }

    @Test
    fun upgradeFromV2KeepsPasswordsAndTickets() {
        createV1DatabaseWithOrder()
        targetContext.openOrCreateDatabase(migratedDbName, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("ALTER TABLE plays ADD COLUMN duration INTEGER NOT NULL DEFAULT 120")
            db.execSQL("ALTER TABLE plays ADD COLUMN age INTEGER NOT NULL DEFAULT 0")
            Accounts.migrate(db)
            Accounts(db).register("cashier", "Зритель", "original123")
            db.version = 2
        }
        val office = BoxOffice(targetContext, migratedDbName).also { migratedOffice = it }
        val accounts = Accounts(office.db)
        assertEquals(Role.VIEWER, accounts.login("cashier", "original123").role)
        assertEquals("cashier2", accounts.demoAccounts().single { it.role == Role.CASHIER }.login)
        val cashier = accounts.login("cashier2", "cashier123")
        assertTrue(cashier.cashier)
        val admin = accounts.login("admin", "admin123")
        accounts.setCashier(admin.id, cashier.id, false)
        assertFalse(accounts.demoAccounts().any { it.login.startsWith("cashier") })
        accounts.setCashier(admin.id, cashier.id, true)
        assertEquals("SOLD", TicketDesk(office.db, cashier.id).find(1).status)
        assertEquals(listOf(1L, 2L), office.history(7).single().tickets.map { it.id })
        office.db.rawQuery("PRAGMA foreign_key_check", null).use { assertFalse(it.moveToFirst()) }
    }

    @Test
    fun upgradeFromV3KeepsRefundsAndRemovesBlocking() {
        createV1DatabaseWithOrder()
        targetContext.openOrCreateDatabase(migratedDbName, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("ALTER TABLE plays ADD COLUMN duration INTEGER NOT NULL DEFAULT 120")
            db.execSQL("ALTER TABLE plays ADD COLUMN age INTEGER NOT NULL DEFAULT 0")
            Accounts.migrate(db)
            db.execSQL("ALTER TABLE users ADD COLUMN blocked INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE users SET blocked = 1 WHERE id = 7")
            db.execSQL("ALTER TABLE tickets ADD COLUMN status TEXT NOT NULL DEFAULT 'SOLD'")
            db.execSQL("ALTER TABLE tickets ADD COLUMN processed_by INTEGER REFERENCES users(id)")
            db.execSQL("ALTER TABLE tickets ADD COLUMN processed_at INTEGER")
            db.execSQL("UPDATE tickets SET status = 'REFUNDED', processed_by = 7, processed_at = 100 WHERE id = 1")
            db.execSQL("CREATE UNIQUE INDEX occupied_seats ON tickets(show_id, seat) WHERE status != 'REFUNDED'")
            db.version = 3
        }
        val office = BoxOffice(targetContext, migratedDbName).also { migratedOffice = it }
        val order = office.history(7).single()
        assertEquals(SmallHall, order.show.hall)
        assertEquals(setOf(7), office.sold(11))
        assertEquals(1100, order.total)
        assertEquals("REFUNDED", order.tickets.first().status)
        assertEquals(setOf(1L, 2L, 3L), office.shows().map { it.hall.id }.toSet())
        assertEquals(Role.VIEWER, Accounts(office.db).login("demo", "viewer123").role)
        assertFalse(readColumns(office.db, "users").any { it.name == "blocked" })
        office.db.rawQuery("PRAGMA foreign_key_check", null).use { assertFalse(it.moveToFirst()) }
    }

    @Test
    fun upgradeFromV4KeepsHallsAndWithdrawsInactiveStaffAccess() {
        targetContext.openOrCreateDatabase(migratedDbName, Context.MODE_PRIVATE, null).use { db ->
            db.execSQL("CREATE TABLE halls(id INTEGER PRIMARY KEY, name TEXT, rows INTEGER, seats_per_row INTEGER)")
            db.execSQL("CREATE TABLE shows(id INTEGER PRIMARY KEY, hall_id INTEGER REFERENCES halls(id), play_id INTEGER, starts_at INTEGER, price INTEGER)")
            db.execSQL("CREATE TABLE users(id INTEGER PRIMARY KEY, login TEXT, name TEXT, role TEXT, blocked INTEGER, password_salt TEXT, password_hash TEXT)")
            db.execSQL("CREATE TABLE orders(id INTEGER PRIMARY KEY, user_id INTEGER REFERENCES users(id), show_id INTEGER REFERENCES shows(id), created_at INTEGER)")
            db.execSQL("CREATE TABLE tickets(id INTEGER PRIMARY KEY, order_id INTEGER REFERENCES orders(id), show_id INTEGER, seat INTEGER, price INTEGER, status TEXT, processed_by INTEGER REFERENCES users(id), processed_at INTEGER)")
            db.execSQL("INSERT INTO halls VALUES (9, 'Летний зал', 6, 8)")
            db.execSQL("INSERT INTO shows VALUES (4, 9, 1, 1800000000, 900)")
            db.execSQL("INSERT INTO users VALUES (2, 'anna', 'Анна', 'CASHIER', 1, 'salt', 'hash')")
            db.execSQL("INSERT INTO orders VALUES (3, 2, 4, 100)")
            db.execSQL("INSERT INTO tickets VALUES (5, 3, 4, 48, 900, 'USED', 2, 101)")
            db.execSQL("CREATE TRIGGER check_ticket_seat BEFORE INSERT ON tickets BEGIN SELECT 1; END")
            db.version = 4
        }
        val office = BoxOffice(targetContext, migratedDbName).also { migratedOffice = it }
        assertEquals(setOf(48), office.sold(4))
        office.db.rawQuery("SELECT role, order_role, hall_id FROM users JOIN orders ON users.id = user_id JOIN shows ON shows.id = show_id", null).use {
            assertTrue(it.moveToFirst())
            assertEquals("VIEWER", it.getString(0))
            assertEquals("CASHIER", it.getString(1))
            assertEquals(9L, it.getLong(2))
        }
        office.db.rawQuery("PRAGMA foreign_key_check", null).use { assertFalse(it.moveToFirst()) }
    }

    private fun createV1DatabaseWithOrder() {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        val script = assets.open("kassa-v1.sql").bufferedReader().use { it.readText() }
        targetContext.openOrCreateDatabase(migratedDbName, Context.MODE_PRIVATE, null).use { db ->
            db.setForeignKeyConstraintsEnabled(true)
            for (statement in script.split(';')) {
                if (statement.isNotBlank()) db.execSQL(statement.trim())
            }
        }
    }

    private fun showSummary(show: Show) =
        listOf(show.title, show.genre, show.description, show.price, show.playId, show.duration, show.age)

    private fun readUsers(db: SQLiteDatabase): List<Triple<String, String, String>> {
        return db.rawQuery(
            "SELECT login, name, role FROM users ORDER BY login ASC",
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(Triple(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
                }
            }
        }
    }

    private fun readSchema(db: SQLiteDatabase): Map<String, TableSchema> {
        val tableNames = db.rawQuery(
            """
            SELECT name FROM sqlite_master
            WHERE type = 'table' AND name NOT IN ('android_metadata', 'sqlite_sequence')
            ORDER BY name ASC
            """.trimIndent(),
            null,
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(0))
                }
            }
        }

        return tableNames.associateWith { table ->
            TableSchema(
                columns = readColumns(db, table),
                foreignKeys = readForeignKeys(db, table),
                indexes = readIndexes(db, table),
            )
        }
    }

    private fun readColumns(db: SQLiteDatabase, table: String): List<ColumnSchema> {
        return db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
            val nameCol = cursor.getColumnIndexOrThrow("name")
            val typeCol = cursor.getColumnIndexOrThrow("type")
            val notNullCol = cursor.getColumnIndexOrThrow("notnull")
            val defaultCol = cursor.getColumnIndexOrThrow("dflt_value")
            val pkCol = cursor.getColumnIndexOrThrow("pk")
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ColumnSchema(
                            name = cursor.getString(nameCol),
                            type = cursor.getString(typeCol),
                            notNull = cursor.getInt(notNullCol) != 0,
                            defaultValue = if (cursor.isNull(defaultCol)) null else cursor.getString(defaultCol),
                            primaryKey = cursor.getInt(pkCol),
                        ),
                    )
                }
            }
        }
    }

    private fun readForeignKeys(db: SQLiteDatabase, table: String): Set<ForeignKeySchema> {
        return db.rawQuery("PRAGMA foreign_key_list($table)", null).use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow("id")
            val seqCol = cursor.getColumnIndexOrThrow("seq")
            val targetTableCol = cursor.getColumnIndexOrThrow("table")
            val fromCol = cursor.getColumnIndexOrThrow("from")
            val toCol = cursor.getColumnIndexOrThrow("to")
            val onDeleteCol = cursor.getColumnIndexOrThrow("on_delete")
            val groups = LinkedHashMap<Int, MutableList<Pair<Int, Triple<String, String, String>>>>()
            val targetTables = LinkedHashMap<Int, String>()
            while (cursor.moveToNext()) {
                val id = cursor.getInt(idCol)
                targetTables[id] = cursor.getString(targetTableCol)
                groups.getOrPut(id) { mutableListOf() }.add(
                    cursor.getInt(seqCol) to Triple(
                        cursor.getString(fromCol),
                        cursor.getString(toCol),
                        cursor.getString(onDeleteCol),
                    ),
                )
            }
            groups.entries.map { (id, items) ->
                val ordered = items.sortedBy { it.first }.map { it.second }
                ForeignKeySchema(
                    targetTable = targetTables.getValue(id),
                    fromColumns = ordered.map { it.first },
                    toColumns = ordered.map { it.second },
                    onDelete = ordered.first().third,
                )
            }.toSet()
        }
    }

    private fun readIndexes(db: SQLiteDatabase, table: String): Set<IndexSchema> {
        val indexRows = db.rawQuery("PRAGMA index_list($table)", null).use { cursor ->
            val nameCol = cursor.getColumnIndexOrThrow("name")
            val uniqueCol = cursor.getColumnIndexOrThrow("unique")
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.getString(nameCol) to (cursor.getInt(uniqueCol) != 0))
                }
            }
        }
        return indexRows.map { (indexName, unique) ->
            val columns = db.rawQuery("PRAGMA index_info($indexName)", null).use { cursor ->
                val seqCol = cursor.getColumnIndexOrThrow("seqno")
                val nameCol = cursor.getColumnIndexOrThrow("name")
                buildList {
                    while (cursor.moveToNext()) {
                        add(cursor.getInt(seqCol) to cursor.getString(nameCol))
                    }
                }.sortedBy { it.first }.map { it.second }
            }
            IndexSchema(unique = unique, columns = columns)
        }.toSet()
    }

    private data class TableSchema(
        val columns: List<ColumnSchema>,
        val foreignKeys: Set<ForeignKeySchema>,
        val indexes: Set<IndexSchema>,
    )

    private data class ColumnSchema(
        val name: String,
        val type: String,
        val notNull: Boolean,
        val defaultValue: String?,
        val primaryKey: Int,
    )

    private data class ForeignKeySchema(
        val targetTable: String,
        val fromColumns: List<String>,
        val toColumns: List<String>,
        val onDelete: String,
    )

    private data class IndexSchema(
        val unique: Boolean,
        val columns: List<String>,
    )
}
