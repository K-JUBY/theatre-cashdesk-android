package ru.volgin.kassa

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Роль пользователя театральной кассы.
 *
 * @property title отображаемое название роли в интерфейсе.
 */
enum class Role(val title: String) {
    /** Покупатель билетов с доступом к афише и личной истории. */
    VIEWER("Зритель"),

    /** Сотрудник кассы с правом продажи, отметки прохода и возврата билетов. */
    CASHIER("Кассир"),

    /** Администратор каталога и ролей сотрудников. */
    ADMIN("Администратор"),
}

/**
 * Учётная запись пользователя театральной кассы.
 */
data class User(
    val id: Long,
    val login: String,
    val name: String,
    val role: Role,
) {
    /** Признак роли администратора. */
    val admin: Boolean get() = role == Role.ADMIN

    /** Признак роли кассира. */
    val cashier: Boolean get() = role == Role.CASHIER
}

/**
 * Демонстрационная учётная запись для быстрого заполнения формы входа.
 *
 * @property role роль пользователя в системе.
 * @property login логин учётной записи.
 * @property password пароль для входа в учебную базу.
 */
class DemoAccount(val role: Role, val login: String, val password: String)

/**
 * Аутентификация, регистрация, изменение имени и управление пользователями в таблице `users`.
 *
 * Пароли хранятся в виде соли и хэша PBKDF2-HMAC-SHA256 (Base64).
 */
class Accounts(private val db: SQLiteDatabase) {

    /**
     * Возвращает список существующих в базе демонстрационных учётных записей
     * для зрителя, кассира и администратора.
     *
     * @return список доступных записей в порядке зритель, кассир, администратор.
     */
    fun demoAccounts(): List<DemoAccount> {
        // При обновлении старой базы логин cashier мог быть занят зрителем.
        val sql = """
            SELECT login FROM users
            WHERE role = 'CASHIER' AND (login = 'cashier' OR login GLOB 'cashier[0-9]*')
            ORDER BY id LIMIT 1
        """.trimIndent()
        val cashier = db.rawQuery(sql, null).use {
            if (it.moveToFirst()) it.getString(0) else null
        }
        fun demo(login: String, password: String): DemoAccount? {
            val user = findByLogin(db, login)?.user ?: return null
            return DemoAccount(user.role, user.login, password)
        }
        return listOfNotNull(
            demo(DEMO_LOGIN, DEMO_PASSWORD),
            cashier?.let { demo(it, CASHIER_PASSWORD) },
            demo(ADMIN_LOGIN, ADMIN_PASSWORD),
        )
    }

    /**
     * Проверяет логин и пароль и возвращает профиль пользователя.
     *
     * @throws IllegalArgumentException если поля пусты или пара логин/пароль не подходит.
     */
    fun login(login: String, password: String): User {
        val cleanLogin = login.trim()
        require(cleanLogin.isNotEmpty()) { "Введите логин." }
        require(password.isNotEmpty()) { "Введите пароль." }

        val record = findByLogin(db, cleanLogin)
            ?: throw IllegalArgumentException(INVALID_CREDENTIALS_MESSAGE)

        if (record.salt.isNullOrBlank() || record.hash.isNullOrBlank()) {
            throw IllegalArgumentException(INVALID_CREDENTIALS_MESSAGE)
        }

        if (!verifyPassword(password, record.salt, record.hash)) {
            throw IllegalArgumentException(INVALID_CREDENTIALS_MESSAGE)
        }

        return record.user
    }

    /**
     * Регистрирует нового зрителя и возвращает созданный профиль.
     *
     * @throws IllegalArgumentException если данные не прошли проверку или логин уже занят.
     */
    fun register(login: String, name: String, password: String): User {
        val cleanLogin = login.trim()
        val cleanName = name.trim()

        require(cleanLogin.isNotEmpty()) { "Введите логин." }
        require(cleanLogin.none { it.isWhitespace() }) { "Логин не должен содержать пробелы." }
        require(cleanLogin.length >= MIN_LOGIN_LENGTH) {
            "Логин должен быть не короче $MIN_LOGIN_LENGTH символов."
        }
        require(cleanName.isNotEmpty()) { "Введите имя." }
        require(password.length >= MIN_PASSWORD_LENGTH) {
            "Пароль должен быть не короче $MIN_PASSWORD_LENGTH символов."
        }

        val (salt, hash) = hashPassword(password)
        db.beginTransaction()
        try {
            if (findByLogin(db, cleanLogin) != null) {
                throw IllegalArgumentException("Этот логин уже занят.")
            }

            val values = ContentValues().apply {
                put("login", cleanLogin)
                put("name", cleanName)
                put("role", Role.VIEWER.name)
                put(COLUMN_SALT, salt)
                put(COLUMN_HASH, hash)
            }
            val id = db.insertOrThrow("users", null, values)
            db.setTransactionSuccessful()
            return User(id = id, login = cleanLogin, name = cleanName, role = Role.VIEWER)
        } catch (e: SQLiteConstraintException) {
            throw IllegalArgumentException("Этот логин уже занят.", e)
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Обновляет отображаемое имя пользователя и возвращает актуальный профиль.
     *
     * @throws IllegalArgumentException если имя пустое или пользователь не найден.
     */
    fun rename(userId: Long, name: String): User {
        val cleanName = name.trim()
        require(cleanName.isNotEmpty()) { "Введите имя." }

        db.beginTransaction()
        try {
            val values = ContentValues().apply {
                put("name", cleanName)
            }
            val updated = db.update("users", values, "id = ?", arrayOf(userId.toString()))
            if (updated == 0) {
                throw IllegalArgumentException("Пользователь не найден.")
            }
            val user = findById(db, userId)
                ?: throw IllegalArgumentException("Пользователь не найден.")
            db.setTransactionSuccessful()
            return user
        } finally {
            db.endTransaction()
        }
    }

    /**
     * Возвращает кассиров и зрителей (без администраторов) для действующего администратора.
     *
     * Сначала идут кассиры, затем зрители; внутри роли — по логину.
     *
     * @throws IllegalArgumentException если вызывающий не является администратором.
     */
    fun staffCandidates(adminId: Long): List<User> {
        requireAdmin(db, adminId)
        val sql = """
            SELECT id, login, name, role
            FROM users
            WHERE role IN (?, ?)
            ORDER BY CASE role WHEN ? THEN 0 ELSE 1 END, lower(login) ASC, id ASC
        """.trimIndent()
        val args = arrayOf(Role.CASHIER.name, Role.VIEWER.name, Role.CASHIER.name)
        return db.rawQuery(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(readUser(cursor))
                }
            }
        }
    }

    /**
     * Переключает роль пользователя между [Role.VIEWER] и [Role.CASHIER] от имени администратора.
     *
     * Назначение и снятие роли администратора запрещены.
     *
     * @throws IllegalArgumentException если вызывающий не является администратором,
     * пользователь не найден, целевая учётка — администратор или схема БД запрещает роль.
     */
    fun setCashier(adminId: Long, userId: Long, cashier: Boolean) {
        db.beginTransaction()
        try {
            requireAdmin(db, adminId)
            val target = findById(db, userId)
                ?: throw IllegalArgumentException("Пользователь не найден.")
            require(!target.admin) { "Нельзя изменять роль администратора." }

            val newRole = if (cashier) Role.CASHIER else Role.VIEWER
            val values = ContentValues().apply { put("role", newRole.name) }
            db.update("users", values, "id = ?", arrayOf(userId.toString()))
            db.setTransactionSuccessful()
        } catch (e: SQLiteConstraintException) {
            throw IllegalArgumentException("Не удалось изменить роль пользователя.", e)
        } finally {
            db.endTransaction()
        }
    }

    private data class UserRecord(
        val user: User,
        val salt: String?,
        val hash: String?,
    )

    companion object {
        private const val DEMO_LOGIN = "demo"
        private const val DEMO_PASSWORD = "viewer123"
        private const val ADMIN_LOGIN = "admin"
        private const val ADMIN_NAME = "Администратор"
        private const val ADMIN_PASSWORD = "admin123"
        private const val CASHIER_LOGIN = "cashier"
        private const val CASHIER_NAME = "Кассир"
        private const val CASHIER_PASSWORD = "cashier123"

        private const val COLUMN_SALT = "password_salt"
        private const val COLUMN_HASH = "password_hash"

        private const val HASH_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val SALT_BYTES = 16
        private const val HASH_BITS = 256
        private const val HASH_ITERATIONS = 100_000

        private const val MIN_LOGIN_LENGTH = 3
        private const val MIN_PASSWORD_LENGTH = 6
        private const val INVALID_CREDENTIALS_MESSAGE = "Неверный логин или пароль."
        private const val ADMIN_ONLY_MESSAGE = "Доступ разрешён только администратору."

        private val secureRandom = SecureRandom()

        /**
         * Добавляет в таблицу `users` колонки соли и хэша PBKDF2, заполняет пароль
         * для существующего `demo` (`viewer123`) и создаёт `admin` (`admin123`),
         * если его ещё нет. Повторный вызов безопасен.
         *
         * Используется для миграции схемы v1 в v2 и не обращается к роли `CASHIER`.
         */
        fun migrate(db: SQLiteDatabase) {
            db.beginTransaction()
            try {
                val columns = existingColumns(db, "users")
                if (COLUMN_SALT !in columns) {
                    db.execSQL("ALTER TABLE users ADD COLUMN $COLUMN_SALT TEXT NOT NULL DEFAULT ''")
                }
                if (COLUMN_HASH !in columns) {
                    db.execSQL("ALTER TABLE users ADD COLUMN $COLUMN_HASH TEXT NOT NULL DEFAULT ''")
                }

                ensureDemoAccounts(db)

                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        /**
         * Создаёт учётную запись кассира (`cashier` / `cashier123`) в схеме v3,
         * если в базе ещё нет ни одного пользователя с ролью `CASHIER`.
         *
         * Существующие учётные записи не перезаписываются; если логин `cashier`
         * уже занят, подбирается свободный логин с числовым суффиксом.
         */
        fun seedCashier(db: SQLiteDatabase) {
            db.beginTransaction()
            try {
                if (hasCashier(db)) {
                    db.setTransactionSuccessful()
                    return
                }

                val login = findFreeCashierLogin(db)
                val (salt, hash) = hashPassword(CASHIER_PASSWORD)
                val values = ContentValues().apply {
                    put("login", login)
                    put("name", CASHIER_NAME)
                    put("role", Role.CASHIER.name)
                    put(COLUMN_SALT, salt)
                    put(COLUMN_HASH, hash)
                }
                db.insertOrThrow("users", null, values)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }

        /** Заполняет пароль для существующего `demo` и создаёт `admin`, если его ещё нет. */
        internal fun ensureDemoAccounts(db: SQLiteDatabase) {
            findByLogin(db, DEMO_LOGIN)?.let { ensurePassword(db, it, DEMO_PASSWORD) }
            ensureAdminAccount(db)
        }

        private fun existingColumns(db: SQLiteDatabase, table: String): Set<String> {
            return db.rawQuery("PRAGMA table_info($table)", null).use { cursor ->
                buildSet {
                    while (cursor.moveToNext()) {
                        add(cursor.getString(1))
                    }
                }
            }
        }

        private fun hasCashier(db: SQLiteDatabase): Boolean {
            return db.rawQuery(
                "SELECT 1 FROM users WHERE role = ? LIMIT 1",
                arrayOf(Role.CASHIER.name),
            ).use { it.moveToFirst() }
        }

        private fun findFreeCashierLogin(db: SQLiteDatabase): String {
            if (findByLogin(db, CASHIER_LOGIN) == null) return CASHIER_LOGIN
            var suffix = 2
            while (findByLogin(db, "$CASHIER_LOGIN$suffix") != null) {
                suffix++
            }
            return "$CASHIER_LOGIN$suffix"
        }

        private fun ensureAdminAccount(db: SQLiteDatabase) {
            val existing = findByLogin(db, ADMIN_LOGIN)
            if (existing != null) {
                ensurePassword(db, existing, ADMIN_PASSWORD)
                return
            }

            val (salt, hash) = hashPassword(ADMIN_PASSWORD)
            val values = ContentValues().apply {
                put("login", ADMIN_LOGIN)
                put("name", ADMIN_NAME)
                put("role", Role.ADMIN.name)
                put(COLUMN_SALT, salt)
                put(COLUMN_HASH, hash)
            }
            db.insertOrThrow("users", null, values)
        }

        private fun ensurePassword(db: SQLiteDatabase, record: UserRecord, password: String) {
            if (!record.salt.isNullOrBlank() && !record.hash.isNullOrBlank()) return

            val (salt, hash) = hashPassword(password)
            val values = ContentValues().apply {
                put(COLUMN_SALT, salt)
                put(COLUMN_HASH, hash)
            }
            db.update("users", values, "id = ?", arrayOf(record.user.id.toString()))
        }

        private fun requireAdmin(db: SQLiteDatabase, adminId: Long) {
            val actor = findById(db, adminId)
            require(actor != null && actor.admin) { ADMIN_ONLY_MESSAGE }
        }

        private fun findByLogin(db: SQLiteDatabase, login: String): UserRecord? {
            val sql = """
                SELECT id, login, name, role, $COLUMN_SALT, $COLUMN_HASH
                FROM users
                WHERE lower(login) = lower(?)
                LIMIT 1
            """.trimIndent()
            return db.rawQuery(sql, arrayOf(login)).use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    UserRecord(
                        user = readUser(cursor),
                        salt = cursor.getString(4),
                        hash = cursor.getString(5),
                    )
                }
            }
        }

        private fun findById(db: SQLiteDatabase, userId: Long): User? {
            val sql = "SELECT id, login, name, role FROM users WHERE id = ?"
            return db.rawQuery(sql, arrayOf(userId.toString())).use { cursor ->
                if (!cursor.moveToFirst()) {
                    null
                } else {
                    readUser(cursor)
                }
            }
        }

        private fun readUser(cursor: Cursor): User = User(
            id = cursor.getLong(0),
            login = cursor.getString(1),
            name = cursor.getString(2),
            role = parseRole(cursor.getString(3)),
        )

        private fun parseRole(raw: String): Role = when (raw) {
            Role.ADMIN.name -> Role.ADMIN
            Role.CASHIER.name -> Role.CASHIER
            Role.VIEWER.name -> Role.VIEWER
            else -> throw IllegalArgumentException("Неизвестная роль пользователя: $raw.")
        }

        private fun hashPassword(password: String): Pair<String, String> {
            val salt = ByteArray(SALT_BYTES)
            secureRandom.nextBytes(salt)
            val hash = pbkdf2(password, salt)
            val encoder = Base64.getEncoder()
            return encoder.encodeToString(salt) to encoder.encodeToString(hash)
        }

        private fun verifyPassword(password: String, saltBase64: String, hashBase64: String): Boolean {
            return try {
                val decoder = Base64.getDecoder()
                val salt = decoder.decode(saltBase64)
                val expected = decoder.decode(hashBase64)
                val actual = pbkdf2(password, salt)
                MessageDigest.isEqual(expected, actual)
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        private fun pbkdf2(password: String, salt: ByteArray): ByteArray {
            val chars = password.toCharArray()
            val spec = PBEKeySpec(chars, salt, HASH_ITERATIONS, HASH_BITS)
            return try {
                SecretKeyFactory.getInstance(HASH_ALGORITHM).generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
                chars.fill('\u0000')
            }
        }
    }
}
