package ru.volgin.kassa

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PurchaseTest {
    private val show = Show(1, "Ревизор", "Комедия", "", 100, 750)

    @Test fun firstAndLastSeat() {
        val seats = setOf(1, 20)
        validatePurchase(show, seats, 99)
        assertEquals(1500, ticketTotal(show.price, seats.size))
    }

    @Test fun emptyOrder() = reject(emptySet())

    @Test fun invalidSeat() {
        reject(setOf(0, 1))
        reject(setOf(20, 21))
    }

    @Test fun salesCloseAtStart() {
        reject(setOf(1), now = 100)
        reject(setOf(1), now = 101)
    }

    @Test fun invalidPrice() {
        reject(setOf(1), price = 0)
        reject(setOf(1, 2), price = Int.MAX_VALUE)
    }

    private fun reject(seats: Set<Int>, now: Long = 99, price: Int = show.price) {
        assertThrows(IllegalArgumentException::class.java) {
            validatePurchase(show.copy(price = price), seats, now)
        }
    }
}
