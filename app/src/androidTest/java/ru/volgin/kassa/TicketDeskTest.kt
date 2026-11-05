package ru.volgin.kassa

import android.content.ContentValues
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TicketDeskTest {
    private lateinit var boxOffice: BoxOffice
    private lateinit var accounts: Accounts
    private lateinit var viewer: User
    private lateinit var cashier: User
    private lateinit var admin: User
    private lateinit var desk: TicketDesk

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        boxOffice = BoxOffice(context, null)
        accounts = Accounts(boxOffice.db)
        viewer = accounts.login("demo", "viewer123")
        cashier = accounts.login("cashier", "cashier123")
        admin = accounts.login("admin", "admin123")
        desk = TicketDesk(boxOffice.db, cashier.id)
    }

    @After
    fun tearDown() {
        boxOffice.close()
    }

    @Test
    fun findAndAdmitMarkTicketUsedAndRejectRepeatOrRefund() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(4))
        val ticketId = boxOffice.history(viewer.id).single().tickets.first().id

        val expected = TicketInfo(ticketId, show.title, show.startsAt, 4, show.price, "SOLD")
        assertEquals(expected, desk.find(ticketId))

        val admitted = desk.admit(ticketId)
        assertEquals(expected.copy(status = "USED"), admitted)
        assertEquals(expected.copy(status = "USED"), desk.find(ticketId))

        val (status, processedBy, processedAt) = readTicketRow(ticketId)
        assertEquals("USED", status)
        assertEquals(cashier.id, processedBy)
        assertNotNull(processedAt)
        assertTrue(processedAt!! > 0L)

        assertThrows(IllegalArgumentException::class.java) { desk.admit(ticketId) }
        assertThrows(IllegalArgumentException::class.java) { desk.refund(ticketId) }
        assertEquals("USED", desk.find(ticketId).status)
    }

    @Test
    fun admitAllowedDuringShowAndRejectedAfterEnd() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(1))
        val ticketId = boxOffice.history(viewer.id).single().tickets.first().id

        val now = Instant.now().epochSecond
        updateShowStart(show.id, now - show.duration * 60L - 10L)
        assertThrows(IllegalArgumentException::class.java) { desk.admit(ticketId) }
        assertEquals("SOLD", desk.find(ticketId).status)

        updateShowStart(show.id, now - 600L)
        assertEquals("USED", desk.admit(ticketId).status)
        assertEquals("USED", desk.find(ticketId).status)
    }

    @Test
    fun refundKeepsTicketRejectsRepeatAndAllowsResale() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(3))
        val firstTicketId = boxOffice.history(viewer.id).single().tickets.first().id

        val refunded = desk.refund(firstTicketId)
        assertEquals(
            TicketInfo(firstTicketId, show.title, show.startsAt, 3, show.price, "REFUNDED"),
            refunded,
        )

        val (status, processedBy, processedAt) = readTicketRow(firstTicketId)
        assertEquals("REFUNDED", status)
        assertEquals(cashier.id, processedBy)
        assertNotNull(processedAt)
        assertTrue(processedAt!! > 0L)

        assertThrows(IllegalArgumentException::class.java) { desk.refund(firstTicketId) }
        assertThrows(IllegalArgumentException::class.java) { desk.admit(firstTicketId) }
        assertTrue(3 !in boxOffice.sold(show.id))

        boxOffice.sell(cashier.id, show, setOf(3))
        val resoldTicketId = boxOffice.history(cashier.id).single().tickets.first().id

        assertNotEquals(firstTicketId, resoldTicketId)
        assertEquals("REFUNDED", desk.find(firstTicketId).status)
        assertEquals("SOLD", desk.find(resoldTicketId).status)
        assertTrue(3 in boxOffice.sold(show.id))

        val row = desk.occupancy().single { it.showId == show.id }
        assertEquals(1, row.sold)
        assertEquals(0, row.used)
    }

    @Test
    fun refundRejectedAfterShowStart() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(6))
        val ticketId = boxOffice.history(viewer.id).single().tickets.first().id

        updateShowStart(show.id, Instant.now().epochSecond - 60L)

        assertThrows(IllegalArgumentException::class.java) { desk.refund(ticketId) }
        assertEquals("SOLD", desk.find(ticketId).status)
    }

    @Test
    fun occupancyListsAllShowsInOrderAndCountsSoldAndUsed() {
        val shows = boxOffice.shows()
        val first = shows.first()

        boxOffice.purchase(viewer.id, first, setOf(1, 2))
        val viewerTickets = boxOffice.history(viewer.id).single().tickets
        desk.admit(viewerTickets[0].id)
        desk.refund(viewerTickets[1].id)

        boxOffice.sell(cashier.id, first, setOf(3))

        val expected = shows.map { show ->
            if (show.id == first.id) {
                Occupancy(show.id, show.title, show.startsAt, sold = 2, used = 1, hall = show.hall)
            } else {
                Occupancy(show.id, show.title, show.startsAt, sold = 0, used = 0, hall = show.hall)
            }
        }
        assertEquals(expected, desk.occupancy())
    }

    @Test
    fun saleRequiresAnActiveCashier() {
        val show = boxOffice.shows().first()
        for (id in listOf(viewer.id, admin.id)) {
            assertThrows(IllegalArgumentException::class.java) { boxOffice.sell(id, show, setOf(1)) }
        }
        accounts.setCashier(admin.id, cashier.id, false)
        assertThrows(IllegalArgumentException::class.java) { boxOffice.sell(cashier.id, show, setOf(1)) }
        assertTrue(boxOffice.sold(show.id).isEmpty())
    }

    @Test
    fun otherRolesUnknownAndFormerCashierAreRejected() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(5))
        val ticketId = boxOffice.history(viewer.id).single().tickets.first().id

        val deniedDesks = listOf(
            TicketDesk(boxOffice.db, viewer.id),
            TicketDesk(boxOffice.db, admin.id),
            TicketDesk(boxOffice.db, 9999L),
        )
        for (denied in deniedDesks) {
            assertDeskDenied(denied, ticketId)
        }

        accounts.setCashier(admin.id, cashier.id, false)
        assertDeskDenied(desk, ticketId)
        accounts.setCashier(admin.id, cashier.id, true)

        assertEquals("SOLD", desk.find(ticketId).status)
    }

    @Test
    fun missingAndInvalidTicketIdsAreRejected() {
        for (id in listOf(0L, -1L, 9999L)) {
            assertThrows(IllegalArgumentException::class.java) { desk.find(id) }
            assertThrows(IllegalArgumentException::class.java) { desk.admit(id) }
            assertThrows(IllegalArgumentException::class.java) { desk.refund(id) }
        }
    }

    private fun assertDeskDenied(denied: TicketDesk, ticketId: Long) {
        assertThrows(IllegalArgumentException::class.java) { denied.find(ticketId) }
        assertThrows(IllegalArgumentException::class.java) { denied.admit(ticketId) }
        assertThrows(IllegalArgumentException::class.java) { denied.refund(ticketId) }
        assertThrows(IllegalArgumentException::class.java) { denied.occupancy() }
    }

    private fun readTicketRow(ticketId: Long): Triple<String, Long?, Long?> {
        return boxOffice.db.rawQuery(
            "SELECT status, processed_by, processed_at FROM tickets WHERE id = ?",
            arrayOf(ticketId.toString()),
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            Triple(
                cursor.getString(0),
                if (cursor.isNull(1)) null else cursor.getLong(1),
                if (cursor.isNull(2)) null else cursor.getLong(2),
            )
        }
    }

    private fun updateShowStart(showId: Long, startsAt: Long) {
        val values = ContentValues().apply { put("starts_at", startsAt) }
        assertEquals(1, boxOffice.db.update("shows", values, "id = ?", arrayOf(showId.toString())))
    }

    @Test
    fun salesAndPurchasesStaySeparateAfterRoleChanges() {
        val show = boxOffice.shows().first()
        boxOffice.purchase(viewer.id, show, setOf(1))
        accounts.setCashier(admin.id, viewer.id, true)
        assertTrue(boxOffice.history(viewer.id).isEmpty())
        boxOffice.sell(viewer.id, show, setOf(2))
        assertEquals(listOf(2), boxOffice.history(viewer.id).single().seats)
        accounts.setCashier(admin.id, viewer.id, false)
        assertEquals(listOf(1), boxOffice.history(viewer.id).single().seats)
        assertEquals(setOf(1, 2), boxOffice.sold(show.id))
    }
}
