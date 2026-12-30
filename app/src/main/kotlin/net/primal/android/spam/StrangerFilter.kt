package net.primal.android.spam

import java.util.concurrent.ConcurrentHashMap
import net.primal.core.utils.serialization.decodeFromJsonStringOrNull
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.pow.provenWork
import net.primal.domain.notifications.Notification
import net.primal.domain.notifications.NotificationType

/**
 * What a stranger writes at the user and the user does not want to see. Whoever the account
 * follows, its network and itself are always shown.
 *
 * @param minimumBits the proof of work that lets a stranger's post through ([provenWork]), for the
 *   many apps that never mine; null when work is not asked for.
 * @param spamJudge hides the replies of strangers it recognises as spammers, except [notSpam].
 *
 * With neither, only the network is wanted: every stranger is hidden.
 */
data class StrangerFilter(
    val following: Set<String>,
    val network: Set<String> = emptySet(),
    val minimumBits: Int? = null,
    val spamJudge: SpamJudge? = null,
    val notSpam: Set<String> = emptySet(),
) {
    private val networkOnly get() = minimumBits == null && spamJudge == null

    /** @param rawEvent the event's JSON; under proof of work, a post that cannot be checked is shown. */
    suspend fun hides(
        authorId: String,
        rawEvent: String?,
        isPrivate: Boolean = false,
        isReply: Boolean = true,
    ): Boolean =
        when {
            trusts(authorId) -> false
            networkOnly -> true
            // A private reply arrives gift wrapped: the work was on the wrap, none is left to check.
            isPrivate -> false
            else -> lacksWork(rawEvent) || (isReply && isLikelySpammer(authorId))
        }

    /** Those of [authorIds] whose replies are hidden as likely spam, for the user to correct. */
    suspend fun spammersAmong(authorIds: Collection<String>): Set<String> =
        authorIds.toSet().filterTo(mutableSetOf()) { isLikelySpammer(it) }

    private suspend fun isLikelySpammer(authorId: String): Boolean =
        spamJudge != null && !trusts(authorId) && authorId !in notSpam && spamJudge.isSpammer(authorId)

    private fun lacksWork(rawEvent: String?): Boolean =
        minimumBits != null &&
            rawEvent?.decodeFromJsonStringOrNull<NostrEvent>()?.let { workOf(it) < minimumBits } == true

    /** Only notifications about something a person wrote: a like or a zap is never hidden. */
    suspend fun hides(notification: Notification): Boolean {
        if (notification.type !in WRITTEN_AT_THE_USER) return false
        // For these the notification is the other person's note, and their ids are the same.
        val note = notification.actionOnPost?.takeIf { it.eventId == notification.notificationId }
        return if (note != null) {
            hides(
                authorId = note.author.authorId,
                rawEvent = note.rawNostrEvent,
                isPrivate = note.isPrivate,
                isReply = notification.type in REPLIES,
            )
        } else {
            val authorId = notification.actionUserId
            authorId != null &&
                hides(authorId = authorId, rawEvent = null, isReply = notification.type in REPLIES)
        }
    }

    private fun trusts(authorId: String) = authorId in following || authorId in network

    private fun workOf(event: NostrEvent): Int {
        if (verified.size >= MAX_VERIFIED) verified.clear()
        return verified.getOrPut(event) { event.provenWork() }
    }

    private companion object {
        val WRITTEN_AT_THE_USER = setOf(
            NotificationType.YOUR_POST_WAS_REPLIED_TO,
            NotificationType.YOU_WERE_MENTIONED_IN_POST,
            NotificationType.YOUR_POST_WAS_MENTIONED_IN_POST,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.REPLY_TO_REPLY,
            NotificationType.YOUR_POST_WAS_PRIVATELY_REPLIED_TO,
        )

        /** The spam model only knows replies: a mention or a quote is not its to judge. */
        val REPLIES = setOf(
            NotificationType.YOUR_POST_WAS_REPLIED_TO,
            NotificationType.POST_YOU_WERE_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.POST_YOUR_POST_WAS_MENTIONED_IN_WAS_REPLIED_TO,
            NotificationType.REPLY_TO_REPLY,
        )

        const val MAX_VERIFIED = 2_000

        /** Keyed by the whole event, so a forged copy cannot borrow a genuine one's result. */
        val verified = ConcurrentHashMap<NostrEvent, Int>()
    }
}
