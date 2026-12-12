package net.primal.android.core.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import net.primal.android.user.accounts.UserAccountsStore

/** BOOT_COMPLETED and package replacement are Android foreground-service start exemptions. */
@AndroidEntryPoint
class RelayNotificationBootReceiver : BroadcastReceiver() {
    @Inject lateinit var accounts: UserAccountsStore

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in setOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        if (accounts.userAccounts.value.any { it.pushNotificationsEnabled }) RelayNotificationService.start(context)
    }
}
