package net.primal.android.settings.notifications

import androidx.datastore.core.DataStore
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import net.primal.android.settings.repository.SettingsRepository
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.android.user.domain.UserAccount
import net.primal.core.testing.CoroutinesTestRule
import net.primal.domain.global.ContentAppSettings
import net.primal.domain.notifications.NotificationSettingsType.PushNotifications
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class NotificationPreferencesPersistenceTest {
    @get:Rule val coroutines = CoroutinesTestRule()

    private val categories = listOf(
        PushNotifications.Reactions, PushNotifications.Replies, PushNotifications.Zaps,
        PushNotifications.DirectMessages, PushNotifications.NewFollows,
        PushNotifications.Reposts, PushNotifications.Mentions, PushNotifications.WalletTransactions,
    )
    private val defaults = ContentAppSettings(
        notifications = JsonObject(mapOf("inbox-only" to JsonPrimitive(true))),
    ).let { it.copy(pushNotifications = JsonObject(it.pushNotifications + ("future-category" to JsonPrimitive(true)))) }

    private fun account(id: String) = UserAccount(
        pubkey = id, authorDisplayName = id, userDisplayName = id,
        pushNotificationsEnabled = true, appSettings = defaults,
    )

    private class MemoryAccounts(initial: List<UserAccount>) : DataStore<List<UserAccount>> {
        val current = MutableStateFlow(initial)
        private val mutex = Mutex()
        override val data: Flow<List<UserAccount>> = current
        override suspend fun updateData(transform: suspend (List<UserAccount>) -> List<UserAccount>): List<UserAccount> =
            mutex.withLock { transform(current.value).also { current.value = it } }
    }

    private fun viewModel(store: UserAccountsStore, data: MemoryAccounts, owner: MutableStateFlow<String>) =
        NotificationsSettingsViewModel(
            dispatcherProvider = coroutines.dispatcherProvider,
            settingsRepository = SettingsRepository(coroutines.dispatcherProvider, store),
            activeAccountStore = mockk<ActiveAccountStore> {
                every { activeUserId() } answers { owner.value }
                every { activeUserAccount } returns combine(data.data, owner) { accounts, id ->
                    accounts.first { it.pubkey == id }
                }
            },
            pushNotificationsTokenUpdater = mockk(relaxed = true),
            accountsStore = store,
        )

    @Test
    fun accountUpdatesReadTheLatestWriteEvenWhenTheSharedFlowHasNotCaughtUp() = runTest {
        val data = MemoryAccounts(listOf(account("alice")))
        val store = UserAccountsStore(coroutines.dispatcherProvider, data)
        store.getAndUpdateAccount("alice") { copy(pushNotificationsEnabled = false) }
        store.getAndUpdateAccount("alice") { copy(showFollowNotifications = false) }
        assertFalse(data.current.value.single().pushNotificationsEnabled)
        assertFalse(data.current.value.single().showFollowNotifications)
    }

    @Test
    fun theFiveRequestedCategoriesPersistImmediatelyAndAreRestoredOnReopening() = runTest {
        val data = MemoryAccounts(listOf(account("alice")))
        val store = UserAccountsStore(coroutines.dispatcherProvider, data)
        val owner = MutableStateFlow("alice")
        val vm = viewModel(store, data, owner)
        runCurrent()
        categories.take(5).forEach { category ->
            vm.setEvent(NotificationsSettingsContract.UiEvent.NotificationSettingsChanged(category, false))
            runCurrent()
            assertEquals(false, data.current.value.single().appSettings!!.pushNotifications.flag(category.id))
        }
        assertEquals(0L, currentTime) // There is no delayed/debounced save to lose on navigation.
        val reopened = viewModel(store, data, owner)
        runCurrent()
        assertTrue(reopened.state.value.pushNotificationsSettings.filter { it.settingsType in categories.take(5) }
            .all { !it.enabled })
        assertEquals(defaults.notifications, data.current.value.single().appSettings!!.notifications)
        assertEquals(defaults.notificationsAdditional, data.current.value.single().appSettings!!.notificationsAdditional)
    }

    @Test
    fun rapidIndependentChangesPreserveOtherCategoriesAndFutureSettings() = runTest {
        val data = MemoryAccounts(listOf(account("alice")))
        val store = UserAccountsStore(coroutines.dispatcherProvider, data)
        val vm = viewModel(store, data, MutableStateFlow("alice"))
        runCurrent()
        categories.forEach { vm.setEvent(NotificationsSettingsContract.UiEvent.NotificationSettingsChanged(it, false)) }
        runCurrent()
        val saved = data.current.value.single().appSettings!!
        assertTrue(categories.all { saved.pushNotifications.flag(it.id) == false })
        assertEquals(true, saved.pushNotifications.flag("future-category"))
        assertEquals(defaults.notifications, saved.notifications)
        assertEquals(defaults.notificationsAdditional, saved.notificationsAdditional)
    }

    @Test
    fun aQueuedToggleBelongsToTheAccountThatIssuedIt() = runTest {
        val data = MemoryAccounts(listOf(account("alice"), account("bob")))
        val store = UserAccountsStore(coroutines.dispatcherProvider, data)
        val owner = MutableStateFlow("alice")
        val vm = viewModel(store, data, owner)
        runCurrent()
        vm.setEvent(NotificationsSettingsContract.UiEvent.NotificationSettingsChanged(PushNotifications.Reactions, false))
        owner.value = "bob"
        runCurrent()
        assertEquals(false, data.current.value.first { it.pubkey == "alice" }.appSettings!!.pushNotifications.flag("REACTIONS"))
        assertEquals(true, data.current.value.first { it.pubkey == "bob" }.appSettings!!.pushNotifications.flag("REACTIONS"))
        assertTrue(vm.state.value.pushNotificationsSettings.first { it.settingsType == PushNotifications.Reactions }.enabled)
    }

    @Test
    fun concurrentSettingsWritesDoNotReplaceEachOtherOrProfileFields() = runTest {
        val initial = account("alice").copy(internetIdentifier = "alice@example.org")
        val data = MemoryAccounts(listOf(initial))
        val store = UserAccountsStore(coroutines.dispatcherProvider, data)
        val settings = SettingsRepository(coroutines.dispatcherProvider, store)
        categories.forEach { category ->
            launch {
                settings.updateAppSettingsLocally("alice") {
                    copy(pushNotifications = JsonObject(pushNotifications + (category.id to JsonPrimitive(false))))
                }
            }
        }
        runCurrent()
        val saved = data.data.first().single()
        assertTrue(categories.all { saved.appSettings!!.pushNotifications.flag(it.id) == false })
        assertEquals(initial.internetIdentifier, saved.internetIdentifier)
    }

    private fun JsonObject.flag(key: String) = (get(key) as? JsonPrimitive)?.booleanOrNull
}
