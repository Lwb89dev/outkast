package net.primal.android.core.push

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import net.primal.android.user.domain.UserAccount
import net.primal.domain.global.ContentAppSettings
import net.primal.domain.notifications.Notification
import net.primal.domain.notifications.NotificationType
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemNotificationPolicyTest {
    private val account = UserAccount(
        pubkey = "owner",
        authorDisplayName = "owner",
        userDisplayName = "owner",
    ).copy(pushNotificationsEnabled = true)
    private fun notification(type: NotificationType) =
        Notification(
            notificationId = "event",
            ownerId = "owner",
            createdAt = 123,
            type = type,
            actionUserId = "sender",
            actionByUser = null,
            actionOnPost = null,
        )

    @Test
    fun everyNotificationTypeHasAnEnabledSystemCategory() {
        NotificationType.entries.forEach { type ->
            assertTrue(type.name, SystemNotificationPolicy.category(type).isNotBlank())
            assertTrue(type.name, SystemNotificationPolicy.allows(account, notification(type)))
            assertFalse(
                type.name,
                SystemNotificationPolicy.allows(
                    account.copy(pushNotificationsEnabled = false),
                    notification(type),
                ),
            )
        }
    }

    @Test
    fun disablingEachPushCategoryDoesNotDependOnTabFilters() {
        NotificationType.entries.forEach { type ->
            val settings = ContentAppSettings(
                notifications = buildJsonObject {},
                pushNotifications = buildJsonObject {
                    put(SystemNotificationPolicy.category(type), JsonPrimitive(false))
                },
            )
            assertFalse(
                type.name,
                SystemNotificationPolicy.allows(
                    account.copy(appSettings = settings),
                    notification(type),
                ),
            )
        }
    }

    @Test
    fun directMessagePreferencesAndSelfCopiesAreRespected() {
        assertFalse(SystemNotificationPolicy.allows(account, "DIRECT_MESSAGES", "stranger"))
        assertTrue(
            SystemNotificationPolicy.allows(
                account.copy(following = setOf("sender")),
                "DIRECT_MESSAGES",
                "sender",
            ),
        )
        val settings =
            ContentAppSettings(
                notifications = buildJsonObject {},
                notificationsAdditional = buildJsonObject {
                    put("only_show_dm_notifications_from_users_i_follow", JsonPrimitive(false))
                },
            )
        assertTrue(SystemNotificationPolicy.allows(account.copy(appSettings = settings), "DIRECT_MESSAGES", "stranger"))
        assertFalse(SystemNotificationPolicy.allows(account, "DIRECT_MESSAGES", account.pubkey))
        assertFalse(
            SystemNotificationPolicy.allows(
                account,
                notification(NotificationType.YOUR_POST_WAS_LIKED)
                    .copy(actionUserId = account.pubkey),
            ),
        )
    }

    @Test
    fun reactionsCanBeLimitedToFollowsWithoutHidingOtherCategories() {
        val settings =
            ContentAppSettings(
                notifications = buildJsonObject {},
                notificationsAdditional = buildJsonObject {
                    put("only_show_reactions_from_users_i_follow", JsonPrimitive(true))
                },
            )
        val configured = account.copy(appSettings = settings)
        assertFalse(SystemNotificationPolicy.allows(configured, notification(NotificationType.YOUR_POST_WAS_LIKED)))
        assertTrue(SystemNotificationPolicy.allows(configured, notification(NotificationType.YOUR_POST_WAS_ZAPPED)))
        assertTrue(
            SystemNotificationPolicy.allows(
                configured.copy(following = setOf("sender")),
                notification(NotificationType.YOUR_POST_WAS_LIKED),
            ),
        )
    }
}
