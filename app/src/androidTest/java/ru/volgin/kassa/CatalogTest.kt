package ru.volgin.kassa

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import java.time.Instant
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry

@RunWith(AndroidJUnit4::class)
class CatalogTest {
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
        testDbName = "catalog-test-${UUID.randomUUID()}.db"
        boxOffice = BoxOffice(targetContext, testDbName)
        db = boxOffice.db
        clearCatalogTables()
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
    fun nonAdminAndUnknownUserAreRejected() {
        val viewerCatalog = Catalog(db, viewerId)
        val unknownCatalog = Catalog(db, 999L)
        val genre = Genre(0L, "Драма")
        val play = Play(0L, "Чайка", "Описание", 1L, 120, 12)
        val hall = Hall(0L, "Камерный зал", 4, 5)
        val slot = Slot(0L, 1L, BASE_TIME, 1000)

        for (denied in listOf(viewerCatalog, unknownCatalog)) {
            assertThrows(IllegalArgumentException::class.java) { denied.read() }
            assertThrows(IllegalArgumentException::class.java) { denied.saveGenre(genre) }
            assertThrows(IllegalArgumentException::class.java) { denied.savePlay(play) }
            assertThrows(IllegalArgumentException::class.java) { denied.saveHall(hall) }
            assertThrows(IllegalArgumentException::class.java) { denied.saveSlot(slot) }
            assertThrows(IllegalArgumentException::class.java) { denied.deleteGenre(1L) }
            assertThrows(IllegalArgumentException::class.java) { denied.deletePlay(1L) }
            assertThrows(IllegalArgumentException::class.java) { denied.deleteHall(1L) }
            assertThrows(IllegalArgumentException::class.java) { denied.deleteSlot(1L) }
        }
    }

    @Test
    fun genrePlayAndSlotCrud() {
        catalog.saveGenre(Genre(0L, " Драма "))
        val genre = catalog.read().genres.single()
        assertEquals("Драма", genre.name)

        catalog.saveGenre(genre.copy(name = "Комедия"))
        assertEquals("Комедия", catalog.read().genres.single().name)

        catalog.savePlay(Play(0L, " Ревизор ", " Классика ", genre.id, 130, 12))
        val play = catalog.read().plays.single()
        assertEquals("Ревизор", play.title)
        assertEquals("Классика", play.description)
        assertEquals(130, play.duration)
        assertEquals(12, play.age)

        catalog.savePlay(play.copy(title = "Игроки", duration = 90, age = 16))
        val updatedPlay = catalog.read().plays.single()
        assertEquals("Игроки", updatedPlay.title)
        assertEquals(90, updatedPlay.duration)
        assertEquals(16, updatedPlay.age)

        catalog.saveSlot(Slot(0L, updatedPlay.id, BASE_TIME, 1200))
        val slot = catalog.read().slots.single()
        assertEquals(BASE_TIME, slot.startsAt)
        assertEquals(1200, slot.price)
        assertEquals(1L, slot.hallId)
        assertFalse(slot.hasTickets)

        catalog.saveSlot(slot.copy(startsAt = BASE_TIME + 3600L, price = 1500))
        val updatedSlot = catalog.read().slots.single()
        assertEquals(BASE_TIME + 3600L, updatedSlot.startsAt)
        assertEquals(1500, updatedSlot.price)
        assertFalse(updatedSlot.hasTickets)

        catalog.deleteSlot(updatedSlot.id)
        catalog.deletePlay(updatedPlay.id)
        catalog.deleteGenre(genre.id)

        val empty = catalog.read()
        assertTrue(empty.genres.isEmpty())
        assertTrue(empty.plays.isEmpty())
        assertTrue(empty.slots.isEmpty())
    }

    @Test
    fun invalidInputsAreRejected() {
        val genreId = createGenre()

        assertThrows(IllegalArgumentException::class.java) { catalog.saveGenre(Genre(0L, "   ")) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveGenre(Genre(0L, "драма")) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveGenre(Genre(-1L, "Опера")) }
        assertThrows(IllegalArgumentException::class.java) { catalog.saveGenre(Genre(999L, "Опера")) }

        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, " ", "", genreId, 120, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, "Чайка", "", 999L, 120, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, "Чайка", "", genreId, 0, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, "Чайка", "", genreId, 1441, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, "Чайка", "", genreId, 120, -1))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(Play(0L, "Чайка", "", genreId, 120, 19))
        }

        val playId = createPlay(genreId)

        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, 999L, BASE_TIME, 1000))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, 0L, 1000))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME, 0))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000, hallId = 999L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.deleteGenre(999L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.deletePlay(999L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.deleteHall(999L)
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.deleteSlot(999L)
        }
    }

    @Test
    fun overlappingSlotsRejectedAndAdjacentAllowed() {
        val genreId = createGenre()
        val playId = createPlay(genreId)

        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000))
        // Стык встык (120 мин = 7200 с) допустим.
        catalog.saveSlot(Slot(0L, playId, BASE_TIME + 7200L, 1000))

        val original = catalog.read().slots
        // Пересечение по началу, концу и внутри существующего интервала.
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME + 7199L, 1000))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME - 3600L, 1000))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(Slot(0L, playId, BASE_TIME + 1800L, 1000))
        }

        val secondSlot = catalog.read().slots.last()
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(secondSlot.copy(startsAt = BASE_TIME + 3600L))
        }
        assertEquals(original, catalog.read().slots)
        // Обновление цены того же показа без конфликта с самим собой.
        catalog.saveSlot(secondSlot.copy(price = 1300))
        assertEquals(1300, catalog.read().slots.last().price)
    }

    @Test
    fun increasingDurationCausingOverlapIsRejected() {
        val genreId = createGenre()
        val firstPlayId = createPlay(genreId, "Первая", duration = 120)
        val secondPlayId = createPlay(genreId, "Вторая", duration = 90)
        val firstPlay = catalog.read().plays.first { it.id == firstPlayId }

        catalog.saveSlot(Slot(0L, firstPlayId, BASE_TIME, 1000))
        catalog.saveSlot(Slot(0L, secondPlayId, BASE_TIME + 7200L, 1000))

        assertThrows(IllegalArgumentException::class.java) {
            catalog.savePlay(firstPlay.copy(duration = 121))
        }
        assertEquals(120, catalog.read().plays.first { it.id == firstPlay.id }.duration)

        // При достаточном зазоре увеличение длительности разрешено.
        val secondSlot = catalog.read().slots.last()
        catalog.saveSlot(secondSlot.copy(startsAt = BASE_TIME + 10_800L))
        catalog.savePlay(firstPlay.copy(duration = 150))
        assertEquals(150, catalog.read().plays.first { it.id == firstPlay.id }.duration)
    }

    @Test
    fun deleteReferencedEntitiesIsRejected() {
        val genreId = createGenre()
        val playId = createPlay(genreId)
        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000))
        val slotId = catalog.read().slots.single().id
        sellTicket(slotId, 1)

        assertTrue(catalog.read().slots.single().hasTickets)
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteGenre(genreId) }
        assertThrows(IllegalArgumentException::class.java) { catalog.deletePlay(playId) }
        assertThrows(IllegalArgumentException::class.java) { catalog.deleteSlot(slotId) }
    }

    @Test
    fun hasTicketsReflectsTicketsPerSlot() {
        val genreId = createGenre()
        val playId = createPlay(genreId)
        catalog.saveSlot(Slot(0L, playId, BASE_TIME, 1000))
        catalog.saveSlot(Slot(0L, playId, BASE_TIME + 7200L, 1200))

        val initialSlots = catalog.read().slots
        assertEquals(2, initialSlots.size)
        assertTrue(initialSlots.none { it.hasTickets })

        val freeSlot = initialSlots.first()
        val soldSlot = initialSlots.last()
        sellTicket(soldSlot.id, 1)

        val afterSale = catalog.read().slots.associateBy { it.id }
        assertFalse(afterSale.getValue(freeSlot.id).hasTickets)
        assertTrue(afterSale.getValue(soldSlot.id).hasTickets)
    }

    @Test
    fun slotWithTicketsCannotMoveOrChangePlayButCanUpdatePrice() {
        val genreId = createGenre()
        val firstPlayId = createPlay(genreId, "Чайка")
        val secondPlayId = createPlay(genreId, "Дядя Ваня")

        catalog.saveSlot(Slot(0L, firstPlayId, BASE_TIME, 1000))
        val slot = catalog.read().slots.single()
        assertFalse(slot.hasTickets)
        sellTicket(slot.id, 2)
        assertTrue(catalog.read().slots.single().hasTickets)

        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(slot.copy(startsAt = BASE_TIME + 3600L))
        }
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(slot.copy(playId = secondPlayId))
        }

        catalog.saveSlot(slot.copy(price = 1400))
        val updated = catalog.read().slots.single()
        assertEquals(1400, updated.price)
        assertEquals(BASE_TIME, updated.startsAt)
        assertEquals(firstPlayId, updated.playId)
        assertTrue(updated.hasTickets)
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

    private fun sellTicket(showId: Long, seat: Int) {
        val show = boxOffice.shows().single { it.id == showId }
        boxOffice.purchase(viewerId, show, setOf(seat))
    }

    private companion object {
        val BASE_TIME = Instant.now().epochSecond + 86400L
    }
}
