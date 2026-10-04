package ru.volgin.kassa

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import java.time.Instant

/** Жанр спектакля. */
data class Genre(val id: Long, val name: String)

/** Пьеса в каталоге театра. Длительность задаётся в минутах. */
data class Play(
    val id: Long,
    val title: String,
    val description: String,
    val genreId: Long,
    val duration: Int,
    val age: Int,
)

/** Запланированный показ пьесы. Время начала — секунды Unix, цена — рубли, `hasTickets` — есть ли билеты. */
data class Slot(
    val id: Long,
    val playId: Long,
    val startsAt: Long,
    val price: Int,
    val hasTickets: Boolean = false,
    val hallId: Long = 1L,
)

/** Снимок каталога: жанры, пьесы, показы и залы. */
data class CatalogData(
    val genres: List<Genre>,
    val plays: List<Play>,
    val slots: List<Slot>,
    val halls: List<Hall> = emptyList(),
) {
    /** Индекс жанров по идентификатору. */
    val genreById = genres.associateBy { it.id }

    /** Индекс пьес по идентификатору. */
    val playById = plays.associateBy { it.id }

    /** Индекс показов по идентификатору. */
    val slotById = slots.associateBy { it.id }

    /** Индекс залов по идентификатору. */
    val hallById = halls.associateBy { it.id }
}

/**
 * Управление жанрами, пьесами, залами и показами в локальной базе SQLite.
 *
 * Все операции доступны только пользователю с ролью `ADMIN` в таблице `users`.
 * В методах сохранения `id = 0` означает создание новой записи.
 */
class Catalog(private val db: SQLiteDatabase, private val userId: Long) {

    /** Возвращает все жанры, пьесы, показы и залы из базы данных. */
    fun read(): CatalogData {
        requireAdmin()
        return CatalogData(
            genres = readGenres().sortedBy { it.name.lowercase(RuLocale) },
            plays = readPlays().sortedBy { it.title.lowercase(RuLocale) },
            slots = readSlots(),
            halls = readHalls().sortedBy { it.name.lowercase(RuLocale) },
        )
    }

    /** Создаёт новый жанр (`id = 0`) или обновляет существующий. */
    fun saveGenre(item: Genre) {
        inTransaction {
            require(item.id >= 0L) { "Некорректный идентификатор жанра." }
            val name = item.name.trim()
            require(name.isNotEmpty()) { "Укажите название жанра." }
            if (item.id > 0L && !exists("SELECT 1 FROM genres WHERE id = ?", item.id)) {
                throw IllegalArgumentException("Жанр не найден.")
            }
            require(!hasDuplicateGenreName(item.id, name)) {
                "Жанр с таким названием уже существует."
            }

            val values = ContentValues().apply { put("name", name) }
            if (item.id == 0L) {
                db.insertOrThrow("genres", null, values)
            } else {
                db.update("genres", values, "id = ?", arrayOf(item.id.toString()))
            }
        }
    }

    /** Создаёт новую пьесу (`id = 0`) или обновляет существующую. */
    fun savePlay(item: Play) {
        inTransaction {
            require(item.id >= 0L) { "Некорректный идентификатор пьесы." }
            val title = item.title.trim()
            val description = item.description.trim()
            require(title.isNotEmpty()) { "Укажите название пьесы." }
            require(item.genreId > 0L && exists("SELECT 1 FROM genres WHERE id = ?", item.genreId)) {
                "Жанр не найден."
            }
            require(item.duration in 1..MaxDurationMinutes) {
                "Длительность пьесы должна быть от 1 до $MaxDurationMinutes минут."
            }
            require(item.age in AgeRatings) {
                "Выберите 0+, 6+, 12+, 16+ или 18+."
            }

            val values = ContentValues().apply {
                put("title", title)
                put("description", description)
                put("genre_id", item.genreId)
                put("duration", item.duration)
                put("age", item.age)
            }
            if (item.id == 0L) {
                db.insertOrThrow("plays", null, values)
            } else {
                val previousDuration = findPlayDuration(item.id)
                    ?: throw IllegalArgumentException("Пьеса не найдена.")
                db.update("plays", values, "id = ?", arrayOf(item.id.toString()))
                if (previousDuration != item.duration) {
                    checkSchedule("Изменение длительности приводит к пересечению показов в зале.")
                }
            }
        }
    }

    /** Создаёт новый зал (`id = 0`) или обновляет существующий. */
    fun saveHall(item: Hall) {
        inTransaction {
            require(item.id >= 0L) { "Некорректный идентификатор зала." }
            val name = item.name.trim()
            require(name.isNotEmpty()) { "Укажите название зала." }
            require(item.rows in 1..MaxRows) {
                "Число рядов должно быть от 1 до $MaxRows."
            }
            require(item.seatsPerRow in 1..MaxSeatsPerRow) {
                "Число мест в ряду должно быть от 1 до $MaxSeatsPerRow."
            }

            val existing = if (item.id > 0L) {
                findHall(item.id) ?: throw IllegalArgumentException("Зал не найден.")
            } else {
                null
            }
            require(!hasDuplicateHallName(item.id, name)) {
                "Зал с таким названием уже существует."
            }
            if (existing != null && (existing.rows != item.rows || existing.seatsPerRow != item.seatsPerRow)) {
                require(!hallHasTickets(item.id)) {
                    "Нельзя изменить размеры зала, на показы в котором уже проданы билеты."
                }
            }

            val values = ContentValues().apply {
                put("name", name)
                put("rows", item.rows)
                put("seats_per_row", item.seatsPerRow)
            }
            if (item.id == 0L) {
                db.insertOrThrow("halls", null, values)
            } else {
                db.update("halls", values, "id = ?", arrayOf(item.id.toString()))
            }
        }
    }

    /** Создаёт новый показ (`id = 0`) или обновляет существующий. */
    fun saveSlot(item: Slot) {
        inTransaction {
            require(item.id >= 0L) { "Некорректный идентификатор показа." }
            require(item.startsAt > Instant.now().epochSecond) { "Начало показа должно быть в будущем." }
            require(item.price in 1..MaxPriceRubles) { "Укажите цену от 1 до 1 000 000 рублей." }
            require(exists("SELECT 1 FROM plays WHERE id = ?", item.playId)) { "Пьеса не найдена." }
            require(item.hallId > 0L && exists("SELECT 1 FROM halls WHERE id = ?", item.hallId)) {
                "Зал не найден."
            }

            if (item.id > 0L) {
                val existing = findSlot(item.id)
                    ?: throw IllegalArgumentException("Показ не найден.")
                if (existing.hasTickets) {
                    require(existing.startsAt == item.startsAt) {
                        "Нельзя перенести показ, на который уже проданы билеты."
                    }
                    require(existing.playId == item.playId) {
                        "Нельзя сменить пьесу для показа, на который уже проданы билеты."
                    }
                    require(existing.hallId == item.hallId) {
                        "Нельзя сменить зал для показа, на который уже проданы билеты."
                    }
                }
            }

            val values = ContentValues().apply {
                put("play_id", item.playId)
                put("hall_id", item.hallId)
                put("starts_at", item.startsAt)
                put("price", item.price)
            }
            if (item.id == 0L) {
                db.insertOrThrow("shows", null, values)
            } else {
                db.update("shows", values, "id = ?", arrayOf(item.id.toString()))
            }
            checkSchedule("Показ пересекается с другим показом в зале.")
        }
    }

    /** Удаляет жанр, если к нему не привязаны пьесы. */
    fun deleteGenre(id: Long) {
        inTransaction {
            require(id > 0L) { "Некорректный идентификатор жанра." }
            require(exists("SELECT 1 FROM genres WHERE id = ?", id)) { "Жанр не найден." }
            require(!exists("SELECT 1 FROM plays WHERE genre_id = ?", id)) {
                "Нельзя удалить жанр, к которому привязаны пьесы."
            }
            db.delete("genres", "id = ?", arrayOf(id.toString()))
        }
    }

    /** Удаляет пьесу, если для неё нет показов. */
    fun deletePlay(id: Long) {
        inTransaction {
            require(id > 0L) { "Некорректный идентификатор пьесы." }
            require(exists("SELECT 1 FROM plays WHERE id = ?", id)) { "Пьеса не найдена." }
            require(!exists("SELECT 1 FROM shows WHERE play_id = ?", id)) {
                "Нельзя удалить пьесу, для которой запланированы показы."
            }
            db.delete("plays", "id = ?", arrayOf(id.toString()))
        }
    }

    /** Удаляет зал, если в нём нет показов. */
    fun deleteHall(id: Long) {
        inTransaction {
            require(id > 0L) { "Некорректный идентификатор зала." }
            require(exists("SELECT 1 FROM halls WHERE id = ?", id)) { "Зал не найден." }
            require(!exists("SELECT 1 FROM shows WHERE hall_id = ?", id)) {
                "Нельзя удалить зал, в котором запланированы показы."
            }
            db.delete("halls", "id = ?", arrayOf(id.toString()))
        }
    }

    /** Удаляет показ, если на него нет заказов и билетов. */
    fun deleteSlot(id: Long) {
        inTransaction {
            require(id > 0L) { "Некорректный идентификатор показа." }
            require(exists("SELECT 1 FROM shows WHERE id = ?", id)) { "Показ не найден." }
            require(!hasTickets(id) && !exists("SELECT 1 FROM orders WHERE show_id = ?", id)) {
                "Нельзя удалить показ, на который уже проданы билеты."
            }
            db.delete("shows", "id = ?", arrayOf(id.toString()))
        }
    }

    private fun readGenres(): List<Genre> {
        return db.rawQuery("SELECT id, name FROM genres ORDER BY id", null)
            .use { cursor ->
                buildList {
                    while (cursor.moveToNext()) {
                        add(Genre(id = cursor.getLong(0), name = cursor.getString(1)))
                    }
                }
            }
    }

    private fun readPlays(): List<Play> {
        val sql = """
            SELECT id, title, description, genre_id, duration, age
            FROM plays
            ORDER BY id
        """.trimIndent()
        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        Play(
                            id = cursor.getLong(0),
                            title = cursor.getString(1),
                            description = cursor.getString(2),
                            genreId = cursor.getLong(3),
                            duration = cursor.getInt(4),
                            age = cursor.getInt(5),
                        ),
                    )
                }
            }
        }
    }

    private fun readHalls(): List<Hall> {
        val sql = "SELECT id, name, rows, seats_per_row FROM halls ORDER BY id"
        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(readHall(cursor))
                }
            }
        }
    }

    private fun readSlots(): List<Slot> {
        val sql = "$SLOT_SELECT ORDER BY s.starts_at ASC, s.id ASC"
        return db.rawQuery(sql, null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(readSlot(cursor))
                }
            }
        }
    }

    private fun requireAdmin() {
        val role = db.rawQuery(
            "SELECT role FROM users WHERE id = ?",
            arrayOf(userId.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
        require(role == ADMIN_ROLE) { "Доступ разрешён только администратору." }
    }

    private fun inTransaction(block: () -> Unit) {
        db.beginTransaction()
        try {
            requireAdmin()
            block()
            db.setTransactionSuccessful()
        } catch (e: SQLiteConstraintException) {
            throw IllegalArgumentException("Операция нарушает ограничения базы данных.", e)
        } finally {
            db.endTransaction()
        }
    }

    private fun exists(sql: String, id: Long): Boolean {
        return db.rawQuery(sql, arrayOf(id.toString())).use { it.moveToFirst() }
    }

    private fun hasTickets(showId: Long): Boolean {
        return exists("SELECT 1 FROM tickets WHERE show_id = ? LIMIT 1", showId)
    }

    private fun hallHasTickets(hallId: Long): Boolean {
        return exists(
            "SELECT 1 FROM tickets t JOIN shows s ON s.id = t.show_id WHERE s.hall_id = ? LIMIT 1",
            hallId,
        )
    }

    private fun hasDuplicateGenreName(currentId: Long, name: String): Boolean {
        return db.rawQuery("SELECT id, name FROM genres", null).use { cursor ->
            while (cursor.moveToNext()) {
                val existingId = cursor.getLong(0)
                val existingName = cursor.getString(1)
                if (existingId != currentId && existingName.equals(name, ignoreCase = true)) {
                    return@use true
                }
            }
            false
        }
    }

    private fun hasDuplicateHallName(currentId: Long, name: String): Boolean {
        return db.rawQuery("SELECT id, name FROM halls", null).use { cursor ->
            while (cursor.moveToNext()) {
                val existingId = cursor.getLong(0)
                val existingName = cursor.getString(1)
                if (existingId != currentId && existingName.equals(name, ignoreCase = true)) {
                    return@use true
                }
            }
            false
        }
    }

    private fun findHall(hallId: Long): Hall? {
        if (hallId <= 0L) return null
        val sql = "SELECT id, name, rows, seats_per_row FROM halls WHERE id = ?"
        return db.rawQuery(sql, arrayOf(hallId.toString())).use { cursor ->
            if (cursor.moveToFirst()) readHall(cursor) else null
        }
    }

    private fun readHall(cursor: Cursor) = Hall(
        id = cursor.getLong(0),
        name = cursor.getString(1),
        rows = cursor.getInt(2),
        seatsPerRow = cursor.getInt(3),
    )

    private fun findPlayDuration(playId: Long): Int? {
        if (playId <= 0L) return null
        return db.rawQuery(
            "SELECT duration FROM plays WHERE id = ?",
            arrayOf(playId.toString()),
        ).use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else null
        }
    }

    private fun findSlot(slotId: Long): Slot? {
        val sql = "$SLOT_SELECT WHERE s.id = ?"
        return db.rawQuery(sql, arrayOf(slotId.toString())).use { cursor ->
            if (cursor.moveToFirst()) readSlot(cursor) else null
        }
    }

    private fun readSlot(cursor: Cursor) = Slot(
        id = cursor.getLong(0),
        playId = cursor.getLong(1),
        startsAt = cursor.getLong(2),
        price = cursor.getInt(3),
        hasTickets = cursor.getInt(4) != 0,
        hallId = cursor.getLong(5),
    )

    // Проверяем новое расписание внутри каждого зала до фиксации транзакции. При конфликте SQLite откатит запись.
    private fun checkSchedule(message: String) {
        val sql = """
            SELECT s.hall_id, s.starts_at, p.duration
            FROM shows s JOIN plays p ON p.id = s.play_id
            ORDER BY s.hall_id, s.starts_at, s.id
        """.trimIndent()
        db.rawQuery(sql, null).use { cursor ->
            var previousHallId: Long? = null
            var previousEnd = Long.MIN_VALUE
            while (cursor.moveToNext()) {
                val hallId = cursor.getLong(0)
                val start = cursor.getLong(1)
                if (hallId != previousHallId) {
                    previousHallId = hallId
                    previousEnd = Long.MIN_VALUE
                }
                require(start >= previousEnd) { message }
                previousEnd = endSeconds(start, cursor.getInt(2))
            }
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

    private companion object {
        const val ADMIN_ROLE = "ADMIN"
        const val SECONDS_PER_MINUTE = 60L
        const val SLOT_SELECT =
            "SELECT s.id, s.play_id, s.starts_at, s.price, " +
                "EXISTS(SELECT 1 FROM tickets t WHERE t.show_id = s.id), s.hall_id " +
                "FROM shows s"
    }
}
