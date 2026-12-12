package net.primal.android.core.push

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import com.librenostr.android.R
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import net.primal.android.MainActivity
import net.primal.android.core.utils.hasNotificationPermission
import net.primal.android.user.domain.UserAccount
import net.primal.domain.messages.DirectMessage
import net.primal.domain.nostr.utils.asEllipsizedNpub
import net.primal.domain.notifications.Notification as SocialNotification
import net.primal.domain.notifications.NotificationType

@Singleton
class SystemNotificationPublisher @Inject constructor(@ApplicationContext private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    private val postMutex = Mutex()
    private var lastPostAt = 0L

    init {
        CHANNEL_LABELS.forEach { (category, label) ->
            manager.createNotificationChannel(
                NotificationChannel(channelId(category), context.getString(label), NotificationManager.IMPORTANCE_HIGH)
                    .apply { enableVibration(true) },
            )
        }
        manager.createNotificationChannel(
            NotificationChannel(
                SERVICE_CHANNEL,
                context.getString(R.string.system_notifications_service_channel),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { setShowBadge(false) },
        )
    }

    fun listeningNotification(): Notification =
        NotificationCompat.Builder(context, SERVICE_CHANNEL)
            .setSmallIcon(R.drawable.outkast_stat_icon)
            .setContentTitle(context.getString(R.string.system_notifications_listening_title))
            .setContentText(context.getString(R.string.system_notifications_listening_body))
            .setContentIntent(open("https://nostrich.org/notifications"))
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()

    suspend fun post(account: UserAccount, notification: SocialNotification): Boolean {
        val actor = notification.actionByUser?.displayName?.takeIf { it.isNotBlank() }
            ?: notification.actionByUser?.handle?.takeIf { it.isNotBlank() }
            ?: notification.actionUserId?.asEllipsizedNpub().orEmpty()
        val action = context.getString(
            if (notification.type == NotificationType.YOUR_POST_WAS_ZAPPED && notification.actionPostId == null) {
                R.string.system_notifications_profile_zap
            } else {
                actionLabel(notification.type)
            },
        )
        val text = if (notification.satsZapped != null) {
            context.getString(R.string.system_notifications_zap_amount, notification.satsZapped)
        } else {
            notification.actionOnPost?.content.orEmpty().take(MAX_PREVIEW)
        }
        // The inbox works for every type, including private replies and addressable events.
        return post(
            account,
            notification.notificationId,
            SystemNotificationPolicy.category(notification.type),
            "$actor $action".trim(),
            text,
            notification.createdAt,
            "https://nostrich.org/notifications",
            private = notification.type == NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO,
        )
    }

    suspend fun postMessage(account: UserAccount, message: DirectMessage): Boolean =
        post(
            account,
            "dm:${message.messageId}",
            "DIRECT_MESSAGES",
            context.getString(R.string.new_message_title),
            message.content.take(MAX_PREVIEW),
            message.createdAt,
            "https://nostrich.org/messages/${message.senderId}",
            private = true,
        )

    suspend fun postWallet(
        account: UserAccount,
        id: String,
        createdAt: Long,
        incoming: Boolean,
        amountSats: Long,
    ): Boolean =
        post(
            account,
            "wallet:$id",
            "WALLET_TRANSACTIONS",
            context.getString(
                if (incoming) {
                    R.string.system_notifications_payment_received
                } else {
                    R.string.system_notifications_payment_sent
                },
            ),
            context.getString(R.string.system_notifications_zap_amount, amountSats),
            createdAt,
            "https://nostrich.org/notifications",
            private = true,
        )

    // These are the fields of the Android notification; keeping them together makes delivery auditable.
    @Suppress("MissingPermission", "LongParameterList") // Permission checked before notify, including its channel.
    private suspend fun post(
        account: UserAccount,
        id: String,
        category: String,
        title: String,
        text: String,
        createdAt: Long,
        destination: String,
        private: Boolean,
    ): Boolean = postMutex.withLock {
        val channel = channelId(category)
        if (!context.hasNotificationPermission(channel)) return@withLock false
        // Android silently drops excessive enqueue bursts. Pace all accounts and categories together.
        delay((MIN_POST_INTERVAL_MS - (SystemClock.elapsedRealtime() - lastPostAt)).coerceAtLeast(0))
        val visible = manager.activeNotifications.filter { it.tag?.startsWith("outkast:") == true }
        if (visible.size >= MAX_VISIBLE_EVENTS) {
            visible.minByOrNull { it.postTime }?.let { manager.cancel(it.tag, it.id) }
        }
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.outkast_stat_icon)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(account.userDisplayName)
            .setContentIntent(open(destination, account.pubkey))
            .setWhen(TimeUnit.SECONDS.toMillis(createdAt))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(if (private) NotificationCompat.VISIBILITY_SECRET else NotificationCompat.VISIBILITY_PRIVATE)
            .setCategory(
                if (category == "DIRECT_MESSAGES") {
                    NotificationCompat.CATEGORY_MESSAGE
                } else {
                    NotificationCompat.CATEGORY_SOCIAL
                },
            )
            .build()
        // String tags avoid hash collisions between accounts or two different event ids.
        manager.notify("outkast:${account.pubkey}:$id", EVENT_NOTIFICATION_ID, notification)
        lastPostAt = SystemClock.elapsedRealtime()
        true
    }

    private fun open(destination: String, ownerId: String? = null): PendingIntent =
        PendingIntent.getActivity(
            context,
            ownerId?.hashCode() ?: 0,
            Intent(
                context,
                if (ownerId == null) MainActivity::class.java else NotificationOpenActivity::class.java,
            ).apply {
                action = Intent.ACTION_VIEW
                data = Uri.parse(destination).buildUpon().apply {
                    if (ownerId != null) appendQueryParameter("account", ownerId)
                }.build()
                if (ownerId != null) putExtra(NotificationOpenActivity.OWNER_ID, ownerId)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    // Exhaustive: adding an in-app notification must also provide its system-notification label.
    @Suppress("CyclomaticComplexMethod")
    private fun actionLabel(type: NotificationType): Int =
        when (type) {
            NotificationType.NEW_USER_FOLLOWED_YOU -> R.string.notification_list_item_followed_you
            NotificationType.YOUR_POST_WAS_ZAPPED -> R.string.notification_list_item_zapped_your_post
            NotificationType.YOUR_POST_WAS_LIKED -> R.string.notification_list_item_liked_your_post
            NotificationType.YOUR_POST_WAS_REPOSTED -> R.string.notification_list_item_reposted_your_post
            NotificationType.YOUR_POST_WAS_REPLIED_TO -> R.string.notification_list_item_replied_to_your_post
            NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO ->
                R.string.notification_list_item_privately_replied_to_your_post
            NotificationType.YOU_WERE_MENTIONED_IN_POST -> R.string.notification_list_item_mentioned_you_in_post
            NotificationType.YOUR_POST_WAS_MENTIONED_IN_POST -> R.string.notification_list_item_mentioned_your_post
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED ->
                R.string.notification_list_item_post_you_were_mentioned_in_was_zapped
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_LIKED ->
                R.string.notification_list_item_post_you_were_mentioned_in_was_liked
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPOSTED ->
                R.string.notification_list_item_post_you_were_mentioned_in_was_reposted
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPLIED_TO ->
                R.string.notification_list_item_post_you_were_mentioned_in_was_replied_to
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED ->
                R.string.notification_list_item_post_where_you_post_was_mentioned_was_zapped
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_LIKED ->
                R.string.notification_list_item_post_where_you_post_was_mentioned_was_liked
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPOSTED ->
                R.string.notification_list_item_post_where_you_post_was_mentioned_was_reposted
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPLIED_TO ->
                R.string.notification_list_item_post_where_you_post_was_mentioned_was_replied_to
            NotificationType.YOUR_POST_WAS_HIGHLIGHTED -> R.string.notification_list_item_highlighted_your_article
            NotificationType.YOUR_POST_WAS_BOOKMARKED -> R.string.notification_list_item_bookmarked_your_post
            NotificationType.LIVE_EVENT_HAPPENING -> R.string.notification_list_item_is_live
            NotificationType.REPLY_TO_REPLY -> R.string.notification_list_item_replied_in_your_thread
        }

    companion object {
        const val SERVICE_CHANNEL = "outkast_relay_listener"
        const val SERVICE_NOTIFICATION_ID = 4200
        const val EVENT_NOTIFICATION_ID = 4201
        private const val MAX_PREVIEW = 500
        private const val MIN_POST_INTERVAL_MS = 350L
        private const val MAX_VISIBLE_EVENTS = 40
        fun channelId(category: String) = "outkast_${category.lowercase()}"
        private val CHANNEL_LABELS = mapOf(
            "NEW_FOLLOWS" to R.string.settings_notifications_group_new_followers,
            "ZAPS" to R.string.notifications_filter_zaps_title,
            "REACTIONS" to R.string.system_notifications_reactions_channel,
            "REPLIES" to R.string.system_notifications_replies_channel,
            "REPOSTS" to R.string.notifications_filter_reposts_title,
            "MENTIONS" to R.string.system_notifications_mentions_channel,
            "DIRECT_MESSAGES" to R.string.messages_title,
            "WALLET_TRANSACTIONS" to R.string.system_notifications_wallet_channel,
            "LIVE_EVENT_HAPPENING" to R.string.live_stream_chip_title,
        )
    }
}
