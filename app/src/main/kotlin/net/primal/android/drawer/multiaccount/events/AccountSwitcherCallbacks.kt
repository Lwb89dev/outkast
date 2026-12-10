package net.primal.android.drawer.multiaccount.events

data class AccountSwitcherCallbacks(
    val onActiveAccountChanged: () -> Unit,
    val onAddExistingAccountClick: () -> Unit,
)
