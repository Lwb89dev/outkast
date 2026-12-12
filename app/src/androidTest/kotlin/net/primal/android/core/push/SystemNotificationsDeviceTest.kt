package net.primal.android.core.push

import android.app.ActivityManager
import android.app.NotificationManager
import android.content.Intent
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import fr.acinq.secp256k1.Hex
import java.util.UUID
import java.lang.reflect.Proxy
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.publisher.PrimalPublisher
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import net.primal.android.PrimalApp
import net.primal.android.user.domain.UserAccount
import net.primal.core.networking.primal.PrimalApiClient
import net.primal.core.nips.encryption.service.NostrEncryptionServiceImpl
import net.primal.data.local.dao.notifications.NotificationData
import net.primal.data.local.dao.notifications.NotificationGroupCrossRef
import net.primal.data.repository.factory.PrimalRepositoryFactory
import net.primal.domain.global.ContentAppSettings
import net.primal.domain.messages.Nip17Message
import net.primal.domain.messages.Nip17Transport
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.MessageCipher
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.toUnsignedEvent
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import net.primal.domain.nostr.relay.RelayEventQuerier
import net.primal.domain.notifications.NotificationGroup
import net.primal.domain.notifications.NotificationType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Opt-in smoke test for a signed installed app. Uses a temporary identity, never publishes an
 * event, and removes its account and rows in finally. Real Android service/Room/NotificationManager.
 */
class SystemNotificationsDeviceTest {
    @Test
    fun backgroundServiceDeliversAllTypesAndBothDmProtocols(): Unit =
        runBlocking {
            assumeTrue(InstrumentationRegistry.getArguments().getString("outkast.systemNotificationSmoke") == "true")
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            val accounts = (context.applicationContext as PrimalApp).userAccountsStore.get()
            val database = PrimalRepositoryFactory.resolveCachingDatabase()
            val manager = context.getSystemService(NotificationManager::class.java)
            val receiver = CryptoUtils.generateHexEncodedKeypair()
            val sender = CryptoUtils.generateHexEncodedKeypair()
            val owner = receiver.pubKey
            var at = System.currentTimeMillis() / 1000
            val prefix = "outkast:$owner:"
            val account = UserAccount.buildLocal(owner).copy(
                userDisplayName = "OUTKAST notification test",
                pushNotificationsEnabled = true,
                following = setOf(sender.pubKey),
                appSettings = ContentAppSettings(notifications = buildJsonObject {}),
            )
            val api = forbiddenDependency<PrimalApiClient>()
            val querier = object : RelayEventQuerier {
                override suspend fun query(filter: RelayFilter): List<NostrEvent> = emptyList()
            }
            val notificationRepository = PrimalRepositoryFactory.createNotificationRepository(
                api,
                relayEventQuerier = querier,
            )
            val expected = mutableSetOf<String>()
            fun activeTags() =
                manager.activeNotifications.mapNotNull { it.tag }.filter {
                    it.startsWith(
                        prefix,
                    )
                }.toSet()
            suspend fun awaitTag(id: String) {
                expected += "$prefix$id"
                withTimeout(15_000) { while ("$prefix$id" !in activeTags()) delay(100) }
            }
            try {
                context.packageManager.getLaunchIntentForPackage(context.packageName)?.let { launch ->
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(launch)
                }
                accounts.upsertAccount(account)
                RelayNotificationService.start(context)
                withTimeout(15_000) {
                    while (manager.activeNotifications.none { it.id == SystemNotificationPublisher.SERVICE_NOTIFICATION_ID }) {
                        delay(100)
                    }
                }
                // Delivery below happens with no Activity visible.
                instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_HOME").close()
                instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_SLEEP").close()
                delay(1500)
                @Suppress("DEPRECATION")
                val listenerStillForeground = context.getSystemService(ActivityManager::class.java)
                    .getRunningServices(Int.MAX_VALUE)
                    .any { it.service.className == RelayNotificationService::class.java.name && it.foreground }
                assertTrue("Background restrictions must not demote the listener", listenerStillForeground)
                at = System.currentTimeMillis() / 1000

                NotificationType.entries.forEach { type ->
                    val id = "smoke:${UUID.randomUUID()}"
                    database.notifications().upsertAll(
                        listOf(
                            NotificationData(
                                notificationId = id,
                                ownerId = owner,
                                createdAt = at,
                                type = type,
                                actionUserId = sender.pubKey,
                                satsZapped = if (type == NotificationType.YOUR_POST_WAS_ZAPPED) 21 else null,
                            ),
                        ),
                    )
                    database.notificationGroupCrossRef().insertAll(
                        listOf(
                            NotificationGroupCrossRef(
                                notificationId = id,
                                ownerId = owner,
                                groupKey = NotificationGroup.ALL.name,
                            ),
                        ),
                    )
                    awaitTag(id)
                    val posted = manager.activeNotifications.single { it.tag == "$prefix$id" }
                    assertEquals(
                        SystemNotificationPublisher.channelId(SystemNotificationPolicy.category(type)),
                        posted.notification.channelId,
                    )
                    Log.i(TAG, "PASS background system delivery: ${type.name}")
                    delay(500) // Stay below Android's notification enqueue rate limit.
                }

                // A real signed kind-7 event goes through relay derivation and persistence.
                val reaction = NostrUnsignedEvent(
                    pubKey = sender.pubKey,
                    createdAt = at,
                    kind = 7,
                    content = "+",
                    tags = listOf(tag("p", owner), tag("e", "a".repeat(64))),
                )
                    .signOrThrow(hexPrivateKey = Hex.decode(sender.privateKey))
                notificationRepository.receiveNotificationEvent(owner, reaction)
                awaitTag(reaction.id)
                manager.cancel("$prefix${reaction.id}", SystemNotificationPublisher.EVENT_NOTIFICATION_ID)
                expected -= "$prefix${reaction.id}"
                notificationRepository.receiveNotificationEvent(owner, reaction)
                delay(1000)
                assertFalse(
                    "A replay must not recreate a dismissed notification",
                    "$prefix${reaction.id}" in activeTags(),
                )
                Log.i(TAG, "PASS signed live reaction import and persistent replay deduplication")

                val encryption = NostrEncryptionServiceImpl()
                val cipher = object : MessageCipher {
                    override fun encryptMessage(userId: String, participantId: String, content: String): String =
                        error("The device smoke test must never send a message")
                    override fun decryptMessage(userId: String, participantId: String, content: String): String =
                        encryption.nip04Decrypt(receiver.privateKey, participantId, content).getOrThrow()
                }
                val rumor = Nip17Message(
                    eventId = "b".repeat(64),
                    outerEventId = "c".repeat(64),
                    kind = 14,
                    senderId = sender.pubKey,
                    recipientIds = listOf(owner),
                    createdAt = at,
                    content = "OUTKAST NIP-17 notification test",
                    tags = listOf(tag("p", owner)),
                )
                val transport = Proxy.newProxyInstance(
                    Nip17Transport::class.java.classLoader, arrayOf(Nip17Transport::class.java),
                ) { _, method, args ->
                    check(method.name == "subscribeMessages" && args?.firstOrNull() == owner)
                    flowOf(rumor)
                } as Nip17Transport
                val chat = PrimalRepositoryFactory.createChatRepository(
                    api,
                    cipher,
                    forbiddenDependency<PrimalPublisher>(),
                    relayEventQuerier = querier,
                    nip17Transport = transport,
                )
                val legacy = NostrUnsignedEvent(
                    pubKey = sender.pubKey,
                    createdAt = at,
                    kind = 4,
                    tags = listOf(tag("p", owner)),
                    content = encryption.nip04Encrypt(
                        sender.privateKey,
                        owner,
                        "OUTKAST NIP-04 notification test",
                    ).getOrThrow(),
                )
                    .signOrThrow(hexPrivateKey = Hex.decode(sender.privateKey))
                chat.receiveMessageEvent(owner, legacy)
                awaitTag("dm:${legacy.id}")
                delay(500)
                chat.collectNewMessages(owner)
                awaitTag("dm:${rumor.eventId}")
                assertTrue(expected.all { it in activeTags() })
                assertTrue(
                    manager.activeNotifications.filter { it.tag?.startsWith("${prefix}dm:") == true }
                        .all { it.notification.visibility == android.app.Notification.VISIBILITY_SECRET },
                )
                Log.i(TAG, "PASS NIP-04 decryption and NIP-17 repository delivery with private lock-screen visibility")
                // Test each requested Android switch against the running service, independently.
                val selectable = mapOf(
                    "REACTIONS" to NotificationType.YOUR_POST_WAS_LIKED,
                    "REPLIES" to NotificationType.YOUR_POST_WAS_REPLIED_TO,
                    "ZAPS" to NotificationType.YOUR_POST_WAS_ZAPPED,
                    "DIRECT_MESSAGES" to null,
                    "NEW_FOLLOWS" to NotificationType.NEW_USER_FOLLOWED_YOU,
                )
                suspend fun setCategory(category: String, enabled: Boolean) {
                    accounts.getAndUpdateAccount(owner) {
                        val settings = checkNotNull(appSettings)
                        copy(appSettings = settings.copy(pushNotifications = JsonObject(
                            settings.pushNotifications + (category to JsonPrimitive(enabled)),
                        )))
                    }
                    accounts.userAccounts.first { all ->
                        all.first { it.pubkey == owner }.appSettings?.pushNotifications?.get(category) == JsonPrimitive(enabled)
                    }
                }
                suspend fun injectCategory(type: NotificationType?): String {
                    if (type == null) {
                        val dm = legacy.toUnsignedEvent().copy(content = encryption.nip04Encrypt(
                            sender.privateKey, owner, "Category switch test ${UUID.randomUUID()}",
                        ).getOrThrow()).signOrThrow(hexPrivateKey = Hex.decode(sender.privateKey))
                        chat.receiveMessageEvent(owner, dm)
                        return "dm:${dm.id}"
                    }
                    val id = "switch:${UUID.randomUUID()}"
                    database.notifications().upsertAll(listOf(NotificationData(
                        notificationId = id, ownerId = owner, createdAt = at, type = type,
                        actionUserId = sender.pubKey,
                    )))
                    database.notificationGroupCrossRef().insertAll(listOf(NotificationGroupCrossRef(
                        notificationId = id, ownerId = owner, groupKey = NotificationGroup.ALL.name,
                    )))
                    return id
                }
                val receipts = context.getSharedPreferences("system_notification_delivery", android.content.Context.MODE_PRIVATE)
                selectable.forEach { (category, type) ->
                    setCategory(category, false)
                    val blocked = injectCategory(type)
                    withTimeout(15_000) {
                        while (receipts.getStringSet("delivered:$owner", emptySet()).orEmpty()
                            .none { it.substringAfter('|') == blocked }) delay(100)
                    }
                    assertFalse("Disabled $category reached Android", "$prefix$blocked" in activeTags())
                    setCategory(category, true)
                    val allowed = injectCategory(type)
                    awaitTag(allowed)
                    assertFalse("Re-enabling $category replayed suppressed events", "$prefix$blocked" in activeTags())
                    Log.i(TAG, "PASS independent Android switch off/on: $category")
                    delay(400)
                }

                Log.i(
                    TAG,
                    "PASS ${NotificationType.entries.size} notification types, both DM protocols, background service and deduplication",
                )
            } finally {
                instrumentation.uiAutomation.executeShellCommand("input keyevent KEYCODE_WAKEUP").close()
                accounts.deleteAccount(owner)
                database.notifications().deleteAllByOwnerId(owner)
                database.notificationGroupCrossRef().deleteAllByOwnerId(owner)
                database.messages().deleteAllByOwnerId(owner)
                database.messageConversations().deleteAllByOwnerId(owner)
                manager.activeNotifications.filter { it.tag?.startsWith(prefix) == true }.forEach {
                    manager.cancel(
                        it.tag,
                        it.id,
                    )
                }
            }
        }

    private inline fun <reified T> forbiddenDependency(): T = Proxy.newProxyInstance(
        T::class.java.classLoader, arrayOf(T::class.java),
    ) { _, method, _ -> throw AssertionError("Unexpected central API/publishing call: ${method.name}") } as T

    private fun tag(name: String, value: String) =
        buildJsonArray {
            add(JsonPrimitive(name))
            add(JsonPrimitive(value))
        }

    private companion object {
        const val TAG = "OutkastNotificationSmoke"
    }
}
