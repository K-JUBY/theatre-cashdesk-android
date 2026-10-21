package ru.volgin.kassa

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow

internal fun Page.label(cashier: Boolean): String =
    if (this == Page.HISTORY && cashier) "Продажи" else title

private fun Page.icon(cashier: Boolean) = when (this) {
    Page.POSTER -> R.drawable.ic_poster
    Page.HISTORY -> if (cashier) R.drawable.ic_sales else R.drawable.ic_ticket
    Page.PROFILE -> R.drawable.ic_profile
    Page.ADMIN -> R.drawable.ic_admin
    Page.STAFF -> R.drawable.ic_users
    Page.DESK -> R.drawable.ic_desk
    Page.SEATS -> error("Выбор мест открывается из афиши")
}

@Composable
internal fun KassaNavigation(
    tabs: List<Page>,
    current: Page,
    cashier: Boolean,
    enabled: Boolean,
    onSelect: (Page) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    HorizontalDivider(color = colors.outlineVariant)
    NavigationBar(containerColor = colors.surface, windowInsets = WindowInsets(0)) {
        for (tab in tabs) {
            NavigationBarItem(
                selected = current == tab,
                onClick = { onSelect(tab) },
                enabled = enabled,
                icon = { Icon(painterResource(tab.icon(cashier)), contentDescription = null) },
                label = {
                    Text(
                        tab.label(cashier),
                        style = if (tabs.size == 4) MaterialTheme.typography.labelSmall
                            else MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.onPrimary,
                    selectedTextColor = colors.primary,
                    indicatorColor = colors.primary,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                    disabledIconColor = if (current == tab) colors.onPrimary else colors.onSurfaceVariant,
                    disabledTextColor = if (current == tab) colors.primary else colors.onSurfaceVariant,
                ),
            )
        }
    }
}
