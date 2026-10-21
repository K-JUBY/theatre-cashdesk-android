package ru.volgin.kassa

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

/** Точка входа в театральную кассу. */
class MainActivity : ComponentActivity() {
    private val booking by viewModels<BookingViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = theaterColors) { Kassa(booking) }
        }
    }
}

internal val theaterColors = lightColorScheme(
    primary = Color(0xFF812235),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFF9DFDE),
    onPrimaryContainer = Color(0xFF551023),
    secondary = Color(0xFF765322),
    secondaryContainer = Color(0xFFF7E4B9),
    onSecondaryContainer = Color(0xFF412B10),
    background = Color(0xFFFFF9F0),
    surface = Color(0xFFFFFCF7),
    surfaceContainerLowest = Color(0xFFFFFCF7),
    surfaceContainerLow = Color(0xFFFFF8EE),
    surfaceContainer = Color(0xFFFFF5E9),
    surfaceContainerHigh = Color(0xFFFFF8EE),
    surfaceContainerHighest = Color(0xFFF1E5D6),
    surfaceTint = Color(0xFF812235),
    surfaceVariant = Color(0xFFF0E6DB),
    onSurfaceVariant = Color(0xFF5C4D48)
)

@Composable
internal fun Kassa(vm: BookingViewModel) {
    val screens = rememberSaveableStateHolder()
    val cashier = vm.user?.cashier == true
    LaunchedEffect(vm.user?.id) {
        if (vm.user == null) screens.removeState("admin")
    }
    BackHandler(vm.page != vm.home || vm.busy) { vm.back() }
    Surface(color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(start = if (vm.nested) 4.dp else 16.dp, end = 16.dp)
                    .heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (vm.nested) {
                    IconButton(onClick = vm::back, enabled = !vm.busy) {
                        Icon(painterResource(R.drawable.ic_back), contentDescription = "Назад")
                    }
                }
                Text(
                    vm.page.label(cashier),
                    Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium,
                    fontFamily = FontFamily.Serif,
                )
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.page != Page.ADMIN) {
                vm.message?.let { Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.error) }
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when (vm.page) {
                    Page.SEATS -> vm.show?.let { item ->
                        Seating(
                            show = item,
                            sold = vm.sold,
                            selected = vm.selected,
                            onToggle = vm::toggle,
                            onBuy = vm::buy,
                            schedule = vm.shows.filter { it.playId == item.playId },
                            onShow = vm::open,
                            user = vm.user,
                            busy = vm.busy
                        )
                    }
                    Page.HISTORY -> History(vm.receipts, cashier)
                    Page.POSTER -> screens.SaveableStateProvider("poster") { Poster(vm.busy, vm.shows, vm::open) }
                    Page.ADMIN -> vm.catalog?.let { data ->
                        screens.SaveableStateProvider("admin") {
                            Admin(data, vm.busy, vm.message, vm.saved, vm::clearError, vm::manage)
                        }
                    }
                    Page.DESK -> DeskScreen(vm.ticket, vm.occupancy, vm.busy, vm::find, vm::admit, vm::refund, vm::sale)
                    Page.STAFF -> StaffScreen(vm.staff, vm.busy, vm::setCashier)
                    Page.PROFILE -> Profile(
                        demoAccounts = vm.demoAccounts,
                        busy = vm.busy,
                        clearError = vm::clearError,
                        user = vm.user,
                        onLogin = vm::login,
                        onRegister = vm::register,
                        onRename = vm::rename,
                        onLogout = vm::logout
                    )
                }
            }
            if (!vm.nested) {
                KassaNavigation(vm.tabs, vm.page, cashier, !vm.busy, vm::navigate)
            }
        }
    }
}
