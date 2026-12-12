package net.primal.android.core.push

import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import net.primal.android.user.accounts.UserAccountsStore

/** Starts while an Activity is visible, when Android permits a foreground-service launch. */
@Singleton
class RelayNotificationCoordinator @Inject constructor(
    @ApplicationContext private val context: Context,
    private val accounts: UserAccountsStore,
    private val deliveryStore: NotificationDeliveryStore,
) : DefaultLifecycleObserver {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    fun start() {
        val lifecycle = ProcessLifecycleOwner.get().lifecycle
        lifecycle.addObserver(this)
        scope.launch {
            accounts.userAccounts.map { list ->
                list.filter { it.pushNotificationsEnabled }.map { it.pubkey }.toSet()
            }.distinctUntilChanged().collect { enabled ->
                deliveryStore.configure(enabled)
                when {
                    enabled.isEmpty() -> RelayNotificationService.stop(context)
                    lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) -> RelayNotificationService.start(context)
                }
            }
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        if (accounts.userAccounts.value.any { it.pushNotificationsEnabled }) RelayNotificationService.start(context)
    }
}
