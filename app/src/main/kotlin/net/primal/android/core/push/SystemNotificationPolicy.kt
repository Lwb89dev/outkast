package net.primal.android.core.push

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import net.primal.android.user.domain.UserAccount
import net.primal.domain.notifications.Notification
import net.primal.domain.notifications.NotificationSettingsType.Preferences
import net.primal.domain.notifications.NotificationType

/** System switches are independent of the filters for the in-app inbox. */
internal object SystemNotificationPolicy {
    fun category(type: NotificationType): String =
        when (type) {
            NotificationType.NEW_USER_FOLLOWED_YOU -> "NEW_FOLLOWS"
            NotificationType.YOUR_POST_WAS_ZAPPED,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED,
            -> "ZAPS"
            NotificationType.YOUR_POST_WAS_LIKED,
            NotificationType.YOUR_POST_WAS_BOOKMARKED,
            NotificationType.YOUR_POST_WAS_HIGHLIGHTED,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_LIKED,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_LIKED,
            -> "REACTIONS"
            NotificationType.YOUR_POST_WAS_REPLIED_TO,
            NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.REPLY_TO_REPLY,
            -> "REPLIES"
            NotificationType.YOUR_POST_WAS_REPOSTED,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPOSTED,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPOSTED,
            -> "REPOSTS"
            NotificationType.YOU_WERE_MENTIONED_IN_POST,
            NotificationType.YOUR_POST_WAS_MENTIONED_IN_POST,
            -> "MENTIONS"
            NotificationType.LIVE_EVENT_HAPPENING -> "LIVE_EVENT_HAPPENING"
        }

    fun allows(
        account: UserAccount,
        category: String,
        actorId: String?,
    ): Boolean {
        if (!account.pushNotificationsEnabled || actorId == account.pubkey ||
            !account.appSettings?.pushNotifications.enabled(category, true)
        ) {
            return false
        }
        val followsOnly = when (category) {
            "DIRECT_MESSAGES" -> preference(account, Preferences.DMsFromFollows.id, true)
            "REACTIONS" -> preference(account, Preferences.ReactionsFromFollows.id, false)
            else -> false
        }
        return !followsOnly || actorId in account.following
    }

    fun allows(account: UserAccount, notification: Notification): Boolean {
        if (!allows(account, category(notification.type), notification.actionUserId)) return false
        val deepReplyAllowed = notification.type != NotificationType.REPLY_TO_REPLY ||
            preference(account, Preferences.ReplyRoReply.id, true)
        val mentionsAllowed = !preference(account, Preferences.HellThread.id, true) ||
            notification.actionOnPost?.tags?.count { it.firstOrNull() == JsonPrimitive("p") }
                ?.let { it <= MAX_MENTIONS } != false
        return deepReplyAllowed && mentionsAllowed
    }

    private fun preference(
        account: UserAccount,
        id: String,
        default: Boolean,
    ) = account.appSettings?.notificationsAdditional.enabled(id, default)

    private fun JsonObject?.enabled(id: String, default: Boolean): Boolean =
        (this?.get(id) as? JsonPrimitive)?.booleanOrNull ?: default

    private const val MAX_MENTIONS = 10
}
