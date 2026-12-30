package net.primal.data.repository.feed

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.map
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import net.primal.core.caching.MediaCacher
import net.primal.core.utils.Result
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.data.local.dao.events.EventUriNostr
import net.primal.data.local.dao.messages.PrivateThreadReplyData
import net.primal.data.local.dao.notes.FeedPost as FeedPostPO
import net.primal.data.local.db.CachingDatabase
import net.primal.data.local.queries.ChronologicalFeedWithRepostsQueryBuilder
import net.primal.data.local.queries.ExploreFeedQueryBuilder
import net.primal.data.local.queries.FeedQueryBuilder
import net.primal.data.remote.api.feed.FeedApi
import net.primal.data.remote.api.feed.model.MultiKindFeedBySpecRequestBody
import net.primal.data.remote.api.feed.model.MultiKindThreadRequestBody
import net.primal.data.repository.cache.LocalEventCache
import net.primal.data.repository.feed.paging.FeedSpecInvalidationTracker
import net.primal.data.repository.feed.paging.NoteFeedRemoteMediator
import net.primal.data.repository.feed.processors.FeedProcessor
import net.primal.data.repository.feed.processors.persistNoteRepliesAndArticleCommentsToDatabase
import net.primal.data.repository.feed.processors.persistToDatabaseAsTransaction
import net.primal.data.repository.fetch.FetchCoordinator
import net.primal.data.repository.mappers.local.mapAsFeedPostDO
import net.primal.data.repository.mappers.remote.asFeedPageSnapshot
import net.primal.data.repository.utils.cacheAvatarUrls
import net.primal.data.repository.utils.performTopologicalSortOrThis
import net.primal.domain.common.exception.NetworkException
import net.primal.domain.feeds.isAdvancedSearchFeedSpec
import net.primal.domain.feeds.isNetworkNotesFeedSpec
import net.primal.domain.feeds.isNotesBookmarkFeedSpec
import net.primal.domain.feeds.isProfileAuthoredMediaFeedSpec
import net.primal.domain.feeds.isRelayServableNotesFeedSpec
import net.primal.domain.feeds.isUserNotesLwrFeedSpec
import net.primal.domain.feeds.supportsNoteReposts
import net.primal.domain.links.EventUriNostrReference
import net.primal.domain.links.EventUriNostrType
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.isComment
import net.primal.domain.nostr.relay.RelayEventQuerier
import net.primal.domain.nostr.relay.RelayEventSubscriber
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.posts.AuthoredReply
import net.primal.domain.posts.FeedPageSnapshot
import net.primal.domain.posts.FeedPost as FeedPostDO
import net.primal.domain.posts.FeedPostAuthor
import net.primal.domain.posts.FeedPostRepostInfo
import net.primal.domain.posts.FeedRepository
import net.primal.domain.posts.FeedRepository.Companion.DEFAULT_PAGE_SIZE
import net.primal.domain.posts.ThreadRelation
import net.primal.domain.posts.threadRootId
import net.primal.shared.data.local.db.withTransaction

internal class FeedRepositoryImpl(
    private val feedApi: FeedApi,
    private val database: CachingDatabase,
    private val dispatcherProvider: DispatcherProvider,
    private val invalidationTracker: FeedSpecInvalidationTracker,
    private val mediaCacher: MediaCacher? = null,
    private val relayEventQuerier: RelayEventQuerier? = null,
    /** Shared with every other repository, so the dedupe spans the app and not one object. */
    private val localEventCache: LocalEventCache,
    private val fetchCoordinator: FetchCoordinator,
) : FeedRepository {

    private val notesFeedFetcher = relayEventQuerier?.let {
        RelayNotesFeedFetcher(
            querier = it,
            coordinator = fetchCoordinator,
            cache = localEventCache,
            localBookmarkedNoteIds = { ownerId, limit ->
                database.publicBookmarks().findBookmarkedNoteIds(userId = ownerId, limit = limit)
            },
        )
    }

    override fun feedBySpec(
        userId: String,
        feedSpec: String,
        kinds: List<Int>,
        allowMutedThreads: Boolean,
        wotFilterActive: Boolean,
    ): Flow<PagingData<FeedPostDO>> {
        return createPager(userId = userId, feedSpec = feedSpec, kinds = kinds) {
            database.feedPosts().feedQuery(
                query = feedQueryBuilder(
                    userId = userId,
                    feedSpec = feedSpec,
                    allowMutedThreads = allowMutedThreads,
                    wotFilterActive = wotFilterActive,
                ).feedQuery(),
            )
        }.flow.map { it.map { feedPostPO -> feedPostPO.mapAsFeedPostDO() } }
            .flowOn(dispatcherProvider.io())
    }

    override suspend fun findNewestPosts(
        userId: String,
        feedDirective: String,
        allowMutedThreads: Boolean,
        wotFilterActive: Boolean,
        limit: Int,
    ) = withContext(dispatcherProvider.io()) {
        database.feedPosts().newestFeedPosts(
            query = feedQueryBuilder(
                userId = userId,
                feedSpec = feedDirective,
                allowMutedThreads = allowMutedThreads,
                wotFilterActive = wotFilterActive,
            ).newestFeedPostsQuery(limit = limit),
        ).map { it.mapAsFeedPostDO() }
    }

    override suspend fun findRepostByPostId(postId: String, userId: String): Result<FeedPostRepostInfo> =
        withContext(dispatcherProvider.io()) {
            database.reposts().findByPostId(postId = postId, authorId = userId)?.let { repostData ->
                Result.success(
                    FeedPostRepostInfo(
                        repostId = repostData.repostId,
                        repostAuthorId = repostData.authorId,
                        repostAuthorDisplayName = null,
                        repostCreatedAt = repostData.createdAt,
                    ),
                )
            } ?: Result.failure(NoSuchElementException("User with given userId didn't repost target post."))
        }

    override suspend fun deleteRepostById(
        postId: String,
        repostId: String,
        userId: String,
    ) = withContext(dispatcherProvider.io()) {
        database.withTransaction {
            database.reposts().deleteById(repostId = repostId)
            database.eventUserStats().reduceEventUserStats(eventId = postId, userId = userId) {
                copy(reposted = false)
            }
            database.eventStats().reduceEventStats(eventId = postId) {
                copy(reposts = (reposts - 1).coerceAtLeast(0))
            }
        }
    }

    override suspend fun deletePostById(postId: String, userId: String) =
        withContext(dispatcherProvider.io()) {
            database.withTransaction {
                val post = database.posts().findAndDeletePostById(postId = postId)
                database.feedsConnections().deletePostConnections(eventId = postId)

                post?.replyToPostId?.let { replyToPostId ->
                    database.eventStats()
                        .reduceEventStats(eventId = replyToPostId) {
                            copy(replies = replies - 1)
                        }
                    database.eventUserStats()
                        .reduceEventUserStats(eventId = replyToPostId, userId = userId) {
                            copy(replied = false)
                        }
                }

                database.eventStats().deleteByEventId(eventId = postId)
                database.eventUserStats().deleteByEventId(eventId = postId)
                database.feedPostsRemoteKeys().deleteAllByEventId(eventId = postId)
            }
            invalidationTracker.invalidateAll()
        }

    override suspend fun findAllPostsByIds(postIds: List<String>): List<FeedPostDO> =
        withContext(dispatcherProvider.io()) {
            database.feedPosts().findAllPostsByIds(postIds).map { it.mapAsFeedPostDO() }
        }

    override suspend fun findPostsById(postId: String): FeedPostDO? =
        withContext(dispatcherProvider.io()) {
            database.feedPosts().findAllPostsByIds(listOf(postId)).firstOrNull()?.mapAsFeedPostDO()
        }

    /**
     * Two passes, so a comment opened straight from something already on screen renders on the
     * first one alone instead of waiting for the second.
     *
     * Pass one persists the thread's events with no profile metadata of their own attached.
     * That is not a gap for anyone already known: Room's `profiles` table already holds them from
     * wherever they were first seen, and the screen's own reactive query joins against its
     * *current* state regardless of what this particular write contained — only a genuinely new
     * author renders as a raw npub until pass two. Metadata and event-stats — like/reply/repost/
     * zap counters, which relay responses never carry — both need their own live relay round trip
     * that pass one's events do not, so tying the very first write to them used to mean the root
     * note stayed invisible for as long as that second round trip took, even when it was already
     * fully known and cached.
     */
    override suspend fun fetchConversation(
        userId: String,
        noteId: String,
        limit: Int,
        kinds: List<Int>,
    ) {
        withContext(dispatcherProvider.io()) {
            val querier = relayEventQuerier
            if (querier == null) {
                val response = try {
                    feedApi.getMultiKindThread(
                        MultiKindThreadRequestBody(
                            eventId = noteId,
                            userPubKey = userId,
                            kinds = kinds,
                            limit = limit,
                        ),
                    )
                } catch (error: NetworkException) {
                    throw NetworkException(message = error.message, cause = error)
                }
                mediaCacher?.cacheAvatarUrls(metadata = response.metadata, cdnResources = response.cdnResources)
                response.persistToDatabaseAsTransaction(userId = userId, database = database)
                response.persistNoteRepliesAndArticleCommentsToDatabase(noteId = noteId, database = database)
                return@withContext
            }

            val fetcher = RelayThreadFetcher(querier, localEventCache)
            val events = fetcher.fetchEvents(noteId = noteId, kinds = kinds, limit = limit)

            events.all.toThreadFeedResponse(
                metadata = emptyList(),
                referencedEvents = events.referencedNotes.map { it.asReferencedPrimalEvent() },
            ).let { eventsOnlyResponse ->
                eventsOnlyResponse.persistToDatabaseAsTransaction(userId = userId, database = database)
                eventsOnlyResponse.persistNoteRepliesAndArticleCommentsToDatabase(noteId = noteId, database = database)
            }

            // Relay responses do not contain Primal's synthetic stats payload. `events.all` mirrors
            // what `response.notes + response.articles + response.reposts` used to filter down to —
            // articles are never part of a thread response (see toThreadFeedResponse). Neither of
            // these depends on the other, so both are fetched together.
            val eventIds = events.all
                .filter {
                    it.kind == NostrEventKind.ShortTextNote.value ||
                        it.kind == NostrEventKind.ShortTextNoteRepost.value ||
                        it.kind == NostrEventKind.GenericRepost.value ||
                        it.kind == NostrEventKind.PictureNote.value ||
                        it.isComment()
                }
                .map { it.id }
                .distinct()

            val (metadata, stats) = coroutineScope {
                val metadataAsync = async { fetcher.fetchMetadataFor(events) }
                val statsAsync = async {
                    if (eventIds.isEmpty()) {
                        null
                    } else {
                        RelayEventStatsFetcher(querier = querier, coordinator = fetchCoordinator).fetch(
                            eventIds = eventIds,
                            userId = userId,
                        )
                    }
                }
                metadataAsync.await() to statsAsync.await()
            }

            // Pass two: only worth repeating when it actually adds something. A thread where every
            // author was already known resolves an empty list here and skips straight to stats.
            if (metadata.isNotEmpty()) {
                val fullResponse = events.all.toThreadFeedResponse(
                    metadata = metadata,
                    referencedEvents = events.referencedNotes.map { it.asReferencedPrimalEvent() },
                )
                mediaCacher?.cacheAvatarUrls(metadata = fullResponse.metadata, cdnResources = fullResponse.cdnResources)
                fullResponse.persistToDatabaseAsTransaction(userId = userId, database = database)
                fullResponse.persistNoteRepliesAndArticleCommentsToDatabase(noteId = noteId, database = database)
            }

            if (stats != null) {
                database.withTransaction {
                    database.eventStats().upsertAll(stats.eventStats)
                    if (stats.userStats.isNotEmpty()) {
                        database.eventUserStats().upsertAll(stats.userStats)
                    }
                }
            }
        }
    }

    override suspend fun fetchQuotes(userId: String, noteId: String): List<FeedPostDO> =
        withContext(dispatcherProvider.io()) {
            val querier = relayEventQuerier ?: return@withContext emptyList()
            val found = RelayQuotesFetcher(querier).fetch(noteId = noteId, limit = QUOTES_LIMIT)
            if (found.quotes.isEmpty()) return@withContext emptyList()

            found.quotes.toFeedResponse(
                metadata = found.metadata,
                referencedEvents = listOfNotNull(found.quotedNote).map { it.asReferencedPrimalEvent() },
            ).persistToDatabaseAsTransaction(userId = userId, database = database)

            // The counters under each quote (its own likes and replies), fetched the way a thread's are.
            val stats = RelayEventStatsFetcher(querier = querier, coordinator = fetchCoordinator)
                .fetch(eventIds = found.quotes.map { it.id }, userId = userId)
            database.withTransaction {
                database.eventStats().upsertAll(stats.eventStats)
                if (stats.userStats.isNotEmpty()) database.eventUserStats().upsertAll(stats.userStats)
            }

            database.feedPosts().findAllPostsByIds(found.quotes.map { it.id })
                .map { it.mapAsFeedPostDO() }
                .sortedByDescending { it.timestamp }
        }

    override suspend fun removeFeedSpec(userId: String, feedSpec: String) {
        withContext(dispatcherProvider.io()) {
            database.feedPostsRemoteKeys().deleteByDirective(ownerId = userId, directive = feedSpec)
            database.feedsConnections().deleteConnectionsByDirective(ownerId = userId, feedSpec = feedSpec)
            database.articleFeedsConnections().deleteConnectionsBySpec(ownerId = userId, spec = feedSpec)
        }
        invalidationTracker.invalidate(ownerId = userId, feedSpec = feedSpec)
    }

    override suspend fun onFollowListPublished(
        userId: String,
        followListEvent: NostrEvent,
        unfollowedIds: Set<String>,
    ) {
        withContext(dispatcherProvider.io()) {
            fetchCoordinator.rememberPublishedFollowList(pubkey = userId, event = followListEvent)
            if (unfollowedIds.isEmpty()) return@withContext
            val affectedSpecs = database.feedsConnections().findLatestFeedSpecs(ownerId = userId)
            unfollowedIds.toList().chunked(UNFOLLOW_CLEANUP_CHUNK).forEach { chunk ->
                database.feedsConnections().deleteLatestFeedRowsOfAuthors(ownerId = userId, authorIds = chunk)
            }
            affectedSpecs.forEach { spec -> invalidationTracker.invalidate(ownerId = userId, feedSpec = spec) }
        }
    }

    override suspend fun prefetchNetworkNotes(userId: String) {
        notesFeedFetcher?.prefetchNetworkNotes(userId)
    }

    override suspend fun retryAppendFeed(userId: String, feedSpec: String) {
        invalidationTracker.retryAppend(ownerId = userId, feedSpec = feedSpec)
    }

    override suspend fun replaceFeed(
        userId: String,
        feedSpec: String,
        snapshot: FeedPageSnapshot,
    ) = persistSnapshotWithStats(userId = userId, feedSpec = feedSpec, snapshot = snapshot, clearFeed = true)

    override suspend fun mergeNewestIntoFeed(
        userId: String,
        feedSpec: String,
        snapshot: FeedPageSnapshot,
    ) {
        // FeedProcessor invalidates the PagingSource for any rows it adds, so the merged notes
        // reach the list without a second invalidation here. Only chronological feeds poll for
        // new notes, and those sort by timestamp, so they land on top of the cached ones.
        persistSnapshotWithStats(userId = userId, feedSpec = feedSpec, snapshot = snapshot, clearFeed = false)
    }

    private suspend fun persistSnapshotWithStats(
        userId: String,
        feedSpec: String,
        snapshot: FeedPageSnapshot,
        clearFeed: Boolean,
    ) = withContext(dispatcherProvider.io()) {
        FeedProcessor(
            feedSpec = feedSpec,
            database = database,
            invalidationTracker = invalidationTracker,
        ).processAndPersistToDatabase(
            userId = userId,
            snapshot = snapshot,
            clearFeed = clearFeed,
        )

        relayEventQuerier?.let { querier ->
            val eventIds = (
                snapshot.notes + snapshot.articles + snapshot.reposts +
                    snapshot.genericReposts + snapshot.pictureNotes
                )
                .map { it.id }
                .distinct()
            if (eventIds.isNotEmpty()) {
                val stats = RelayEventStatsFetcher(querier = querier, coordinator = fetchCoordinator)
                    .fetch(eventIds = eventIds, userId = userId)
                database.withTransaction {
                    database.eventStats().upsertAll(stats.eventStats)
                    if (stats.userStats.isNotEmpty()) {
                        database.eventUserStats().upsertAll(stats.userStats)
                    }
                }
                invalidationTracker.invalidate(ownerId = userId, feedSpec = feedSpec)
            }
        }
        Unit
    }

    override fun streamNewNotes(userId: String, feedSpec: String): Flow<NostrEvent> {
        // The injected querier is the socket manager, which already implements the subscriber
        // port; nothing extra has to be wired to open a live REQ.
        val subscriber = relayEventQuerier as? RelayEventSubscriber
        val fetcher = notesFeedFetcher

        // A bookmarks feed only changes when its owner edits the list, never because somebody
        // published; the author scope resolveAuthors would fall back to is the follow list, whose
        // live notes do not belong in it.
        // The network feed is made of notes people the user does not follow wrote, so a live subscription on
        // the user's own follow list has nothing to say about it either.
        val hasNoLiveScope = feedSpec.isNotesBookmarkFeedSpec() || feedSpec.isNetworkNotesFeedSpec()
        if (subscriber == null || fetcher == null || hasNoLiveScope) return emptyFlow()

        return flow {
            val authors = fetcher.resolveAuthors(userId = userId, feedSpec = feedSpec)
            if (authors.isEmpty()) return@flow

            // `since` is now, so the subscription carries only what is published from here on;
            // history stays the paging path's job.
            val since = Clock.System.now().epochSeconds
            val chunks = authors.take(MAX_STREAMED_AUTHORS).chunked(STREAM_AUTHOR_CHUNK)
            val streams = chunks.map { chunk ->
                subscriber.subscribe(
                    RelayFilter(
                        kinds = listOf(
                            NostrEventKind.ShortTextNote.value,
                            NostrEventKind.ShortTextNoteRepost.value,
                            NostrEventKind.GenericRepost.value,
                            NostrEventKind.PictureNote.value,
                        ),
                        authors = chunk,
                        since = since,
                    ),
                )
            }
            emitAll(merge(*streams.toTypedArray()))
        }.flowOn(dispatcherProvider.io())
    }

    override suspend fun fetchFeedPageSnapshot(
        userId: String,
        feedSpec: String,
        kinds: List<Int>,
        notes: String?,
        until: Long?,
        since: Long?,
        order: String?,
        limit: Int,
    ): FeedPageSnapshot =
        withContext(dispatcherProvider.io()) {
            val querier = relayEventQuerier
            val response = if (
                querier != null &&
                feedSpec.isAdvancedSearchFeedSpec()
            ) {
                RelayAdvancedSearchFeedFetcher(
                    querier = querier,
                    coordinator = fetchCoordinator,
                    findLocalProfiles = database::findProfileCandidates,
                ).fetch(
                    userId = userId,
                    feedSpec = feedSpec,
                    fallbackKinds = kinds,
                    limit = limit,
                    until = until,
                    since = since,
                )
            } else if (querier != null && feedSpec.isRelayServableNotesFeedSpec()) {
                val fetcher = notesFeedFetcher
                    ?: RelayNotesFeedFetcher(querier = querier, coordinator = fetchCoordinator, cache = localEventCache)
                fetcher.fetch(
                    userId = userId,
                    feedSpec = feedSpec,
                    includeReplies = feedSpec.isUserNotesLwrFeedSpec(),
                    limit = limit,
                    until = until,
                    since = since,
                )
            } else {
                val body = MultiKindFeedBySpecRequestBody(
                    spec = feedSpec,
                    userPubKey = userId,
                    kinds = kinds,
                    notes = notes,
                    until = until,
                    since = since,
                    order = order,
                    limit = limit,
                )
                val cacheResponse = feedApi.getMultiKindFeedBySpec(body = body)
                mediaCacher?.cacheAvatarUrls(
                    metadata = cacheResponse.metadata,
                    cdnResources = cacheResponse.cdnResources,
                )
                cacheResponse
            }
            response.asFeedPageSnapshot()
        }

    override suspend fun findConversation(userId: String, noteId: String): List<FeedPostDO> {
        return observeConversation(userId = userId, noteId = noteId).firstOrNull() ?: emptyList()
    }

    override suspend fun findResolvedNostrUri(eventId: String, uri: String): EventUriNostrReference? =
        withContext(dispatcherProvider.io()) {
            database.eventUris().findEventNostrUrisByEventId(eventId = eventId)
                .firstOrNull { it.uri == uri }
                ?.takeIf { it.type != EventUriNostrType.Unsupported }
                ?.asDO()
        }

    override suspend fun findRecentReplies(authorId: String, limit: Int): List<AuthoredReply> =
        withContext(dispatcherProvider.io()) {
            database.posts().findRecentReplies(authorId = authorId, limit = limit).map {
                AuthoredReply(postId = it.postId, content = it.content, tags = it.tags, createdAt = it.createdAt)
            }
        }

    override fun observeConversation(userId: String, noteId: String): Flow<List<FeedPostDO>> {
        val publicPosts = database.threadConversations().observeNoteConversation(
            postId = noteId,
            userId = userId,
        )
        val privateReplies = database.privateThreadReplies().observeAllByOwnerId(ownerId = userId)
        return combine(publicPosts, privateReplies) { publicList, privateList ->
            val public = publicList.map { it.mapAsFeedPostDO() }
            val rootId = public.find { it.eventId == noteId }?.threadRootId() ?: noteId
            // Every private reply that belongs to this conversation, whether or not the note it
            // answers came back in this fetch. Requiring a reachable parent hid a reply whenever
            // its parent had not loaded yet, which on a cold thread is most of the time; the tree
            // builder already knows how to place a reply whose parent is missing.
            val matchingPrivate = privateList.filter { it.rootId.decrypted == rootId }
            val profiles = database.profiles()
                .findProfileData(matchingPrivate.map { it.senderId }.distinct())
                .associateBy { it.ownerId }
            val private = matchingPrivate.map { reply ->
                val profile = profiles[reply.senderId]
                FeedPostDO(
                    eventId = reply.eventId,
                    author = FeedPostAuthor(
                        authorId = reply.senderId,
                        handle = profile?.handle ?: reply.senderId.take(8),
                        displayName = profile?.displayName ?: profile?.handle ?: reply.senderId.take(8),
                        internetIdentifier = profile?.internetIdentifier,
                        avatarCdnImage = profile?.avatarCdnImage,
                        blossomServers = profile?.blossoms.orEmpty(),
                    ),
                    // The kind the rumor actually carries. Calling it a direct message made the
                    // note card fall through every kind-1 rendering path a reply goes through.
                    kind = NostrEventKind.ShortTextNote.value,
                    content = reply.content.decrypted,
                    // The rumor's own NIP-10 tags, rebuilt from the stored relationship. They are
                    // not decoration: the thread's topological sort reads tags, and a post with
                    // none was sorted ahead of the conversation root and rendered as its ancestor.
                    tags = reply.asThreadTags(),
                    timestamp = Instant.fromEpochSeconds(reply.createdAt),
                    rawNostrEvent = "",
                    threadRelation = ThreadRelation(
                        eventId = reply.eventId,
                        rootId = reply.rootId.decrypted,
                        parentId = reply.parentId.decrypted,
                    ),
                    isPrivate = true,
                )
            }
            (public + private).performTopologicalSortOrThis()
        }
    }

    @OptIn(ExperimentalPagingApi::class)
    private fun createPager(
        userId: String,
        feedSpec: String,
        kinds: List<Int> = FeedRepository.DEFAULT_FEED_KINDS,
        pagingSourceFactory: () -> PagingSource<Int, FeedPostPO>,
    ) = Pager(
        config = PagingConfig(
            pageSize = DEFAULT_PAGE_SIZE,
            // Fetch 50 notes initially, then request 20 more when the user is close to the
            // end of the currently loaded window.
            prefetchDistance = DEFAULT_PAGE_SIZE / 2,
            initialLoadSize = FeedRepository.INITIAL_PAGE_SIZE,
            // Placeholders make Paging3 anchor a post-invalidation reload by index.
            // NoteFeedRemoteMediator.refreshRelayEventStats() invalidates once its relay stats
            // query lands for REFRESH (see its comment) — by then the user may already have
            // scrolled past where that index now points, which reads as the feed jumping.
            // LazyColumn already keys items by postId/repostId (NoteFeedLazyColumn.kt), so keeping
            // placeholders off lets it re-anchor by key across a reload instead.
            enablePlaceholders = false,
        ),
        remoteMediator = NoteFeedRemoteMediator(
            fetchCoordinator = fetchCoordinator,
            dispatcherProvider = dispatcherProvider,
            feedSpec = feedSpec,
            userId = userId,
            feedApi = feedApi,
            database = database,
            invalidationTracker = invalidationTracker,
            mediaCacher = mediaCacher,
            kinds = kinds,
            relayEventQuerier = relayEventQuerier,
            localEventCache = localEventCache,
        ),
        pagingSourceFactory = {
            invalidationTracker.track(
                ownerId = userId,
                feedSpec = feedSpec,
                pagingSource = pagingSourceFactory(),
            )
        },
    )

    private fun feedQueryBuilder(
        userId: String,
        feedSpec: String,
        allowMutedThreads: Boolean,
        wotFilterActive: Boolean = false,
    ): FeedQueryBuilder =
        when {
            // The following feed (plus reposts) hides non-WoT authors outright when the filter is
            // on — its whole content is people the user already chose to follow, so a stranger
            // showing up there is more likely spam than discovery.
            feedSpec.supportsNoteReposts() -> ChronologicalFeedWithRepostsQueryBuilder(
                feedSpec = feedSpec,
                userPubkey = userId,
                allowMutedThreads = allowMutedThreads,
                wotFilterActive = wotFilterActive,
            )

            // A profile's media grid is listed with the same builder, for a different reason: the
            // explore builder below inner-joins event stats, and a page fetched by scrolling has none
            // yet (stats are fetched for a refresh and for notes that come into view, and a grid has
            // no viewport trigger), so those rows would be stored and then never selected. A profile
            // is looked at on purpose, so web-of-trust filtering does not apply either.
            feedSpec.isProfileAuthoredMediaFeedSpec() -> ChronologicalFeedWithRepostsQueryBuilder(
                feedSpec = feedSpec,
                userPubkey = userId,
                allowMutedThreads = allowMutedThreads,
            )

            // Explore/hashtag/trending feeds exist to surface strangers, so WoT never applies here
            // — no filter (like above) and no boost either, since a boost would put a stale WoT
            // post above a fresh one and desync the remote mediator's append cursor.
            // The network feed is listed with this one too, on purpose: it is ordered by interactions, the order
            // its rows were stored in (position), and its first page stores the counters of every note it lists,
            // which is what the inner join on event stats needs to select them.
            else -> ExploreFeedQueryBuilder(
                feedSpec = feedSpec,
                userPubkey = userId,
                allowMutedThreads = allowMutedThreads,
            )
        }

    private companion object {
        /** More quotes than this is a list nobody scrolls, and a query some relays would refuse. */
        const val QUOTES_LIMIT = 100

        /** One REQ per chunk; a handful is well within the pool's subscription budget. */
        const val STREAM_AUTHOR_CHUNK = 250

        /** Past this the filter gets unwieldy; the periodic refresh still covers the rest. */
        const val MAX_STREAMED_AUTHORS = 1_000

        /** Authors per DELETE when cleaning up after an unfollow; far under SQLite's variable limit. */
        const val UNFOLLOW_CLEANUP_CHUNK = 200
    }
}

/**
 * The NIP-10 tags the gift-wrapped rumor carried, rebuilt from the decrypted relationship.
 *
 * These never reach a relay — the reply exists only inside NIP-59 envelopes — but everything in
 * the thread pipeline that reads a reply's position reads tags, so a private reply without them
 * is a post the conversation cannot place.
 */
private fun PrivateThreadReplyData.asThreadTags(): List<JsonArray> {
    val rootId = this.rootId.decrypted
    val parentId = this.parentId.decrypted
    val tags = mutableListOf(threadTag(eventId = rootId, marker = "root"))
    if (parentId != rootId) tags += threadTag(eventId = parentId, marker = "reply")
    tags += buildJsonArray {
        add(JsonPrimitive("p"))
        add(JsonPrimitive(recipientId))
    }
    return tags
}

private fun threadTag(eventId: String, marker: String): JsonArray =
    buildJsonArray {
        add(JsonPrimitive("e"))
        add(JsonPrimitive(eventId))
        add(JsonPrimitive(""))
        add(JsonPrimitive(marker))
    }

private fun EventUriNostr.asDO() =
    EventUriNostrReference(
        eventId = eventId,
        uri = uri,
        type = type,
        position = position,
        referencedEventAlt = referencedEventAlt,
        referencedHighlight = referencedHighlight,
        referencedNote = referencedNote,
        referencedArticle = referencedArticle,
        referencedUser = referencedUser,
        referencedZap = referencedZap,
    )
