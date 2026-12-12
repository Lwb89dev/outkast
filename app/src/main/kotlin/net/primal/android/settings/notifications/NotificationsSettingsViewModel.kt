package net.primal.android.settings.notifications

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import net.primal.android.core.push.PushNotificationsTokenUpdater
import net.primal.android.settings.notifications.NotificationsSettingsContract.UiEvent.DismissErrors
import net.primal.android.settings.notifications.NotificationsSettingsContract.UiEvent.NotificationSettingsChanged
import net.primal.android.settings.notifications.NotificationsSettingsContract.UiState
import net.primal.android.settings.notifications.NotificationsSettingsContract.UiState.ApiError.UpdateAppSettingsError
import net.primal.android.settings.notifications.ui.NotificationSwitchUi
import net.primal.android.settings.notifications.ui.mapAsNotificationsPreferences
import net.primal.android.settings.notifications.ui.mapAsPushNotificationSwitchUi
import net.primal.android.settings.notifications.ui.mapAsTabNotificationSwitchUi
import net.primal.android.settings.repository.SettingsRepository
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.global.ContentAppSettings
import net.primal.domain.notifications.NotificationSettingsType
import net.primal.domain.notifications.NotificationSettingsType.Preferences
import net.primal.domain.notifications.NotificationSettingsType.PushNotifications
import net.primal.domain.notifications.NotificationSettingsType.TabNotifications

@HiltViewModel
class NotificationsSettingsViewModel @Inject constructor(
    private val dispatcherProvider: DispatcherProvider,
    private val settingsRepository: SettingsRepository,
    private val activeAccountStore: ActiveAccountStore,
    private val pushNotificationsTokenUpdater: PushNotificationsTokenUpdater,
    private val accountsStore: UserAccountsStore,
) : ViewModel() {

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    private fun setState(reducer: UiState.() -> UiState) {
        _state.getAndUpdate { it.reducer() }
    }

    private val events = MutableSharedFlow<Pair<String, NotificationsSettingsContract.UiEvent>>()

    fun setEvent(event: NotificationsSettingsContract.UiEvent) =
        activeAccountStore.activeUserId().let { ownerId ->
            viewModelScope.launch { events.emit(ownerId to event) }
        }

    init {
        observeEvents()
        observeActiveAccount()
    }

    private fun observeEvents() =
        viewModelScope.launch {
            events.collect { (ownerId, event) ->
                when (event) {
                    DismissErrors -> setState { copy(error = null) }
                    is NotificationSettingsChanged -> {
                        if (ownerId == activeAccountStore.activeUserId()) when (event.type) {
                            is Preferences -> setState {
                                copy(preferencesSettings = this.preferencesSettings.update(event))
                            }

                            is PushNotifications -> setState {
                                copy(pushNotificationsSettings = this.pushNotificationsSettings.update(event))
                            }

                            is TabNotifications -> setState {
                                copy(tabNotificationsSettings = this.tabNotificationsSettings.update(event))
                            }
                        }
                        updateNotificationSetting(ownerId, event)
                    }

                    is NotificationsSettingsContract.UiEvent.PushNotificationsToggled ->
                        updatePushNotificationsEnabled(ownerId, event.value)

                    is NotificationsSettingsContract.UiEvent.FollowNotificationsToggled ->
                        updateShowFollowNotifications(ownerId, event.value)
                }
            }
        }

    private suspend fun updatePushNotificationsEnabled(ownerId: String, value: Boolean) {
        withContext(dispatcherProvider.io()) {
            accountsStore.getAndUpdateAccount(ownerId) { copy(pushNotificationsEnabled = value) }
            pushNotificationsTokenUpdater.updateTokenForAllUsers()
        }
    }

    private suspend fun updateShowFollowNotifications(ownerId: String, value: Boolean) {
        withContext(dispatcherProvider.io()) {
            accountsStore.getAndUpdateAccount(ownerId) { copy(showFollowNotifications = value) }
        }
    }

    private fun <T : NotificationSettingsType> List<NotificationSwitchUi<T>>.update(
        event: NotificationSettingsChanged,
    ): List<NotificationSwitchUi<T>> {
        return this.toMutableList().apply {
            val existingSetting = first { it.settingsType == event.type }
            val existingSettingIndex = indexOf(existingSetting)
            this[existingSettingIndex] = existingSetting.copy(enabled = event.value)
        }
    }

    private fun observeActiveAccount() =
        viewModelScope.launch {
            activeAccountStore.activeUserAccount
                .collect { activeAccount ->
                    val settings = activeAccount.appSettings ?: DEFAULT_NOTIFICATION_SETTINGS
                    setState {
                        copy(
                            pushNotificationsEnabled = activeAccount.pushNotificationsEnabled,
                            showFollowNotifications = activeAccount.showFollowNotifications,
                            pushNotificationsSettings = settings.mapAsPushNotificationSwitchUi(),
                            tabNotificationsSettings = settings.mapAsTabNotificationSwitchUi(),
                            preferencesSettings = settings.mapAsNotificationsPreferences(),
                        )
                    }
                }
        }

    private companion object {
        val DEFAULT_NOTIFICATION_SETTINGS = ContentAppSettings(notifications = buildJsonObject {})
    }

    /** Persist only the changed preference, without a debounce or rewriting unrelated settings. */
    private suspend fun updateNotificationSetting(ownerId: String, event: NotificationSettingsChanged) {
        try {
            settingsRepository.updateAppSettingsLocally(ownerId) {
                when (val type = event.type) {
                    is PushNotifications -> copy(pushNotifications = pushNotifications.withFlag(type.id, event.value))
                    is Preferences -> copy(notificationsAdditional = notificationsAdditional.withFlag(type.id, event.value))
                    is TabNotifications -> copy(
                        notifications = JsonObject(notifications.toMutableMap().apply {
                            type.types.forEach { put(it.id, JsonPrimitive(event.value)) }
                        }),
                    )
                }
            }
        } catch (error: NetworkException) {
            setState { copy(error = UpdateAppSettingsError(cause = error)) }
        }
    }

    private fun JsonObject.withFlag(id: String, enabled: Boolean) =
        JsonObject(toMutableMap().apply { put(id, JsonPrimitive(enabled)) })
}
