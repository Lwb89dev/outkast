package net.primal.domain.posts

import androidx.paging.PagingData
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.Flow
import net.primal.core.utils.Result
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.links.EventUriNostrReference
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind

interface FeedRepository {

    fun feedBySpec(
        userId: String,
        feedSpec: String,
        kinds: List<Int> = DEFAULT_FEED_KINDS,
        allowMutedThreads: Boolean = false,
        /** See `WebOfTrustRepository` (`:domain:primal`'s `net.primal.domain.wot` package). */
        wotFilterActive: Boolean = false,
    ): Flow<PagingData<FeedPost>>

    suspend fun findNewestPosts(
        userId: String,
        feedDirective: String,
        allowMutedThreads: Boolean = false,
        wotFilterActive: Boolean = false,
        limit: Int,
    ): List<FeedPost>

    /**
     * Starts resolving the network feed (see `networkNotesFeedSpec`) without showing it, so that a screen that
     * opens it a moment later is served from what was already fetched. Calling it again while a load is running, or
     * soon after one, costs nothing. Does nothing on a repository that cannot reach relays.
     */
    suspend fun prefetchNetworkNotes(userId: String) = Unit

    suspend fun findRepostByPostId(postId: String, userId: String): Result<FeedPostRepostInfo>

    suspend fun deleteRepostById(
        postId: String,
        repostId: String,
        userId: String,
    )

    suspend fun deletePostById(postId: String, userId: String)

    suspend fun findAllPostsByIds(postIds: List<String>): List<FeedPost>

    suspend fun findPostsById(postId: String): FeedPost?

    /** The newest replies [authorId] wrote to notes, among those already stored: no relay is asked. */
    suspend fun findRecentReplies(authorId: String, limit: Int): List<AuthoredReply>

    fun observeConversation(userId: String, noteId: String): Flow<List<FeedPost>>

    suspend fun removeFeedSpec(userId: String, feedSpec: String)

    /**
     * Brings the feeds in line with a follow list the user has just published ([followListEvent]),
     * where [unfollowedIds] are the people who were on the previous list and are not on this one.
     *
     * The list the feeds read their authors from is cached for a few minutes, and the notes of an
     * unfollowed person are stored feed memberships rather than a live filter, so without this an
     * unfollow changed the button and nothing else: the person kept appearing in the following feed
     * until a full refresh, and refreshing within the cache window brought them back as well.
     */
    suspend fun onFollowListPublished(userId: String, followListEvent: NostrEvent, unfollowedIds: Set<String>)

    /**
     * Manually resumes older-notes pagination after the feed's RemoteMediator has deliberately
     * given up on APPEND (a bounded run of consecutive empty relay batches — not necessarily
     * "no more history exists", just nothing found in the spans probed so far). No scroll jump:
     * placeholders are off and rows are keyed by postId/repostId, so the resulting new
     * PagingSource generation re-anchors by key instead of jumping to the top.
     */
    suspend fun retryAppendFeed(userId: String, feedSpec: String)

    suspend fun replaceFeed(
        userId: String,
        feedSpec: String,
        snapshot: FeedPageSnapshot,
    )

    /**
     * Adds the notes of a newer-than-cached [snapshot] on top of the feed that is already stored,
     * without dropping anything. Meant for the "new notes" pill, whose snapshot is bounded by
     * `since` and therefore holds only the handful of notes that arrived after the cached head:
     * replacing the feed with it would throw away every older note already on screen.
     */
    suspend fun mergeNewestIntoFeed(
        userId: String,
        feedSpec: String,
        snapshot: FeedPageSnapshot,
    )

    @Throws(NetworkException::class, CancellationException::class)
    suspend fun fetchFeedPageSnapshot(
        userId: String,
        feedSpec: String,
        kinds: List<Int> = DEFAULT_FEED_KINDS,
        notes: String? = null,
        until: Long? = null,
        since: Long? = null,
        order: String? = "desc",
        limit: Int = DEFAULT_PAGE_SIZE,
    ): FeedPageSnapshot

    @Throws(NetworkException::class, CancellationException::class)
    suspend fun fetchConversation(
        userId: String,
        noteId: String,
        limit: Int = 100,
        kinds: List<Int> = DEFAULT_THREAD_KINDS,
    )

    suspend fun findConversation(userId: String, noteId: String): List<FeedPost>

    /**
     * The current classification of a single citation (a `nostr:` URI) inside [eventId]'s
     * content, straight from local storage. Null while it is still `Unsupported`
     * — i.e. still "not found" — or not stored at all.
     *
     * A citation's classification is a one-time snapshot taken when [eventId] was persisted, not
     * a live join, so it only ever changes when something explicitly re-derives it (a later fetch
     * of the cited note re-persisting it does this automatically). This lets a caller — the
     * "not found" card's manual retry, specifically — check the outcome right after asking for
     * that re-derivation, without needing the citing note's own PagingSource to observe the
     * write (it deliberately does not, to avoid invalidating every open feed on every unrelated
     * note fetch — see `FeedPagingSourceDaoReturnTypeConverter`'s own doc).
     */
    suspend fun findResolvedNostrUri(eventId: String, uri: String): EventUriNostrReference?

    /**
     * Emits notes published on the user's feed scope from now on, as the relays deliver them.
     *
     * A live REQ replaces polling: a new note is known about within a second of being published
     * instead of up to a poll interval later, and nothing is sent to the relays while nothing is
     * happening. History stays the paging path's job.
     */
    fun streamNewNotes(userId: String, feedSpec: String): Flow<NostrEvent>

    /**
     * The notes that quote [noteId], newest first, stored locally and ready to render.
     *
     * Empty when nobody quotes it or when no relay could be asked: a list behind a counter has nothing
     * better to say in either case.
     */
    suspend fun fetchQuotes(userId: String, noteId: String): List<FeedPost>

    companion object {
        const val DEFAULT_PAGE_SIZE = 20
        const val INITIAL_PAGE_SIZE = 50

        val DEFAULT_THREAD_KINDS = listOf(
            NostrEventKind.ShortTextNote.value,
            NostrEventKind.Comment.value,
            NostrEventKind.PictureNote.value,
            NostrEventKind.Poll.value,
            NostrEventKind.PollResponse.value,
            NostrEventKind.ZapPoll.value,
            NostrEventKind.ZapRequest.value,
            NostrEventKind.Zap.value,
        )

        val DEFAULT_FEED_KINDS = listOf(
            NostrEventKind.ShortTextNote.value,
            NostrEventKind.ShortTextNoteRepost.value,
            NostrEventKind.GenericRepost.value,
            NostrEventKind.PictureNote.value,
            NostrEventKind.Poll.value,
            NostrEventKind.ZapPoll.value,
        )
    }
}
