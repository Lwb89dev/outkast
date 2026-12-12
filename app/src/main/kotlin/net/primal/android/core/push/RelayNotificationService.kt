package net.primal.android.core.push

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import dagger.hilt.android.AndroidEntryPoint
import dagger.Lazy
import io.github.aakira.napier.Napier
import javax.inject.Inject
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.primal.android.networking.relays.FALLBACK_RELAYS
import net.primal.android.networking.relays.RelaysSocketManager
import net.primal.android.spam.StrangerFilterProvider
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.wallet.nwc.NwcRepository
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.domain.messages.ChatRepository
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.notifications.NotificationGroup
import net.primal.domain.notifications.NotificationRepository

/** Relay-native delivery continues when the UI is paused or removed from Recents. */
@AndroidEntryPoint
class RelayNotificationService : Service() {
    @Inject lateinit var accountsLazy: Lazy<UserAccountsStore>
    private val accounts: UserAccountsStore get() = accountsLazy.get()

    @Inject lateinit var notificationsLazy: Lazy<NotificationRepository>
    private val notifications: NotificationRepository get() = notificationsLazy.get()

    @Inject lateinit var messagesLazy: Lazy<ChatRepository>
    private val messages: ChatRepository get() = messagesLazy.get()

    @Inject lateinit var relaysLazy: Lazy<RelaysSocketManager>
    private val relays: RelaysSocketManager get() = relaysLazy.get()

    @Inject lateinit var publisher: SystemNotificationPublisher

    @Inject lateinit var deliveryLazy: Lazy<NotificationDeliveryStore>
    private val delivery: NotificationDeliveryStore get() = deliveryLazy.get()

    @Inject lateinit var strangerFiltersLazy: Lazy<StrangerFilterProvider>
    private val strangerFilters: StrangerFilterProvider get() = strangerFiltersLazy.get()

    @Inject lateinit var dispatchers: DispatcherProvider

    @Inject lateinit var walletsLazy: Lazy<NwcRepository>
    private val wallets: NwcRepository get() = walletsLazy.get()

    // Hilt injects Lazy handles only. Repository/Room/relay construction must happen on IO,
    // after startForeground: cold-start initialization can otherwise exceed Android's deadline.
    private lateinit var scope: CoroutineScope
    private val accountJobs = mutableMapOf<String, Job>()

    override fun onCreate() {
        super.onCreate()
        enterForeground()
        scope = CoroutineScope(SupervisorJob() + dispatchers.io())
        scope.launch {
            accounts.userAccounts.map { list ->
                list.filter { it.pushNotificationsEnabled }.map { it.pubkey }.toSet()
            }.distinctUntilChanged().collect { enabled ->
                delivery.configure(enabled)
                (accountJobs.keys - enabled).forEach { accountJobs.remove(it)?.cancel() }
                (enabled - accountJobs.keys).forEach { id -> accountJobs[id] = launch { listen(id) } }
                if (enabled.isEmpty()) stopSelf()
            }
        }
    }

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        // Android may have demoted an existing service while background execution was restricted.
        // Every startForegroundService request needs promotion, even when onCreate is not rerun.
        enterForeground()
        return START_STICKY
    }

    private fun enterForeground() {
        ServiceCompat.startForeground(
            this,
            SystemNotificationPublisher.SERVICE_NOTIFICATION_ID,
            publisher.listeningNotification(),
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                0
            },
        )
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        if (::scope.isInitialized) scope.cancel()
        super.onDestroy()
    }

    private suspend fun listen(userId: String) =
        coroutineScope {
            val since = delivery.since(userId)
            launch {
                retrying {
                    combine(
                        notifications.observeUnseenNotifications(userId, NotificationGroup.ALL),
                        strangerFilters.observe(userId),
                    ) { rows, filter -> rows to filter }.collect { (rows, filter) ->
                        val account = accounts.findByIdOrNull(userId) ?: return@collect
                        rows.sortedBy { it.createdAt }.forEach { row ->
                            delivery.deliver(userId, row.notificationId, row.createdAt) {
                                if (!SystemNotificationPolicy.allows(account, row) || filter?.hides(row) == true) {
                                    true
                                } else {
                                    publisher.post(account, row)
                                }
                            }
                        }
                    }
                }
            }
            launch {
                retrying {
                    messages.observeIncomingMessages(userId, since).collect { rows ->
                        val account = accounts.findByIdOrNull(userId) ?: return@collect
                        rows.forEach { message ->
                            delivery.deliver(userId, "dm:${message.messageId}", message.createdAt) {
                                if (!SystemNotificationPolicy.allows(account, "DIRECT_MESSAGES", message.senderId)) {
                                    true
                                } else {
                                    publisher.postMessage(account, message)
                                }
                            }
                        }
                    }
                }
            }
            // Each stream has its own supervisor/retry: a failed decrypt must not kill public alerts.
            launch { retrying { messages.collectNewMessages(userId) } }
            launch { publicEvents(userId, since, PUBLIC_KINDS, EVENT_PAGE_SIZE) }
            launch { publicEvents(userId, since, listOf(NostrEventKind.FollowList.value), FOLLOW_PAGE_SIZE) }
            launch {
                retrying {
                    val ownRelays = relays.configuredUserRelays(userId)
                    if (ownRelays.isNotEmpty()) {
                        relays.subscribeAccountEvents(
                            userId,
                            RelayFilter(
                                kinds = listOf(NostrEventKind.EncryptedDirectMessages.value),
                                pubkeyTags = listOf(userId),
                                since = since,
                                limit = EVENT_PAGE_SIZE,
                            ),
                            ownRelays,
                        ).collect { event -> messages.receiveMessageEvent(userId, event) }
                    }
                }
            }
            launch {
                retrying {
                    wallets.observePaymentNotifications(userId, since).collect { payment ->
                        val account = accounts.findByIdOrNull(userId) ?: return@collect
                        delivery.deliver(userId, "wallet:${payment.id}", payment.createdAt) {
                            if (!SystemNotificationPolicy.allows(account, "WALLET_TRANSACTIONS", null)) {
                                true
                            } else {
                                publisher.postWallet(
                                    account,
                                    payment.id,
                                    payment.createdAt,
                                    payment.incoming,
                                    payment.amountSats,
                                )
                            }
                        }
                    }
                }
            }
        }

    private suspend fun publicEvents(
        userId: String,
        since: Long,
        kinds: List<Int>,
        limit: Int,
    ) {
        retrying {
            val own = relays.configuredUserRelays(userId)
            val seen = LinkedHashSet<String>()
            relays.subscribeAccountEvents(
                userId,
                RelayFilter(
                    kinds = kinds,
                    pubkeyTags = listOf(userId),
                    since = since,
                    limit = limit,
                ),
                own.ifEmpty { FALLBACK_RELAYS },
                // Public bootstrap relays are not the account's chosen private inboxes.
                authenticate = own.isNotEmpty(),
            ).collect { event ->
                if (event.id !in seen) {
                    notifications.receiveNotificationEvent(userId, event)
                    seen.add(event.id)
                    if (seen.size > MAX_SESSION_EVENTS) seen.remove(seen.first())
                }
            }
        }
    }

    /** Periodic renewal also picks up relay-list changes and retries pools with no read clients. */
    // This is the boundary for independent network/decryption streams; cancellation is rethrown.
    @Suppress("TooGenericExceptionCaught")
    private suspend fun retrying(block: suspend () -> Unit) {
        while (currentCoroutineContext().isActive) {
            try {
                withTimeoutOrNull(15.minutes) { block() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Napier.w(throwable = error) { "Relay notification listener will retry." }
            }
            delay(RETRY_DELAY_MS)
        }
    }

    companion object {
        private const val RETRY_DELAY_MS = 10_000L
        private const val MAX_SESSION_EVENTS = 2048
        private const val EVENT_PAGE_SIZE = 200
        private const val FOLLOW_PAGE_SIZE = 20
        private val PUBLIC_KINDS = listOf(
            NostrEventKind.ShortTextNote.value,
            NostrEventKind.Comment.value,
            NostrEventKind.PictureNote.value,
            NostrEventKind.Reaction.value,
            NostrEventKind.ShortTextNoteRepost.value,
            NostrEventKind.GenericRepost.value,
            NostrEventKind.Zap.value,
        )

        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, RelayNotificationService::class.java))
            } catch (error: IllegalStateException) {
                // Android can revoke the start exemption while an Activity is leaving the screen.
                // ProcessLifecycleOwner.onStart retries on the next foreground entry.
                Napier.w(throwable = error) { "Cannot start relay notifications until the app is visible." }
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, RelayNotificationService::class.java))
        }
    }
}
