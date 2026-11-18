package ru.volgin.kassa

import java.time.ZoneId

internal const val MaxRows = 20
internal const val MaxSeatsPerRow = 12

/**
 * Театральный зал с прямоугольной схемой рассадки.
 *
 * @property id идентификатор зала в таблице `halls`.
 * @property name название зала.
 * @property rows число рядов.
 * @property seatsPerRow число мест в одном ряду.
 */
data class Hall(val id: Long, val name: String, val rows: Int, val seatsPerRow: Int) {
    /** Общая вместимость зала. */
    val capacity: Int get() = rows * seatsPerRow
}

internal val SmallHall = Hall(1, "Малый зал", 4, 5)

internal const val MaxDurationMinutes = 1440
internal const val MaxPriceRubles = 1_000_000
internal val AgeRatings = listOf(0, 6, 12, 16, 18)
internal val MoscowZone = ZoneId.of("Europe/Moscow")

/** Показ с ценой одного места в рублях и временем начала в секундах Unix. */
data class Show(
    val id: Long,
    val title: String,
    val genre: String,
    val description: String,
    val startsAt: Long,
    val price: Int,
    val playId: Long = 0,
    val duration: Int = 120,
    val age: Int = 0,
    val hall: Hall = SmallHall
)

/**
 * Билет в составе оформленного заказа.
 *
 * @property id номер билета в таблице `tickets`.
 * @property seat сквозной номер места в зале.
 * @property price цена билета в рублях, зафиксированная на момент покупки.
 * @property status код состояния билета (`SOLD`, `USED` или `REFUNDED`).
 */
data class Ticket(val id: Long, val seat: Int, val price: Int, val status: String)

/** Возвращённые билеты остаются в истории, но исключаются из суммы. */
data class Receipt(val id: Long, val show: Show, val tickets: List<Ticket>) {
    /** Номера всех мест заказа, включая возвращённые. */
    val seats = tickets.map { it.seat }

    /** Итоговая стоимость заказа в рублях без учёта возвращённых билетов. */
    val total = tickets.filter { it.status != "REFUNDED" }.sumOf { it.price }
}

/** Проверяет выбор до записи заказа. Занятость мест контролирует сама база. */
fun validatePurchase(show: Show, seats: Set<Int>, now: Long) {
    require(show.startsAt > now) { "Продажа закончилась" }
    require(seats.isNotEmpty()) { "Выберите место" }
    require(seats.all { it in 1..show.hall.capacity }) { "Такого места в зале нет" }
    require(show.price in 1..Int.MAX_VALUE / seats.size) { "Некорректная цена" }
}

/** Стоимость выбранных мест по единому тарифу показа. */
fun ticketTotal(price: Int, count: Int): Int = price * count

/** Время окончания показа в секундах Unix. */
internal fun endSeconds(startsAt: Long, durationMinutes: Int): Long {
    val durationSeconds = durationMinutes.toLong() * 60L
    return try {
        Math.addExact(startsAt, durationSeconds)
    } catch (e: ArithmeticException) {
        throw IllegalArgumentException("Некорректное время окончания показа.", e)
    }
}
