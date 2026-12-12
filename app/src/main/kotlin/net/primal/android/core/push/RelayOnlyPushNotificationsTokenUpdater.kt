package net.primal.android.core.push

import javax.inject.Inject

/** No central push token: [RelayNotificationCoordinator] follows the per-account enable switch. */
class RelayOnlyPushNotificationsTokenUpdater @Inject constructor() : PushNotificationsTokenUpdater {
    override suspend fun updateTokenForAllUsers() = Unit
    override suspend fun updateTokenForRemoteSigner() = Unit
    override suspend fun updateTokenForNwcService() = Unit
}
