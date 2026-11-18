package ru.volgin.kassa

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import android.database.sqlite.SQLiteOpenHelper
import java.time.Instant
import java.time.LocalDate

/**
 * Доступ к локальной базе SQLite театральной кассы.
 *
 * Все операции выполняются синхронно. Время показов и заказов хранится
 * в секундах Unix, стоимость билетов указана в целых рублях.
 */
class BoxOffice(context: Context, name: String? = DB_NAME) : AutoCloseable {
    private val dbHelper = BoxOfficeDbHelper(context.applicationContext, name)

    internal val db: SQLiteDatabase get() = dbHelper.writableDatabase

    override fun close() = dbHelper.close()

    /**
     * Возвращает список всех показов, отсортированный по времени начала и id.
     */
    fun shows(): List<Show> {
        val db = dbHelper.readableDatabase
        val sql = "$SHOW_SELECT ORDER BY s.starts_at ASC, s.id ASC"

        return db.rawQuery(sql, null).use { cursor ->
            val cols = ShowColumns(cursor)
            buildList {
                while (cursor.moveToNext()) {
                    add(cols.read(cursor))
                }
            }
        }
    }

    /**
     * Возвращает номера проданных мест для указанного показа в порядке возрастания.
     */
    fun sold(showId: Long): Set<Int> {
        return querySoldSeats(dbHelper.readableDatabase, showId)
    }

    /**
     * Оформляет покупку указанных мест на показ в одной транзакции для зрителя.
     *
     * Внутри транзакции сверяются актуальные `playId`, дата и цена показа,
     * проверяется [validatePurchase], роль зрителя и свободные места.
     *
     * @throws IllegalArgumentException если показ изменился, не найден или часть мест уже занята.
     */
    fun purchase(userId: Long, show: Show, seats: Set<Int>) =
        createOrder(userId, show, seats, Role.VIEWER)

    /** При продаже в кассе заказ записывается на сотрудника. */
    fun sell(cashierId: Long, show: Show, seats: Set<Int>) =
        createOrder(cashierId, show, seats, Role.CASHIER)

    private fun createOrder(userId: Long, show: Show, seats: Set<Int>, role: Role) {
        val db = dbHelper.writableDatabase
        try {
            db.transaction {
                val currentShow = findShow(db, show.id)
                    ?: throw IllegalArgumentException("Показ не найден.")
                requireShowMatches(currentShow, show)

                val now = Instant.now().epochSecond
                validatePurchase(currentShow, seats, now)
                requireRole(db, userId, role)

                val conflicts = seats.intersect(querySoldSeats(db, currentShow.id)).sorted()
                require(conflicts.isEmpty()) {
                    "Места уже проданы: ${conflicts.joinToString(", ")}."
                }

                insertOrder(db, userId, currentShow, seats.sorted(), now, role)
            }
        } catch (e: SQLiteConstraintException) {
            throw IllegalArgumentException(
                "Не удалось оформить заказ: одно или несколько мест уже заняты или указаны неверно.",
                e,
            )
        }
    }

    /**
     * Возвращает покупки зрителя или продажи кассира для текущей роли.
     *
     * Цена билета и итоговая сумма в чеке берутся из фактически сохранённых строк `tickets`.
     */
    fun history(userId: Long): List<Receipt> {
        val db = dbHelper.readableDatabase
        val sql = """
            SELECT ${showColumns("t.price")},
                   o.id AS order_id,
                   t.id AS ticket_id, t.status, t.seat AS seat
            FROM orders o
            JOIN users u ON u.id = o.user_id
            JOIN shows s ON s.id = o.show_id
            $SHOW_JOINS
            JOIN tickets t ON t.order_id = o.id AND t.show_id = o.show_id
            WHERE u.id = ? AND o.order_role = u.role
            ORDER BY o.created_at DESC, o.id DESC, t.seat ASC
        """.trimIndent()

        val receipts = LinkedHashMap<Long, ReceiptBuilder>()
        db.rawQuery(sql, arrayOf(userId.toString())).use { cursor ->
            val showCols = ShowColumns(cursor)
            val orderIdCol = cursor.getColumnIndexOrThrow("order_id")
            val seatCol = cursor.getColumnIndexOrThrow("seat")

            val ticketIdCol = cursor.getColumnIndexOrThrow("ticket_id")
            val statusCol = cursor.getColumnIndexOrThrow("status")
            while (cursor.moveToNext()) {
                val ticketPrice = cursor.getInt(showCols.price)
                val orderId = cursor.getLong(orderIdCol)
                val seat = cursor.getInt(seatCol)

                val builder = receipts.getOrPut(orderId) {
                    ReceiptBuilder(
                        id = orderId,
                        show = showCols.read(cursor),
                    )
                }
                builder.tickets.add(Ticket(cursor.getLong(ticketIdCol), seat, ticketPrice, cursor.getString(statusCol)))
            }
        }

        return receipts.values.map { it.build() }
    }

    private fun requireShowMatches(currentShow: Show, expected: Show) {
        // Повторно сверяем параметры карточки, чтобы не продать билет по устаревшим данным.
        require(currentShow.playId == expected.playId) {
            "Спектакль показа изменился. Обновите афишу и повторите покупку."
        }
        require(currentShow.startsAt == expected.startsAt) {
            "Время показа изменилось. Обновите афишу и повторите покупку."
        }
        require(currentShow.hall == expected.hall) {
            "Зал изменился. Выберите места заново."
        }
        require(currentShow.price == expected.price) {
            "Цена билета изменилась. Обновите афишу и повторите покупку."
        }
    }

    private fun requireRole(db: SQLiteDatabase, userId: Long, role: Role) {
        db.rawQuery(
            "SELECT 1 FROM users WHERE id = ? AND role = ?",
            arrayOf(userId.toString(), role.name),
        ).use { cursor ->
            require(cursor.moveToFirst()) { "Нет прав для оформления заказа." }
        }
    }

    private fun insertOrder(
        db: SQLiteDatabase,
        userId: Long,
        show: Show,
        sortedSeats: List<Int>,
        createdAt: Long,
        role: Role,
    ) {
        val orderValues = ContentValues().apply {
            put("user_id", userId)
            put("show_id", show.id)
            put("created_at", createdAt)
            put("order_role", role.name)
        }
        val orderId = db.insertOrThrow("orders", null, orderValues)

        for (seat in sortedSeats) {
            val ticketValues = ContentValues().apply {
                put("order_id", orderId)
                put("show_id", show.id)
                put("seat", seat)
                put("price", show.price)
            }
            db.insertOrThrow("tickets", null, ticketValues)
        }
    }

    private fun findShow(db: SQLiteDatabase, showId: Long): Show? {
        val sql = "$SHOW_SELECT WHERE s.id = ?"

        return db.rawQuery(sql, arrayOf(showId.toString())).use { cursor ->
            if (cursor.moveToFirst()) ShowColumns(cursor).read(cursor) else null
        }
    }

    private class ShowColumns(cursor: Cursor) {
        val id = cursor.getColumnIndexOrThrow("show_id")
        val title = cursor.getColumnIndexOrThrow("play_title")
        val genre = cursor.getColumnIndexOrThrow("genre_name")
        val description = cursor.getColumnIndexOrThrow("play_description")
        val startsAt = cursor.getColumnIndexOrThrow("starts_at")
        val price = cursor.getColumnIndexOrThrow("price")
        val playId = cursor.getColumnIndexOrThrow("play_id")
        val duration = cursor.getColumnIndexOrThrow("duration")
        val age = cursor.getColumnIndexOrThrow("age")

        fun read(cursor: Cursor): Show = Show(
            id = cursor.getLong(id),
            title = cursor.getString(title),
            genre = cursor.getString(genre),
            description = cursor.getString(description),
            startsAt = cursor.getLong(startsAt),
            price = cursor.getInt(price),
            playId = cursor.getLong(playId),
            duration = cursor.getInt(duration),
            age = cursor.getInt(age),
            hall = cursor.readHall(),
        )
    }

    private fun querySoldSeats(db: SQLiteDatabase, showId: Long): Set<Int> {
        val sql = """
            SELECT seat
            FROM tickets
            WHERE show_id = ? AND status != 'REFUNDED'
            ORDER BY seat ASC
        """.trimIndent()

        return db.rawQuery(sql, arrayOf(showId.toString())).use { cursor ->
            val seatCol = cursor.getColumnIndexOrThrow("seat")
            linkedSetOf<Int>().apply {
                while (cursor.moveToNext()) {
                    add(cursor.getInt(seatCol))
                }
            }
        }
    }

    private class ReceiptBuilder(
        val id: Long,
        val show: Show,
        val tickets: MutableList<Ticket> = mutableListOf(),
    ) {
        fun build() = Receipt(id, show, tickets.toList())
    }

    private class BoxOfficeDbHelper(context: Context, name: String?) :
        SQLiteOpenHelper(context, name, null, DB_VERSION) {

        override fun onConfigure(db: SQLiteDatabase) {
            super.onConfigure(db)
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE genres (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE CHECK(length(trim(name)) > 0)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE plays (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    title TEXT NOT NULL CHECK(length(trim(title)) > 0),
                    description TEXT NOT NULL,
                    genre_id INTEGER NOT NULL REFERENCES genres(id),
                    duration INTEGER NOT NULL DEFAULT 120,
                    age INTEGER NOT NULL DEFAULT 0
                )
                """.trimIndent(),
            )
            createSchedule(db)
            createSalesTables(db)
            seedInitialData(db)
            Accounts.ensureDemoAccounts(db)
            Accounts.seedCashier(db)
        }

        private fun createSchedule(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE halls (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    name TEXT NOT NULL UNIQUE CHECK(length(trim(name)) > 0),
                    rows INTEGER NOT NULL CHECK(rows BETWEEN 1 AND $MaxRows),
                    seats_per_row INTEGER NOT NULL CHECK(seats_per_row BETWEEN 1 AND $MaxSeatsPerRow)
                )
                """.trimIndent(),
            )
            db.execSQL("INSERT INTO halls VALUES (1, 'Малый зал', 4, 5), (2, 'Большой зал', 6, 8), (3, 'Камерный зал', 3, 4)")
            db.execSQL(
                """
                CREATE TABLE shows (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    play_id INTEGER NOT NULL REFERENCES plays(id),
                    hall_id INTEGER NOT NULL REFERENCES halls(id),
                    starts_at INTEGER NOT NULL,
                    price INTEGER NOT NULL CHECK(price > 0)
                )
                """.trimIndent(),
            )
        }

        private fun createSalesTables(db: SQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE users (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    login TEXT NOT NULL UNIQUE CHECK(length(trim(login)) > 0),
                    name TEXT NOT NULL CHECK(length(trim(name)) > 0),
                    role TEXT NOT NULL CHECK(role IN ('VIEWER', 'ADMIN', 'CASHIER')),
                    password_salt TEXT NOT NULL DEFAULT '',
                    password_hash TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE orders (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    user_id INTEGER NOT NULL REFERENCES users(id),
                    show_id INTEGER NOT NULL REFERENCES shows(id),
                    created_at INTEGER NOT NULL,
                    order_role TEXT NOT NULL DEFAULT 'VIEWER' CHECK(order_role IN ('VIEWER', 'CASHIER')),
                    UNIQUE(id, show_id)
                )
                """.trimIndent(),
            )
            db.execSQL(
                """
                CREATE TABLE tickets (
                    id INTEGER PRIMARY KEY AUTOINCREMENT,
                    order_id INTEGER NOT NULL,
                    show_id INTEGER NOT NULL,
                    seat INTEGER NOT NULL CHECK(seat > 0),
                    price INTEGER NOT NULL CHECK(price > 0),
                    status TEXT NOT NULL DEFAULT 'SOLD' CHECK(status IN ('SOLD', 'USED', 'REFUNDED')),
                    processed_by INTEGER REFERENCES users(id),
                    processed_at INTEGER,
                    FOREIGN KEY (order_id, show_id) REFERENCES orders(id, show_id) ON DELETE CASCADE
                )
                """.trimIndent(),
            )

            db.execSQL(
                """
                CREATE TRIGGER check_ticket_seat BEFORE INSERT ON tickets
                WHEN NEW.seat > (SELECT h.rows * h.seats_per_row FROM shows s
                                 JOIN halls h ON h.id = s.hall_id WHERE s.id = NEW.show_id)
                BEGIN SELECT RAISE(ABORT, 'Seat outside hall'); END
                """.trimIndent(),
            )
            db.execSQL("CREATE UNIQUE INDEX occupied_seats ON tickets(show_id, seat) WHERE status != 'REFUNDED'")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) upgradeToV2(db)
            if (oldVersion < 5) upgradeToV5(db, oldVersion)
        }

        private fun upgradeToV5(db: SQLiteDatabase, oldVersion: Int) {
            db.execSQL("DROP TRIGGER IF EXISTS check_ticket_seat")
            db.execSQL("DROP INDEX IF EXISTS occupied_seats")
            db.execSQL("ALTER TABLE tickets RENAME TO old_tickets")
            db.execSQL("ALTER TABLE orders RENAME TO old_orders")
            db.execSQL("ALTER TABLE users RENAME TO old_users")
            if (oldVersion < 4) {
                db.execSQL("ALTER TABLE shows RENAME TO old_shows")
                createSchedule(db)
                db.execSQL("INSERT INTO shows (id, play_id, hall_id, starts_at, price) SELECT id, play_id, 1, starts_at, price FROM old_shows")
            }
            createSalesTables(db)
            // Заблокированные сотрудники не получают служебный доступ при обновлении.
            val role = if (oldVersion >= 3) "CASE WHEN blocked = 1 THEN 'VIEWER' ELSE role END" else "role"
            db.execSQL("""
                INSERT INTO users (id, login, name, role, password_salt, password_hash)
                SELECT id, login, name, $role, password_salt, password_hash FROM old_users
            """.trimIndent())
            // В прежней схеме роль на момент оформления заказа не записывалась.
            db.execSQL("""
                INSERT INTO orders (id, user_id, show_id, created_at, order_role)
                SELECT o.id, o.user_id, o.show_id, o.created_at,
                       CASE WHEN u.role = 'CASHIER' THEN 'CASHIER' ELSE 'VIEWER' END
                FROM old_orders o JOIN old_users u ON u.id = o.user_id
            """.trimIndent())
            val ticketColumns = "id, order_id, show_id, seat, price" +
                if (oldVersion >= 3) ", status, processed_by, processed_at" else ""
            db.execSQL("INSERT INTO tickets ($ticketColumns) SELECT $ticketColumns FROM old_tickets")
            db.execSQL("DROP TABLE old_tickets")
            db.execSQL("DROP TABLE old_orders")
            if (oldVersion < 4) db.execSQL("DROP TABLE old_shows")
            db.execSQL("DROP TABLE old_users")
            if (oldVersion < 3) Accounts.seedCashier(db)
            if (oldVersion == 3) addDemoPerformances(db)
        }

        // Добавляем показы только для сохранившихся демонстрационных постановок.
        private fun addDemoPerformances(db: SQLiteDatabase) {
            val tomorrow = LocalDate.now(MoscowZone).plusDays(1)
            val sql = """
                INSERT INTO shows (play_id, hall_id, starts_at, price)
                SELECT id, ?, ?, ? FROM plays WHERE id = ? AND title = ?
            """.trimIndent()
            db.execSQL(sql, arrayOf<Any>(2, moscowEpochSeconds(tomorrow, 19, 0), 1000, 2, "Ревизор"))
            db.execSQL(sql, arrayOf<Any>(3, moscowEpochSeconds(tomorrow, 19, 0), 1800, 3, "Щелкунчик"))
        }

        private fun upgradeToV2(db: SQLiteDatabase) {
            db.execSQL("ALTER TABLE plays ADD COLUMN duration INTEGER NOT NULL DEFAULT 120")
            db.execSQL("ALTER TABLE plays ADD COLUMN age INTEGER NOT NULL DEFAULT 0")
            db.execSQL("UPDATE plays SET age = 12 WHERE title IN ('Чайка', 'Ревизор')")
            db.execSQL("UPDATE plays SET duration = 150, age = 12 WHERE title = 'Евгений Онегин'")
            db.execSQL("UPDATE plays SET duration = 105, age = 6 WHERE title = 'Щелкунчик'")
            Accounts.migrate(db)
        }

        private fun seedInitialData(db: SQLiteDatabase) {
            insertUser(db, DEMO_USER_LOGIN, "Демозритель", "VIEWER")

            val dramaId = insertGenre(db, "Драма")
            val comedyId = insertGenre(db, "Комедия")
            val balletId = insertGenre(db, "Балет")
            val operaId = insertGenre(db, "Опера")

            val seagullId = insertPlay(
                db = db,
                title = "Чайка",
                description = "Пьеса Антона Чехова о театре, призвании и непростых отношениях в загородной усадьбе.",
                genreId = dramaId,
                duration = 120,
                age = 12,
            )
            val inspectorId = insertPlay(
                db = db,
                title = "Ревизор",
                description = "Комедия Николая Гоголя о городничем и чиновниках, принявших случайного гостя за проверяющего.",
                genreId = comedyId,
                duration = 120,
                age = 12,
            )
            val nutcrackerId = insertPlay(
                db = db,
                title = "Щелкунчик",
                description = "Зимняя сказка на музыку Петра Чайковского о рождественском сне и волшебном королевстве.",
                genreId = balletId,
                duration = 105,
                age = 6,
            )
            val oneginId = insertPlay(
                db = db,
                title = "Евгений Онегин",
                description = "Лирические сцены по роману Александра Пушкина в сопровождении живого оркестра.",
                genreId = operaId,
                duration = 150,
                age = 12,
            )

            val todayMoscow = LocalDate.now(MoscowZone)
            insertShow(db, seagullId, moscowEpochSeconds(todayMoscow.plusDays(1), 19, 0), 1200, hallId = 1)
            insertShow(db, inspectorId, moscowEpochSeconds(todayMoscow.plusDays(14), 19, 0), 1000, hallId = 2)
            insertShow(db, nutcrackerId, moscowEpochSeconds(todayMoscow.plusDays(16), 17, 0), 1800, hallId = 3)
            insertShow(db, seagullId, moscowEpochSeconds(todayMoscow.plusDays(21), 18, 30), 1400, hallId = 2)
            insertShow(db, oneginId, moscowEpochSeconds(todayMoscow.plusDays(28), 19, 0), 1600, hallId = 1)
        }

        private fun insertUser(
            db: SQLiteDatabase,
            login: String,
            name: String,
            role: String,
        ): Long {
            val values = ContentValues().apply {
                put("login", login)
                put("name", name)
                put("role", role)
            }
            return db.insertOrThrow("users", null, values)
        }

        private fun insertGenre(db: SQLiteDatabase, name: String): Long {
            val values = ContentValues().apply {
                put("name", name)
            }
            return db.insertOrThrow("genres", null, values)
        }

        private fun insertPlay(
            db: SQLiteDatabase,
            title: String,
            description: String,
            genreId: Long,
            duration: Int,
            age: Int,
        ): Long {
            val values = ContentValues().apply {
                put("title", title)
                put("description", description)
                put("genre_id", genreId)
                put("duration", duration)
                put("age", age)
            }
            return db.insertOrThrow("plays", null, values)
        }

        private fun insertShow(
            db: SQLiteDatabase,
            playId: Long,
            startsAt: Long,
            price: Int,
            hallId: Long,
        ): Long {
            val values = ContentValues().apply {
                put("play_id", playId)
                put("hall_id", hallId)
                put("starts_at", startsAt)
                put("price", price)
            }
            return db.insertOrThrow("shows", null, values)
        }

        private fun moscowEpochSeconds(date: LocalDate, hour: Int, minute: Int): Long {
            return date.atTime(hour, minute).atZone(MoscowZone).toEpochSecond()
        }
    }

    private companion object {
        const val DB_NAME = "kassa.db"
        const val DB_VERSION = 5
        const val DEMO_USER_LOGIN = "demo"

        const val SHOW_JOINS =
            "JOIN halls h ON h.id = s.hall_id JOIN plays p ON p.id = s.play_id JOIN genres g ON g.id = p.genre_id"
        val SHOW_SELECT: String =
            "SELECT ${showColumns("s.price")} FROM shows s $SHOW_JOINS"

        fun showColumns(priceColumn: String): String =
            "s.id AS show_id, p.title AS play_title, g.name AS genre_name, " +
                "p.description AS play_description, s.starts_at AS starts_at, " +
                "$priceColumn AS price, p.id AS play_id, p.duration AS duration, p.age AS age, $HallColumns"
    }
}

internal const val HallColumns = "h.id AS hall_id, h.name AS hall_name, h.rows, h.seats_per_row"

internal fun Cursor.readHall() = Hall(
    id = getLong(getColumnIndexOrThrow("hall_id")),
    name = getString(getColumnIndexOrThrow("hall_name")),
    rows = getInt(getColumnIndexOrThrow("rows")),
    seatsPerRow = getInt(getColumnIndexOrThrow("seats_per_row")),
)
