package ru.volgin.kassa

import android.app.Application
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Разделы навигации приложения.
 *
 * @property title заголовок экрана и подпись вкладки.
 */
enum class Page(val title: String) {
    /** Афиша показов с фильтрацией по дате, жанру и залу. */
    POSTER("Афиша"),

    /** Схема зала и выбор мест на конкретный показ. */
    SEATS("Выбор мест"),

    /** История покупок зрителя или продаж кассира. */
    HISTORY("Мои билеты"),

    /** Экран входа, регистрации и редактирования имени. */
    PROFILE("Кабинет"),

    /** Управление жанрами, спектаклями, показами и залами. */
    ADMIN("Управление"),

    /** Рабочее место кассира для проверки билетов и просмотра заполняемости. */
    DESK("Касса"),

    /** Назначение и снятие роли кассира. */
    STAFF("Сотрудники")
}

/**
 * Модель состояния и сценариев работы театральной кассы в пределах текущего сеанса.
 *
 * Все операции с SQLite выполняются на фоновом диспетчере `Dispatchers.IO`.
 */
class BookingViewModel(app: Application, private val office: BoxOffice) : AndroidViewModel(app) {
    /**
     * Создаёт модель с локальной базой [BoxOffice] по умолчанию.
     *
     * @param app экземпляр приложения Android.
     */
    constructor(app: Application) : this(app, BoxOffice(app))

    /** Счётчик успешных сохранений в каталоге; используется для закрытия диалога формы. */
    var saved by mutableStateOf(0)
        private set

    /** Стартовый экран текущей роли: управление для администратора и афиша для остальных. */
    val home: Page get() = if (user?.admin == true) Page.ADMIN else Page.POSTER

    /** Признак вложенного экрана, на котором нижняя панель заменяется кнопкой возврата. */
    val nested: Boolean
        get() = page == Page.SEATS || (page == Page.PROFILE && show != null)

    /** Вкладки нижней навигации, доступные текущей роли. */
    val tabs: List<Page>
        get() = when (user?.role) {
            null -> listOf(Page.POSTER, Page.PROFILE)
            Role.VIEWER -> listOf(Page.POSTER, Page.HISTORY, Page.PROFILE)
            Role.CASHIER -> listOf(Page.POSTER, Page.DESK, Page.HISTORY, Page.PROFILE)
            Role.ADMIN -> listOf(Page.ADMIN, Page.STAFF, Page.PROFILE)
        }

    /**
     * Переключает текущий раздел, если операция не занята и вкладка доступна роли.
     *
     * @param target целевой раздел навигации.
     */
    fun navigate(target: Page) {
        if (busy || nested || target == page || target !in tabs) return
        when (target) {
            Page.POSTER -> poster()
            Page.PROFILE -> profile()
            Page.HISTORY -> load { user?.let { readOrders(it.id) } }
            Page.ADMIN -> loadCatalog(null)
            Page.STAFF -> loadStaff(null)
            Page.DESK -> loadDesk { null }
            Page.SEATS -> return
        }
    }

    /** Сбрасывает текст последней ошибки. */
    fun clearError() { message = null }

    private val accounts by lazy { Accounts(office.db) }

    /** Демонстрационные учётные записи, доступные для подстановки в форму входа. */
    var demoAccounts by mutableStateOf(emptyList<DemoAccount>())
        private set

    /** Текущий открытый экран. */
    var page by mutableStateOf(Page.POSTER)
        private set

    /** Авторизованный пользователь или `null` в гостевом режиме. */
    var user by mutableStateOf<User?>(null)
        private set

    /** Снимок каталога для администратора или `null`, если каталог не загружен. */
    var catalog by mutableStateOf<CatalogData?>(null)
        private set

    /** Актуальный список показов для афиши и расписания спектакля. */
    var shows by mutableStateOf(emptyList<Show>())
        private set

    /** Выбранный показ для экрана схемы зала или `null`. */
    var show by mutableStateOf<Show?>(null)
        private set

    /** Номера мест, отмеченных пользователем в текущем заказе. */
    var selected by mutableStateOf(emptySet<Int>())
        private set

    /** Номера уже проданных мест для открытого показа. */
    var sold by mutableStateOf(emptySet<Int>())
        private set

    /** Заказы зрителя либо продажи кассира для экрана истории. */
    var receipts by mutableStateOf(emptyList<Receipt>())
        private set

    /** Список кассиров и зрителей для управления ролями. */
    var staff by mutableStateOf(emptyList<User>())
        private set

    /** Последний найденный или обработанный билет на экране кассы. */
    var ticket by mutableStateOf<TicketInfo?>(null)
        private set

    /** Заполняемость залов по каждому показу для кассира. */
    var occupancy by mutableStateOf(emptyList<Occupancy>())
        private set

    /** Признак выполняемой фоновой операции. */
    var busy by mutableStateOf(false)
        private set

    /** Сообщение о последней ошибке или `null`, если ошибок нет. */
    var message by mutableStateOf<String?>(null)
        private set

    init { poster() }

    private fun poster() = load {
        if (demoAccounts.isEmpty()) {
            demoAccounts = withContext(Dispatchers.IO) { accounts.demoAccounts() }
        }
        shows = withContext(Dispatchers.IO) { office.shows() }
        show = null
        selected = emptySet()
        page = Page.POSTER
    }

    /** Возвращает на предыдущий экран либо на стартовый экран текущей роли. */
    fun back() {
        if (busy) return
        message = null
        if (page == Page.PROFILE && show != null) {
            page = Page.SEATS
        } else {
            if (home == Page.ADMIN) loadCatalog(null) else poster()
        }
    }

    private fun profile() {
        if (!busy) {
            message = null
            page = Page.PROFILE
        }
    }

    /**
     * Выполняет вход по логину и паролю.
     *
     * @param login логин пользователя.
     * @param password пароль пользователя.
     */
    fun login(login: String, password: String) = authenticate { accounts.login(login, password) }

    /**
     * Регистрирует нового зрителя и сразу выполняет вход.
     *
     * @param login желаемый логин.
     * @param name отображаемое имя.
     * @param password пароль учётной записи.
     */
    fun register(login: String, name: String, password: String) =
        authenticate { accounts.register(login, name, password) }

    private fun authenticate(action: () -> User) = load {
        val account = withContext(Dispatchers.IO) { action() }
        if (account.admin) {
            catalog = withContext(Dispatchers.IO) { Catalog(office.db, account.id).read() }
            show = null
            selected = emptySet()
            page = Page.ADMIN
        } else if (show != null) {
            page = Page.SEATS
        }
        user = account
    }

    /**
     * Сохраняет новое отображаемое имя текущего пользователя.
     *
     * @param name новое имя пользователя.
     */
    fun rename(name: String) = load {
        val id = user?.id ?: return@load
        user = withContext(Dispatchers.IO) { accounts.rename(id, name) }
    }

    /** Завершает сеанс, очищает загруженные данные и открывает экран кабинета. */
    fun logout() {
        if (busy) return
        user = null
        receipts = emptyList()
        catalog = null
        staff = emptyList()
        ticket = null
        occupancy = emptyList()
        message = null
        page = Page.PROFILE
    }

    /**
     * Назначает или снимает роль кассира от имени администратора и обновляет список сотрудников.
     *
     * @param id идентификатор пользователя.
     * @param cashier `true`, чтобы назначить кассиром; `false`, чтобы вернуть роль зрителя.
     */
    fun setCashier(id: Long, cashier: Boolean) = loadStaff { adminId ->
        accounts.setCashier(adminId, id, cashier)
    }

    private fun loadStaff(change: ((Long) -> Unit)?) = load {
        val admin = user?.takeIf { it.admin } ?: return@load
        staff = withContext(Dispatchers.IO) {
            change?.invoke(admin.id)
            accounts.staffCandidates(admin.id)
        }
        if (change != null) demoAccounts = withContext(Dispatchers.IO) { accounts.demoAccounts() }
        page = Page.STAFF
    }

    /** Переводит кассира на афишу для оформления новой продажи. */
    fun sale() = navigate(Page.POSTER)

    /**
     * Ищет билет по номеру и обновляет заполняемость залов.
     *
     * @param id номер билета.
     */
    fun find(id: Long) = loadDesk { it.find(id) }

    /**
     * Отмечает проход зрителя по билету и обновляет заполняемость залов.
     *
     * @param id номер билета.
     */
    fun admit(id: Long) = loadDesk { it.admit(id) }

    /**
     * Оформляет возврат билета и обновляет заполняемость залов.
     *
     * @param id номер билета.
     */
    fun refund(id: Long) = loadDesk { it.refund(id) }

    private fun loadDesk(action: (TicketDesk) -> TicketInfo?) = load {
        val cashier = user?.takeIf { it.cashier } ?: return@load
        ticket = null
        val (result, stats) = withContext(Dispatchers.IO) {
            val desk = TicketDesk(office.db, cashier.id)
            action(desk) to desk.occupancy()
        }
        ticket = result
        occupancy = stats
        page = Page.DESK
    }

    /**
     * Выполняет изменение каталога от имени администратора, перечитывает снимок и увеличивает [saved].
     *
     * @param change операция создания, обновления или удаления записи в [Catalog].
     */
    fun manage(change: (Catalog) -> Unit) = loadCatalog(change)

    private fun loadCatalog(change: ((Catalog) -> Unit)?) = load {
        val account = user?.takeIf { it.admin } ?: return@load
        catalog = withContext(Dispatchers.IO) {
            val store = Catalog(office.db, account.id)
            change?.invoke(store)
            store.read()
        }
        if (change != null) saved++
        page = Page.ADMIN
    }

    /**
     * Открывает схему зала для указанного показа и загружает занятые места.
     *
     * @param item выбранный показ.
     */
    fun open(item: Show) = load {
        sold = withContext(Dispatchers.IO) { office.sold(item.id) }
        selected = emptySet()
        show = item
        page = Page.SEATS
    }

    /**
     * Добавляет или убирает свободное место из текущего выбора.
     *
     * @param seat сквозной номер места в зале.
     */
    fun toggle(seat: Int) {
        if (busy || seat in sold) return
        selected = if (seat in selected) selected - seat else selected + seat
    }

    private suspend fun readOrders(id: Long) {
        receipts = withContext(Dispatchers.IO) { office.history(id) }
        show = null
        page = Page.HISTORY
    }

    /** Вход сохраняет места, но подтверждать покупку зритель должен сам. */
    fun buy() {
        val account = user ?: return profile()
        load {
            val item = show ?: return@load
            val seats = selected
            try {
                withContext(Dispatchers.IO) {
                    if (account.cashier) office.sell(account.id, item, seats)
                    else office.purchase(account.id, item, seats)
                }
            } catch (e: IllegalArgumentException) {
                shows = withContext(Dispatchers.IO) { office.shows() }
                val current = shows.find { it.id == item.id }
                if (current == null || current.playId != item.playId) {
                    page = Page.POSTER
                    show = null
                    selected = emptySet()
                } else {
                    show = current
                    sold = withContext(Dispatchers.IO) { office.sold(current.id) }
                    selected = if (item.hall == current.hall) seats - sold else emptySet()
                }
                throw e
            }
            selected = emptySet()
            readOrders(account.id)
        }
    }

    private fun load(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: IllegalArgumentException) {
                message = e.message
            } catch (e: SQLiteException) {
                Log.e("Kassa", "Ошибка SQLite", e)
                message = "Ошибка базы данных. Повторите попытку."
            } finally {
                busy = false
            }
        }
    }

    override fun onCleared() = office.close()
}
