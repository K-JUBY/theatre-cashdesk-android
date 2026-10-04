package ru.volgin.kassa

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import java.time.Instant

/** Сведения о билете для рабочего места кассира. */
data class TicketInfo(
    val id: Long,
    val title: String,
    val startsAt: Long,
    val seat: Int,
    val price: Int,
    val status: String,
    val hall: Hall = SmallHall,
)

/** Загрузка показа: число действующих (`SOLD` и `USED`) и использованных билетов. */
data class Occupancy(
    val showId: Long,
    val title: String,
    val startsAt: Long,
    val sold: Int,
    val used: Int,
    val hall: Hall,
)

/**
 * Операции кассира над билетами в локальной базе SQLite.
 *
 * Все методы проверяют, что пользователь имеет роль `CASHIER`.
 */
class TicketDesk(private val db: SQLiteDatabase, private val cashierId: Long) {

    /** Находит билет по номеру. */
    fun find(id: Long): TicketInfo {
        requireCashier()
        require(id > 0L) { "Укажите корректный номер билета." }
        return readTicket(id)?.info ?: throw IllegalArgumentException("Билет не найден.")
    }

    /** Отмечает проход зрителя (`SOLD -> USED`), пока показ не закончился. */
    fun admit(id: Long): TicketInfo {
        return inTransaction {
            require(id > 0L) { "Укажите корректный номер билета." }
            val record = readTicket(id) ?: throw IllegalArgumentException("Билет не найден.")
            when (record.info.status) {
                STATUS_USED -> throw IllegalArgumentException("Билет уже использован.")
                STATUS_REFUNDED -> throw IllegalArgumentException("Билет уже возвращён.")
                STATUS_SOLD -> Unit
                else -> throw IllegalArgumentException("Нельзя отметить проход по этому билету.")
            }

            val now = Instant.now().epochSecond
            val endsAt = endSeconds(record.info.startsAt, record.duration)
            require(now < endsAt) { "Показ уже закончился." }

            transitionTicket(id, STATUS_USED, now)
            record.info.copy(status = STATUS_USED)
        }
    }

    /** Оформляет возврат билета (`SOLD -> REFUNDED`) до начала показа без удаления строки. */
    fun refund(id: Long): TicketInfo {
        return inTransaction {
            require(id > 0L) { "Укажите корректный номер билета." }
            val record = readTicket(id) ?: throw IllegalArgumentException("Билет не найден.")
            when (record.info.status) {
                STATUS_USED -> throw IllegalArgumentException("Использованный билет нельзя вернуть.")
                STATUS_REFUNDED -> throw IllegalArgumentException("Билет уже возвращён.")
                STATUS_SOLD -> Unit
                else -> throw IllegalArgumentException("Нельзя вернуть этот билет.")
            }

            val now = Instant.now().epochSecond
            require(now < record.info.startsAt) { "Возврат возможен только до начала показа." }

            transitionTicket(id, STATUS_REFUNDED, now)
            record.info.copy(status = STATUS_REFUNDED)
        }
    }

    /** Возвращает загрузку всех показов в порядке времени начала. */
    fun occupancy(): List<Occupancy> {
        requireCashier()
        val sql = """
            SELECT s.id,
                   p.title,
                   s.starts_at,
                   COUNT(CASE WHEN t.status IN ('$STATUS_SOLD', '$STATUS_USED') THEN 1 END),
                   COUNT(CASE WHEN t.status = '$STATUS_USED' THEN 1 END),
                   $HallColumns
            FROM shows s
            JOIN plays p ON p.id = s.play_id
            JOIN halls h ON h.id = s.hall_id
            LEFT JOIN tickets t ON t.show_id = s.id
            GROUP BY s.id, p.title, s.starts_at
            ORDER BY s.starts_at ASC, s.id ASC
        """.trimIndent()

        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        Occupancy(
                            showId = cursor.getLong(0),
                            title = cursor.getString(1),
                            startsAt = cursor.getLong(2),
                            sold = cursor.getInt(3),
                            used = cursor.getInt(4),
                            hall = cursor.readHall(),
                        ),
                    )
                }
            }
        }
    }

    private fun requireCashier() {
        db.rawQuery(
            "SELECT role FROM users WHERE id = ?",
            arrayOf(cashierId.toString()),
        ).use { cursor ->
            require(cursor.moveToFirst()) { "Доступ разрешён только кассиру." }
            require(cursor.getString(0) == ROLE_CASHIER) { "Доступ разрешён только кассиру." }
        }
    }

    private fun readTicket(id: Long): TicketRecord? {
        val sql = """
            SELECT t.id, p.title, s.starts_at, t.seat, t.price, t.status, p.duration, $HallColumns
            FROM tickets t
            JOIN shows s ON s.id = t.show_id
            JOIN plays p ON p.id = s.play_id
            JOIN halls h ON h.id = s.hall_id
            WHERE t.id = ?
        """.trimIndent()

        return db.rawQuery(sql, arrayOf(id.toString())).use { cursor ->
            if (!cursor.moveToFirst()) {
                null
            } else {
                TicketRecord(
                    info = TicketInfo(
                        id = cursor.getLong(0),
                        title = cursor.getString(1),
                        startsAt = cursor.getLong(2),
                        seat = cursor.getInt(3),
                        price = cursor.getInt(4),
                        status = cursor.getString(5),
                            hall = cursor.readHall(),
                    ),
                    duration = cursor.getInt(6),
                )
            }
        }
    }

    private fun transitionTicket(id: Long, targetStatus: String, now: Long) {
        val values = ContentValues().apply {
            put("status", targetStatus)
            put("processed_by", cashierId)
            put("processed_at", now)
        }
        val updated = db.update(
            "tickets",
            values,
            "id = ? AND status = ?",
            arrayOf(id.toString(), STATUS_SOLD),
        )
        require(updated == 1) { "Билет уже обработан. Обновите данные." }
    }

    private fun <T> inTransaction(block: () -> T): T {
        db.beginTransaction()
        try {
            requireCashier()
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
        }
    }

    private fun endSeconds(startsAt: Long, durationMinutes: Int): Long {
        val durationSeconds = durationMinutes.toLong() * SECONDS_PER_MINUTE
        return try {
            Math.addExact(startsAt, durationSeconds)
        } catch (e: ArithmeticException) {
            throw IllegalArgumentException("Некорректное время окончания показа.", e)
        }
    }

    private data class TicketRecord(
        val info: TicketInfo,
        val duration: Int,
    )

    private companion object {
        const val ROLE_CASHIER = "CASHIER"
        const val STATUS_SOLD = "SOLD"
        const val STATUS_USED = "USED"
        const val STATUS_REFUNDED = "REFUNDED"
        const val SECONDS_PER_MINUTE = 60L
    }
}
