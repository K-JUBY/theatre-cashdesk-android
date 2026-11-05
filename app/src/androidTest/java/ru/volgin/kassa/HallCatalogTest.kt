package ru.volgin.kassa

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HallCatalogTest {
    private lateinit var targetContext: Context
    private lateinit var testDbName: String
    private lateinit var boxOffice: BoxOffice
    private lateinit var db: SQLiteDatabase
    private lateinit var catalog: Catalog
    private var adminId: Long = 0L
    private var viewerId: Long = 0L

    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        testDbName = "hall-catalog-test-${UUID.randomUUID()}.db"
        boxOffice = BoxOffice(targetContext, testDbName)
        db = boxOffice.db
        adminId = findUserId("admin")
        viewerId = findUserId("demo")
        catalog = Catalog(db, adminId)
    }

    @After
    fun tearDown() {
        boxOffice.close()
        targetContext.deleteDatabase(testDbName)
    }

    @Test
    fun seededHallsAndFirstDemoShowUseDefaultSmallHall() {
        val data = catalog.read()

        assertEquals(listOf(1L, 2L, 3L), data.halls.map { it.id }.sorted())
        val defaultHall = data.hallById[1L]
        assertEquals(Hall(1L, "Малый зал", 4, 5), defaultHall)
        assertEquals(20, defaultHall?.capacity)
        assertEquals(1L, data.slots.first().hallId)
    }

    @Test
    fun hallCrudAndLookupById() {
        catalog.saveHall(Hall(0L, "  Летний зал  ", 3, 6))
        val created = catalog.read().halls.single { it.name == "Летний зал" }
        assertEquals(3, created.rows)
        assertEquals(6, created.seatsPerRow)
        assertEquals(18, created.capacity)
        assertEquals(created, catalog.read().hallById[created.id])

        // Смена регистра собственного названия и изменение размеров без показов разрешены.
        catalog.saveHall(created.copy(name = "летний зал", rows = MaxRows, seatsPerRow = MaxSeatsPerRow))
        val updated = catalog.read().hallById.getValue(created.id)
        assertEquals("летний зал", updated.name)
        assertEquals(MaxRows, updated.rows)
        assertEquals(MaxSeatsPerRow, updated.seatsPerRow)
        assertEquals(MaxRows * MaxSeatsPerRow, updated.capacity)

        catalog.deleteHall(updated.id)
        assertNull(catalog.read().hallById[updated.id])
    }

    @Test
    fun invalidHallInputsAndDuplicateNamesAreRejected() {
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(-1L, "Новый зал", 4, 5)) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(0L, "   ", 4, 5)) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(0L, "малый зал", 4, 5)) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(0L, "МАЛЫЙ ЗАЛ", 4, 5)) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(999L, "Новый зал", 4, 5)) }

        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(0L, "Новый зал", 0, 5)) }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveHall(Hall(0L, "Новый зал", MaxRows + 1, 5))
        }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveHall(Hall(0L, "Новый зал", 4, 0)) }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveHall(Hall(0L, "Новый зал", 4, MaxSeatsPerRow + 1))
        }

        assertThrows(IllegalArgumentException::class.java) { catalog.deleteHall(0L) }
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteHall(-1L) }
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteHall(999L) }
    }

    @Test
    fun overlappingSlotsAllowedInDifferentHallsButRejectedInSameHall() {
        clearCatalogTables()
        val genreId = createGenre()
        val playId = createPlay(genreId, duration = 120)

        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000, hallId = 1L))
        // В другом зале то же самое время разрешено.
        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1200, hallId = 2L))

        val slots = catalog.read().slots
        assertEquals(2, slots.size)
        assertEquals(setOf(1L, 2L), slots.map { it.hallId }.toSet())

        // Пересечение внутри зала 1 и внутри зала 2 запрещено.
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME + 3600L, 1000, hallId = 1L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME + 3600L, 1000, hallId = 2L))
        }

        // Перенос показа из зала 2 в занятое время зала 1 запрещён.
        val secondSlot = slots.single { it.hallId == 2L }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(secondSlot.copy(hallId = 1L))
        }

        // Перенос показа без билетов в свободный зал 3 разрешён.
        catalog.saveSlot(secondSlot.copy(hallId = 3L))
        assertEquals(3L, catalog.read().slotById.getValue(secondSlot.id).hallId)
    }

    @Test
    fun playDurationIncreaseChecksOverlapPerHall() {
        clearCatalogTables()
        val genreId = createGenre()
        val firstPlayId = createPlay(genreId, "Первая", duration = 120)
        val secondPlayId = createPlay(genreId, "Вторая", duration = 90)
        val firstPlay = catalog.read().plays.single { it.id == firstPlayId }

        // В разных залах увеличение длительности не создаёт пересечения.
        catalog.saveSlot(Slot(0L, firstPlayId, BASE_TIME, 1000, hallId = 1L))
        catalog.saveSlot(Slot(0L, secondPlayId, BASE_TIME + 7200L, 1000, hallId = 2L))
        catalog.savePlay(firstPlay.copy(duration = 150))
        assertEquals(150, catalog.read().playById.getValue(firstPlayId).duration)

        // В том же зале увеличение длительности с пересечением отклоняется.
        val secondSlot = catalog.read().slots.single { it.hallId == 2L }
        catalog.saveSlot(secondSlot.copy(startsAt = BASE_TIME + 9000L, hallId = 1L))
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(firstPlay.copy(duration = 151))
        }
        assertEquals(150, catalog.read().playById.getValue(firstPlayId).duration)
    }

    @Test
    fun soldSlotCannotChangeHallAndHallWithTicketsCannotResizeOrBeDeleted() {
        clearCatalogTables()
        val genreId = createGenre()
        val playId = createPlay(genreId)
        val hallId = createHall("Тестовый зал", 3, 5)
        val hall = catalog.read().hallById.getValue(hallId)

        // Пока билетов нет, размеры зала можно менять.
        catalog.saveHall(hall.copy(rows = 4, seatsPerRow = 6))
        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000, hallId = hallId))
        val slot = catalog.read().slots.single()

        // Удалить зал с запланированным показом нельзя даже без билетов.
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteHall(hallId) }

        // Пока билетов нет, менять размеры зала всё ещё можно.
        val resizedHall = catalog.read().hallById.getValue(hallId)
        catalog.saveHall(resizedHall.copy(rows = 4, seatsPerRow = 5))

        sellTicket(slot.id, 1)
        val soldSlot = catalog.read().slotById.getValue(slot.id)
        assertTrue(soldSlot.hasTickets)

        // У показа с билетами нельзя сменить зал.
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(soldSlot.copy(hallId = 1L))
        }

        // У зала с билетами нельзя менять число рядов или мест в ряду, но можно переименовать.
        val currentHall = catalog.read().hallById.getValue(hallId)
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveHall(currentHall.copy(rows = currentHall.rows + 1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveHall(currentHall.copy(seatsPerRow = currentHall.seatsPerRow + 1))
        }
        catalog.saveHall(currentHall.copy(name = "Переименованный зал"))
        assertEquals("Переименованный зал", catalog.read().hallById.getValue(hallId).name)

        // Удалить зал с проданными билетами нельзя.
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteHall(hallId) }
        assertNotNull(catalog.read().hallById[hallId])
    }

    @Test
    fun slotRejectsNonPositiveHallId() {
        clearCatalogTables()
        val genreId = createGenre()
        val playId = createPlay(genreId)

        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000, hallId = 0L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000, hallId = -1L))
        }
    }

    private fun clearCatalogTables() {
        db.beginTransaction()
        try {
            for (table in listOf("tickets", "orders", "shows", "plays", "genres")) {
                db.delete(table, null, null)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun findUserId(login: String): Long {
        return db.rawQuery(
            "SELECT id FROM users WHERE login = ?",
            arrayOf(login),
        ).use { cursor ->
            check(cursor.moveToFirst()) { "Пользователь '$login' не найден." }
            cursor.getLong(0)
        }
    }

    private fun createGenre(name: String = "Драма"): Long {
        catalog.saveGenre(Genre(0L, name))
        return catalog.read().genres.single { it.name == name }.id
    }

    private fun createPlay(
        genreId: Long,
        title: String = "Чайка",
        duration: Int = 120,
        age: Int = 12,
    ): Long {
        catalog.savePlay(Play(0L, title, "", genreId, duration, age))
        return catalog.read().plays.single { it.title == title }.id
    }

    private fun createHall(name: String, rows: Int, seatsPerRow: Int): Long {
        catalog.saveHall(Hall(0L, name, rows, seatsPerRow))
        return catalog.read().halls.single { it.name == name }.id
    }

    private fun sellTicket(showId: Long, seat: Int) {
        val show = boxOffice.shows().single { it.id == showId }
        boxOffice.purchase(viewerId, show, setOf(seat))
    }

    private companion object {
        val BASE_TIME = Instant.now().epochSecond + 86400L
    }
}
