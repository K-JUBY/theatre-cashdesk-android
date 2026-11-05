package ru.volgin.kassa

import android.content.Context
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BoxOfficeTest {
    private lateinit var targetContext: Context
    private lateinit var testDbName: String
    private lateinit var boxOffice: BoxOffice

    @Before
    fun setUp() {
        targetContext = InstrumentationRegistry.getInstrumentation().targetContext
        testDbName = "kassa-test-${UUID.randomUUID()}.db"
        boxOffice = BoxOffice(targetContext, testDbName)
    }

    @After
    fun tearDown() {
        boxOffice.close()
        targetContext.deleteDatabase(testDbName)
    }

    @Test
    fun purchaseRespectsHallCapacityAndHistory() {
        val large = boxOffice.shows().first { it.hall.id == 2L }
        val chamber = boxOffice.shows().first { it.hall.id == 3L }
        assertThrows(IllegalArgumentException::class.java) { boxOffice.purchase(1, chamber, setOf(13)) }
        boxOffice.purchase(1, large, setOf(1, 48))
        boxOffice.purchase(1, chamber, setOf(1, 12))
        val orders = boxOffice.history(1).associateBy { it.show.hall.id }
        assertEquals(listOf(1, 48), orders.getValue(2).seats)
        assertEquals(listOf(1, 12), orders.getValue(3).seats)
        val desk = TicketDesk(boxOffice.db, Accounts(boxOffice.db).login("cashier", "cashier123").id)
        val ticket = desk.find(orders.getValue(2).tickets.last().id)
        assertEquals(large.hall, ticket.hall)
        assertEquals("Ряд 6, место 8", formatSeatFull(ticket.seat, ticket.hall.seatsPerRow))
    }

    @Test
    fun purchaseTwoSeatsAndHistory() {
        val show = boxOffice.shows().first()

        boxOffice.purchase(1L, show, setOf(5, 2))

        assertEquals(listOf(2, 5), boxOffice.sold(show.id).toList())
        val receipt = boxOffice.history(1L).single()
        assertEquals(show, receipt.show)
        assertEquals(listOf(2, 5), receipt.seats)
        assertEquals(show.price * 2, receipt.total)
    }

    @Test
    fun conflictingSeatLeavesNoPartialOrder() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(1L, show, setOf(3))

        assertThrows(IllegalArgumentException::class.java) {
            boxOffice.purchase(1L, show, setOf(3, 4))
        }

        assertEquals(setOf(3), boxOffice.sold(show.id))
        val receipt = boxOffice.history(1L).single()
        assertEquals(listOf(3), receipt.seats)
        assertEquals(show.price, receipt.total)
    }

    @Test
    fun stalePriceIsRejected() {
        val show = boxOffice.shows().first()
        val staleShow = show.copy(price = show.price + 100)

        assertThrows(IllegalArgumentException::class.java) {
            boxOffice.purchase(1L, staleShow, setOf(1, 2))
        }

        assertTrue(boxOffice.sold(show.id).isEmpty())
        assertTrue(boxOffice.history(1L).isEmpty())
    }

    @Test
    fun orderIsVisibleOnlyToItsOwnerAfterReopening() {
        val accounts = Accounts(boxOffice.db)
        val viewer = accounts.register("anna", "Анна", "theatre123")
        val show = boxOffice.shows().first()

        boxOffice.purchase(viewer.id, show, setOf(7))
        boxOffice.close()
        boxOffice = BoxOffice(targetContext, testDbName)

        assertTrue(boxOffice.history(1L).isEmpty())
        assertEquals(listOf(7), boxOffice.history(viewer.id).single().seats)
        assertTrue(7 in boxOffice.sold(show.id))
    }

    @Test
    fun administratorCannotBuy() {
        val admin = Accounts(boxOffice.db).login("admin", "admin123")
        val show = boxOffice.shows().first()

        assertThrows(IllegalArgumentException::class.java) {
            boxOffice.purchase(admin.id, show, setOf(10))
        }

        assertTrue(boxOffice.sold(show.id).isEmpty())
    }

    @Test
    fun adminChangesTariffWithoutRepricingSoldTicket() {
        val admin = Accounts(boxOffice.db).login("admin", "admin123")
        val catalog = Catalog(boxOffice.db, admin.id)
        val show = boxOffice.shows().first()

        boxOffice.purchase(1L, show, setOf(3))
        val slot = catalog.read().slots.single { it.id == show.id }
        catalog.saveSlot(slot.copy(price = show.price + 100))

        assertEquals(show.price + 100, boxOffice.shows().first().price)
        assertEquals(show.price, boxOffice.history(1L).single().total)
        assertThrows(IllegalArgumentException::class.java) {
            catalog.saveSlot(slot.copy(startsAt = slot.startsAt + 3600))
        }
    }

    @Test
    fun caseInsensitiveRussianLogin() {
        val accounts = Accounts(boxOffice.db)
        val user = accounts.register("Иван", "Иван", "example321")

        assertEquals(user, accounts.login("иван", "example321"))
    }

    @Test
    fun duplicateRussianLoginRejected() {
        val accounts = Accounts(boxOffice.db)
        accounts.register("Иван", "Иван", "example321")

        assertThrows(IllegalArgumentException::class.java) {
            accounts.register("иван", "Иван", "example321")
        }
    }

    @Test
    fun replacedPlayMustNotBeSold() {
        val admin = Accounts(boxOffice.db).login("admin", "admin123")
        val catalog = Catalog(boxOffice.db, admin.id)
        val show = boxOffice.shows().first()
        val data = catalog.read()
        val slot = data.slots.single { it.id == show.id }
        val newPlayId = data.plays.first { it.id != show.playId }.id

        catalog.saveSlot(slot.copy(playId = newPlayId))

        assertEquals(newPlayId, boxOffice.shows().first { it.id == show.id }.playId)
        assertThrows(IllegalArgumentException::class.java) {
            boxOffice.purchase(1L, show, setOf(3))
        }
        assertTrue(boxOffice.sold(show.id).isEmpty())
        assertTrue(boxOffice.history(1L).isEmpty())
    }

    @Test
    fun changedStartTimeMustNotBeSold() {
        val admin = Accounts(boxOffice.db).login("admin", "admin123")
        val catalog = Catalog(boxOffice.db, admin.id)
        val show = boxOffice.shows().first()
        val slot = catalog.read().slots.single { it.id == show.id }
        val newStartsAt = slot.startsAt + 3600

        catalog.saveSlot(slot.copy(startsAt = newStartsAt))

        assertEquals(newStartsAt, boxOffice.shows().first { it.id == show.id }.startsAt)
        assertThrows(IllegalArgumentException::class.java) {
            boxOffice.purchase(1L, show, setOf(3))
        }
        assertTrue(boxOffice.sold(show.id).isEmpty())
        assertTrue(boxOffice.history(1L).isEmpty())
    }
}
