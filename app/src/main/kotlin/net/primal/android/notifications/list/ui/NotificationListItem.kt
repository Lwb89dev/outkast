package net.primal.android.notifications.list.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.compose.ui.tooling.preview.PreviewParameterProvider
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.librenostr.android.R
import java.time.Instant
import net.primal.android.core.compose.AvatarOverlap
import net.primal.android.core.compose.AvatarThumbnailsRow
import net.primal.android.core.compose.NostrUserText
import net.primal.android.core.compose.WrappedContentWithSuffix
import net.primal.android.core.compose.asBeforeNowFormat
import net.primal.android.core.compose.icons.withPixelTheme
import net.primal.android.core.compose.notifications.toImagePainter
import net.primal.android.core.compose.preview.PrimalPreview
import net.primal.android.core.ext.openUriSafely
import net.primal.android.core.utils.isOnlyEmoji
import net.primal.android.core.utils.shortened
import net.primal.android.notes.feed.model.EventStatsUi
import net.primal.android.notes.feed.model.FeedPostAction
import net.primal.android.notes.feed.model.FeedPostUi
import net.primal.android.notes.feed.model.asNeventString
import net.primal.android.notes.feed.model.toNoteContentUi
import net.primal.android.notes.feed.note.ui.FeedNoteActionsRow
import net.primal.android.notes.feed.note.ui.NoteContent
import net.primal.android.notes.feed.note.ui.events.NoteCallbacks
import net.primal.android.theme.AppTheme
import net.primal.android.theme.domain.PrimalTheme.OutkastDark
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.notifications.NotificationType

@Composable
fun NotificationListItem(
    notifications: List<NotificationUi>,
    type: NotificationType,
    isSeen: Boolean,
    noteCallbacks: NoteCallbacks,
    onReplyClick: ((String) -> Unit)? = null,
    onPostLikeClick: ((FeedPostUi) -> Unit)? = null,
    onRepostClick: ((FeedPostUi) -> Unit)? = null,
    onBookmarkClick: ((FeedPostUi) -> Unit)? = null,
    onDefaultZapClick: ((FeedPostUi) -> Unit)? = null,
    onZapOptionsClick: ((FeedPostUi) -> Unit)? = null,
) {
    val activeUsersTotalSatsZapped = notifications
        .mapNotNull { it.actionUserSatsZapped }
        .sum()
        .takeIf { it > 0 }

    val postTotalSatsZapped = notifications
        .firstOrNull { it.actionPost?.stats != null }
        ?.actionPost
        ?.stats
        ?.satsZapped
        .takeIf { it != null && it > 0 }

    val postData = notifications.first().actionPost

    NotificationListItem(
        notifications = notifications,
        isSeen = isSeen,
        imagePainter = type.toImagePainter(),
        suffixText = type.toSuffixText(
            usersZappedCount = notifications.size,
            // `satsZapped` belongs to the notification and is therefore the reliable value
            // for both a single zap and a collapsed group. Post stats may still be absent or
            // stale while the notification has already arrived.
            totalSatsZapped = (activeUsersTotalSatsZapped ?: postTotalSatsZapped)?.shortened(),
            // There is no way to check a stream's current status anymore, so a
            // LIVE_EVENT_HAPPENING notification always reads as already ended.
            isLive = false,
        ),
        noteCallbacks = noteCallbacks,
        onPostAction = { postAction ->
            if (postData != null) {
                when (postAction) {
                    FeedPostAction.Reply -> onReplyClick?.invoke(
                        postData.asNeventString(),
                    )
                    FeedPostAction.Zap -> onDefaultZapClick?.invoke(postData)
                    FeedPostAction.Like -> onPostLikeClick?.invoke(postData)
                    FeedPostAction.Repost -> onRepostClick?.invoke(postData)
                    FeedPostAction.Bookmark -> onBookmarkClick?.invoke(postData)
                }
            }
        },
        onPostLongPressAction = { postAction ->
            if (postData != null && postAction == FeedPostAction.Zap) {
                onZapOptionsClick?.invoke(postData)
            }
        },
    )
}

@Composable
private fun NotificationListItem(
    notifications: List<NotificationUi>,
    isSeen: Boolean,
    imagePainter: Painter,
    suffixText: String,
    noteCallbacks: NoteCallbacks,
    onPostAction: ((FeedPostAction) -> Unit)? = null,
    onPostLongPressAction: ((FeedPostAction) -> Unit)? = null,
) {
    val firstNotification = notifications.first()
    val shouldDisplayIcon = firstNotification.notificationType.shouldDisplayIcon()

    Row(
        modifier = Modifier
            .background(color = AppTheme.colorScheme.surfaceVariant)
            .clickable(
                enabled = notifications.collapsedCount() == 1 || firstNotification.actionPost != null,
                onClick = {
                    if (notifications.collapsedCount() == 1) {
                        if (firstNotification.notificationType == NotificationType.NEW_USER_FOLLOWED_YOU) {
                            firstNotification.actionUserId?.let { noteCallbacks.onProfileClick?.invoke(it) }
                        } else {
                            firstNotification.actionPost?.openableNoteId()
                                ?.let { noteCallbacks.onNoteClick?.invoke(it) }
                        }
                    } else {
                        firstNotification.actionPost?.openableNoteId()
                            ?.let { noteCallbacks.onNoteClick?.invoke(it) }
                    }
                },
            ),
    ) {
        if (shouldDisplayIcon) {
            NotificationIconAndExtraStats(
                icon = imagePainter,
                notifications = notifications,
            )
        }

        NotificationContent(
            modifier = if (!shouldDisplayIcon) Modifier.padding(start = 16.dp) else Modifier,
            notifications = notifications,
            isSeen = isSeen,
            suffixText = suffixText,
            onPostAction = onPostAction,
            onPostLongPressAction = onPostLongPressAction,
            noteCallbacks = noteCallbacks,
        )
    }
}

@Composable
private fun NotificationContent(
    modifier: Modifier = Modifier,
    notifications: List<NotificationUi>,
    isSeen: Boolean,
    suffixText: String,
    onPostAction: ((FeedPostAction) -> Unit)?,
    onPostLongPressAction: ((FeedPostAction) -> Unit)?,
    noteCallbacks: NoteCallbacks,
) {
    val firstNotification = notifications.first()
    val actionPost = firstNotification.actionPost
    Column(
        modifier = modifier.fillMaxWidth(),
    ) {
        if (notifications.collapsedCount() == 1) {
            NotificationHeader(
                modifier = Modifier.padding(top = 12.dp, bottom = 12.dp, end = 12.dp),
                notification = notifications.first(),
                suffixText = suffixText,
                isSeen = isSeen,
                onProfileClick = noteCallbacks.onProfileClick,
            )
        } else {
            NotificationsGroupHeader(
                modifier = Modifier.padding(top = 12.dp, bottom = 12.dp, end = 12.dp),
                notifications = notifications,
                suffixText = suffixText,
                isSeen = isSeen,
                onProfileClick = noteCallbacks.onProfileClick,
            )
        }

        val localUriHandler = LocalUriHandler.current

        if (actionPost != null) {
            NoteContent(
                modifier = Modifier.padding(end = 16.dp),
                data = actionPost.toNoteContentUi(),
                expanded = false,
                onClick = { noteCallbacks.onNoteClick?.invoke(actionPost.openableNoteId()) },
                onUrlClick = { localUriHandler.openUriSafely(it) },
                noteCallbacks = noteCallbacks,
            )

            // Every action in this row is public, so a private reply gets none: tapping it opens the
            // thread, where it can be answered privately.
            if (!actionPost.isPrivate) {
                FeedNoteActionsRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp)
                        .padding(end = 16.dp),
                    eventStats = actionPost.stats,
                    onPostAction = onPostAction,
                    onPostLongPressAction = onPostLongPressAction,
                )
            } else {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun NotificationIconAndExtraStats(icon: Painter, notifications: List<NotificationUi>) {
    val firstNotification = notifications.first()
    Column(
        modifier = Modifier.padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (firstNotification.reaction != null && firstNotification.reaction.isOnlyEmoji()) {
            Text(
                modifier = Modifier
                    .padding(top = 16.dp),
                text = firstNotification.reaction,
                fontSize = 20.sp,
            )
        } else {
            Image(
                modifier = Modifier
                    .padding(top = 12.dp)
                    .size(32.dp),
                painter = icon.withPixelTheme(),
                contentDescription = null,
            )
        }

        val extraStat = notifications.extractExtraStat()
        if (extraStat != null && extraStat > 0) {
            // A bare number here reads as a like/repost/reply count for those notification
            // types, but for a zap it was ambiguous — nothing said this was an amount of sats
            // rather than, say, a count of zappers. Only the zap case needs the unit spelled out.
            val text = if (firstNotification.notificationType.isZapNotification()) {
                "${extraStat.shortened()} ${stringResource(id = R.string.wallet_sats_suffix)}"
            } else {
                extraStat.shortened()
            }
            Text(
                modifier = Modifier.padding(top = 8.dp),
                text = text,
                style = AppTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = firstNotification.extraStatColor(),
            )
        }
    }
}

@Composable
private fun NotificationUi.extraStatColor() =
    when (this.notificationType) {
        NotificationType.YOUR_POST_WAS_ZAPPED,
        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED,
        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED,
        -> AppTheme.extraColorScheme.zapped
        NotificationType.YOUR_POST_WAS_LIKED -> AppTheme.extraColorScheme.liked
        NotificationType.YOUR_POST_WAS_REPOSTED -> AppTheme.extraColorScheme.reposted
        NotificationType.YOUR_POST_WAS_REPLIED_TO -> AppTheme.extraColorScheme.replied
        else -> Color.Unspecified
    }

private fun NotificationType.isZapNotification() =
    this == NotificationType.YOUR_POST_WAS_ZAPPED ||
        this == NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED ||
        this == NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED

@Composable
private fun List<NotificationUi>.extractExtraStat() =
    when (first().notificationType) {
        NotificationType.YOUR_POST_WAS_ZAPPED,
        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED,
        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED,
        -> this.mapNotNull { it.actionUserSatsZapped }.sum()
        NotificationType.YOUR_POST_WAS_LIKED -> first().actionPost?.stats?.likesCount
        NotificationType.YOUR_POST_WAS_REPOSTED -> first().actionPost?.stats?.repostsCount
        NotificationType.YOUR_POST_WAS_REPLIED_TO -> first().actionPost?.stats?.repliesCount
        else -> null
    }

@Composable
private fun NotificationHeader(
    modifier: Modifier,
    notification: NotificationUi,
    suffixText: String,
    isSeen: Boolean,
    onProfileClick: ((String) -> Unit)? = null,
) {
    WrappedContentWithSuffix(
        modifier = modifier,
        wrappedContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderContent(
                    notifications = listOf(notification),
                    titlePaddingValues = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp),
                    suffixText = suffixText,
                    onProfileClick = onProfileClick,
                )
            }
        },
        suffixFixedContent = {
            BadgedBox(
                modifier = Modifier.fillMaxHeight(),
                badge = {
                    if (!isSeen) {
                        Badge(
                            modifier = Modifier.align(Alignment.TopEnd),
                            containerColor = AppTheme.colorScheme.primary,
                        )
                    }
                },
            ) {
                Text(
                    modifier = Modifier.padding(end = 8.dp),
                    text = notification.createdAt.asBeforeNowFormat(),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    style = AppTheme.typography.bodySmall,
                    color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                )
            }
        },
    )
}

@Composable
private fun NotificationsGroupHeader(
    modifier: Modifier,
    notifications: List<NotificationUi>,
    suffixText: String,
    isSeen: Boolean,
    onProfileClick: ((String) -> Unit)? = null,
) {
    val lastNotification = notifications.last()

    Column(
        modifier = modifier,
    ) {
        WrappedContentWithSuffix(
            wrappedContent = {
                AvatarThumbnailsRow(
                    modifier = Modifier.fillMaxWidth(),
                    avatarCdnImages = notifications.map { it.actionUserAvatarCdnImage },
                    avatarOverlap = AvatarOverlap.None,
                    hasAvatarBorder = false,
                    onClick = { index ->
                        notifications.getOrNull(index)?.actionUserId?.let { onProfileClick?.invoke(it) }
                    },
                )
            },
            suffixFixedContent = {
                BadgedBox(
                    modifier = Modifier.fillMaxHeight(),
                    badge = {
                        if (!isSeen) {
                            Badge(
                                modifier = Modifier.align(Alignment.TopEnd),
                                containerColor = AppTheme.colorScheme.primary,
                            )
                        }
                    },
                ) {
                    Text(
                        modifier = Modifier.padding(end = 8.dp),
                        text = lastNotification.createdAt.asBeforeNowFormat(),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        style = AppTheme.typography.bodySmall,
                        color = AppTheme.extraColorScheme.onSurfaceVariantAlt3,
                    )
                }
            },
        )

        HeaderContent(
            notifications = notifications,
            titlePaddingValues = PaddingValues(end = 8.dp, top = 8.dp),
            suffixText = suffixText,
            showAvatars = false,
            onProfileClick = onProfileClick,
        )
    }
}

@Composable
private fun HeaderContent(
    notifications: List<NotificationUi>,
    titlePaddingValues: PaddingValues,
    suffixText: String,
    showAvatars: Boolean = true,
    onProfileClick: ((String) -> Unit)? = null,
) {
    val firstNotification = notifications.first()

    if (showAvatars) {
        AvatarThumbnailsRow(
            avatarCdnImages = notifications.map { it.actionUserAvatarCdnImage },
            avatarOverlap = AvatarOverlap.None,
            hasAvatarBorder = false,
            onClick = { index ->
                notifications.getOrNull(index)?.actionUserId?.let { onProfileClick?.invoke(it) }
            },
        )
    }

    val andOthersText = pluralStringResource(
        R.plurals.notification_list_item_and_others,
        notifications.collapsedCount() - 1,
        notifications.collapsedCount() - 1,
    )

    NostrUserText(
        modifier = Modifier
            .fillMaxWidth()
            .padding(titlePaddingValues),
        style = AppTheme.typography.bodyMedium.copy(
            color = AppTheme.colorScheme.onSurface,
        ),
        maxLines = 2,
        displayName = firstNotification.actionUserDisplayName ?: "undefined",
        displayNameColor = AppTheme.colorScheme.onSurface,
        internetIdentifier = firstNotification.actionUserInternetIdentifier,
        internetIdentifierBadgeSize = 14.dp,
        internetIdentifierBadgeAlign = PlaceholderVerticalAlign.TextCenter,
        overflow = TextOverflow.Ellipsis,
        annotatedStringSuffixBuilder = {
            val appendText = when {
                notifications.collapsedCount() <= 1 -> suffixText
                firstNotification.notificationType == NotificationType.YOUR_POST_WAS_ZAPPED ->
                    "$andOthersText $suffixText"
                else -> andOthersText
            }
            if (firstNotification.actionUserInternetIdentifier.isNullOrEmpty()) append(' ')
            append(appendText)
        },
        profileId = firstNotification.actionUserId,
    )
}

/**
 * How many notifications a row speaks for.
 *
 * The unseen feed groups in memory and hands over the rows themselves; the seen feed collapses a
 * day of follows in SQL and hands over one row carrying a count. Taking the larger of the two lets
 * a single composable render either without knowing which path produced it.
 */
private fun List<NotificationUi>.collapsedCount(): Int =
    maxOf(size, maxOfOrNull { it.groupCount } ?: 1)

private fun NotificationType.shouldDisplayIcon(): Boolean {
    return when (this) {
        NotificationType.YOUR_POST_WAS_REPLIED_TO,
        NotificationType.REPLY_TO_REPLY,
        NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO,
        -> false
        else -> true
    }
}

@Composable
private fun NotificationType.toSuffixText(
    usersZappedCount: Int = 0,
    totalSatsZapped: String? = null,
    isLive: Boolean = true,
): String =
    when (this) {
        NotificationType.NEW_USER_FOLLOWED_YOU -> stringResource(
            id = R.string.notification_list_item_followed_you,
        )

        NotificationType.YOUR_POST_WAS_ZAPPED -> when (totalSatsZapped) {
            null -> stringResource(id = R.string.notification_list_item_zapped_your_post)
            else -> stringResource(
                id = R.string.notification_list_item_zapped_your_post_for_total_amount,
                totalSatsZapped,
            )
        }

        NotificationType.YOUR_POST_WAS_LIKED -> stringResource(
            id = R.string.notification_list_item_liked_your_post,
        )

        NotificationType.YOUR_POST_WAS_REPOSTED -> stringResource(
            id = R.string.notification_list_item_reposted_your_post,
        )

        NotificationType.YOUR_POST_WAS_REPLIED_TO -> stringResource(
            id = R.string.notification_list_item_replied_to_your_post,
        )

        NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO -> stringResource(
            id = R.string.notification_list_item_privately_replied_to_your_post,
        )

        NotificationType.YOU_WERE_MENTIONED_IN_POST -> stringResource(
            id = R.string.notification_list_item_mentioned_you_in_post,
        )

        NotificationType.YOUR_POST_WAS_MENTIONED_IN_POST -> stringResource(
            id = R.string.notification_list_item_mentioned_your_post,
        )

        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_ZAPPED -> when (totalSatsZapped) {
            null -> stringResource(
                id = R.string.notification_list_item_post_you_were_mentioned_in_was_zapped,
            )

            else -> when (usersZappedCount) {
                1 -> stringResource(
                    id = R.string.notification_list_item_post_you_were_mentioned_in_was_zapped_for,
                    totalSatsZapped,
                )

                in 2..Int.MAX_VALUE -> stringResource(
                    id = R.string.notification_list_item_post_you_were_mentioned_in_was_zapped_for_total_amount,
                    totalSatsZapped,
                )

                else -> stringResource(
                    id = R.string.notification_list_item_post_you_were_mentioned_in_was_zapped,
                )
            }
        }

        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_LIKED -> stringResource(
            id = R.string.notification_list_item_post_you_were_mentioned_in_was_liked,
        )

        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPOSTED -> stringResource(
            id = R.string.notification_list_item_post_you_were_mentioned_in_was_reposted,
        )

        NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPLIED_TO -> stringResource(
            id = R.string.notification_list_item_post_you_were_mentioned_in_was_replied_to,
        )

        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_ZAPPED -> when (totalSatsZapped) {
            null -> stringResource(
                id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_zapped,
            )

            else -> when (usersZappedCount) {
                1 -> stringResource(
                    id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_zapped_for,
                    totalSatsZapped,
                )

                in 2..Int.MAX_VALUE -> stringResource(
                    id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_zapped_for_total_amount,
                    totalSatsZapped,
                )

                else -> stringResource(
                    id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_zapped,
                )
            }
        }

        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_LIKED -> stringResource(
            id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_liked,
        )

        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPOSTED -> stringResource(
            id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_reposted,
        )

        NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPLIED_TO -> stringResource(
            id = R.string.notification_list_item_post_where_you_post_was_mentioned_was_replied_to,
        )

        NotificationType.YOUR_POST_WAS_HIGHLIGHTED -> stringResource(
            id = R.string.notification_list_item_highlighted_your_article,
        )

        NotificationType.YOUR_POST_WAS_BOOKMARKED -> stringResource(
            id = R.string.notification_list_item_bookmarked_your_post,
        )

        NotificationType.LIVE_EVENT_HAPPENING -> if (isLive) {
            stringResource(
                id = R.string.notification_list_item_is_live,
            )
        } else {
            stringResource(
                id = R.string.notification_list_item_was_live,
            )
        }

        NotificationType.REPLY_TO_REPLY -> stringResource(
            id = R.string.notification_list_item_replied_in_your_thread,
        )
    }

private val PreviewExamplePost = FeedPostUi(
    authorHandle = "alex",
    authorId = "",
    authorName = "Alex",
    content = "This is an example of #Nostr note.",
    hashtags = listOf("#Nostr"),
    postId = "",
    rawNostrEventJson = "",
    kind = NostrEventKind.ShortTextNote.value,
    stats = EventStatsUi(),
    timestamp = Instant.now(),
)

private class NotificationsParameterProvider : PreviewParameterProvider<List<NotificationUi>> {
    override val values: Sequence<List<NotificationUi>>
        get() = sequenceOf(
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.NEW_USER_FOLLOWED_YOU,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "alex",
                    actionUserInternetIdentifier = "alex@nostrich.org",
                    actionUserId = "",
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.NEW_USER_FOLLOWED_YOU,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "miljan",
                    actionUserInternetIdentifier = "miljan@nostrich.org",
                    actionUserId = "",
                ),
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.NEW_USER_FOLLOWED_YOU,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Alex",
                    actionUserInternetIdentifier = "alex@nostrich.org",
                    actionUserId = "",
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_ZAPPED,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_ZAPPED,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi Nakamoto",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_ZAPPED,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi Nakamoto",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_LIKED,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_REPOSTED,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_REPLIED_TO,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi Nakamoto",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOU_WERE_MENTIONED_IN_POST,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi Nakamoto",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "",
                    ownerId = "",
                    notificationType = NotificationType.YOUR_POST_WAS_MENTIONED_IN_POST,
                    createdAt = Instant.now(),
                    actionUserDisplayName = "Satoshi Nakamoto",
                    actionUserInternetIdentifier = "satoshi@nostrich.org",
                    actionUserId = "",
                    actionPost = PreviewExamplePost,
                    actionUserSatsZapped = 2121,
                ),
            ),
            listOf(
                NotificationUi(
                    notificationId = "live_stream_preview",
                    ownerId = "",
                    notificationType = NotificationType.LIVE_EVENT_HAPPENING,
                    createdAt = Instant.now(),
                    actionUserId = "hostId",
                    actionUserDisplayName = "RABBIT HOLE REC...",
                    actionPost = FeedPostUi(
                        postId = "naddr1streampreview",
                        authorId = "authorId",
                        authorName = "RABBIT HOLE REC...",
                        authorHandle = "rabbithole",
                        content = "",
                        rawNostrEventJson = "",
                        kind = NostrEventKind.ShortTextNote.value,
                        timestamp = Instant.now(),
                        stats = EventStatsUi(),
                    ),
                ),
            ),
        )
}

@Preview
@Composable
private fun PreviewUnseenNotificationsListItem(
    @PreviewParameter(NotificationsParameterProvider::class)
    notifications: List<NotificationUi>,
) {
    PrimalPreview(primalTheme = OutkastDark) {
        NotificationListItem(
            notifications = notifications,
            type = notifications.first().notificationType,
            isSeen = false,
            noteCallbacks = NoteCallbacks(),
        )
    }
}

@Preview
@Composable
private fun PreviewSeenNotificationsListItem(
    @PreviewParameter(NotificationsParameterProvider::class)
    notifications: List<NotificationUi>,
) {
    PrimalPreview(primalTheme = OutkastDark) {
        NotificationListItem(
            notifications = notifications,
            type = notifications.first().notificationType,
            isSeen = true,
            noteCallbacks = NoteCallbacks(),
        )
    }
}

/**
 * The note id opening this notification should navigate to.
 *
 * For an ordinary notification that is the note itself. A private reply has no note to open: it
 * exists only inside gift wraps and was never written to the public note cache, so navigating to
 * its own id lands on an empty thread. Opening the note it answers instead puts the reply on
 * screen in the conversation it belongs to, which is where it is readable.
 */
private fun FeedPostUi.openableNoteId(): String =
    if (isPrivate) threadParentId ?: threadRootId ?: postId else postId
