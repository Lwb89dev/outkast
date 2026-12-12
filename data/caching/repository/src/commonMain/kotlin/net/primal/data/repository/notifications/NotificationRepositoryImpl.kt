package net.primal.data.repository.notifications

import androidx.paging.ExperimentalPagingApi
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.map
import io.github.aakira.napier.Napier
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.primal.core.caching.MediaCacher
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.runCatching
import net.primal.data.local.dao.notifications.Notification as NotificationPO
import net.primal.data.local.db.CachingDatabase
import net.primal.data.remote.api.notifications.NotificationsApi
import net.primal.data.repository.cache.LocalEventCache
import net.primal.data.repository.feed.toFeedResponse
import net.primal.data.repository.fetch.SessionSyncRelayGate
import net.primal.data.repository.mappers.local.asNotificationDO
import net.primal.data.repository.notifications.paging.NotificationsRemoteMediator
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.cryptography.hasValidIdAndSignature
import net.primal.domain.nostr.pubkeyTagValues
import net.primal.domain.nostr.relay.RelayEventQuerier
import net.primal.domain.notifications.Notification as NotificationDO
import net.primal.domain.notifications.NotificationGroup
import net.primal.domain.notifications.NotificationRepository

@OptIn(ExperimentalPagingApi::class)
internal class NotificationRepositoryImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val database: CachingDatabase,
    private val notificationsApi: NotificationsApi,
    private val mediaCacher: MediaCacher? = null,
    private val relayEventQuerier: RelayEventQuerier? = null,
    /** Shared with every other repository, so the dedupe spans the app and not one object. */
    private val localEventCache: LocalEventCache,
    private val sessionSyncRelayGate: SessionSyncRelayGate = SessionSyncRelayGate(),
) : NotificationRepository {

    /** Session-scoped, so the session-start sync does not re-request what a page just fetched. */

    override fun observeUnseenNotifications(
        ownerId: String,
        group: NotificationGroup,
        showFollows: Boolean,
    ): Flow<List<NotificationDO>> =
        database.notifications()
            .unseenByGroup(ownerId = ownerId, groupKey = group.name, showFollows = showFollows)
            .map { it.map { it.asNotificationDO() } }

    override suspend fun markAllNotificationsAsSeen(authorization: NostrEvent) {
        withContext(dispatcherProvider.io()) {
            val seenAt = Clock.System.now()
            val userId = authorization.pubKey
            database.notifications().markAllUnseenNotificationsAsSeen(
                ownerId = userId,
                seenAt = seenAt.epochSeconds,
            )
        }
    }

    override suspend fun markAllNotificationsAsSeenLocally(userId: String) {
        withContext(dispatcherProvider.io()) {
            database.notifications().markAllUnseenNotificationsAsSeen(
                ownerId = userId,
                seenAt = Clock.System.now().epochSeconds,
            )
        }
    }

    /**
     * Only ever called from [net.primal.android.core.updater.SessionSyncCoordinator] at session
     * start, so the querier is always throttled here — unlike [constructRemoteMediator]'s
     * interactive paging, which keeps the plain, full-priority [relayEventQuerier] because a user
     * actively scrolling the notifications tab must not be slowed down by this gate.
     */
    override suspend fun syncNotifications(userId: String, backfillPages: Int) =
        withContext(dispatcherProvider.io()) {
            val querier = relayEventQuerier?.let { sessionSyncRelayGate.wrap(it) } ?: return@withContext
            val fetcher = RelayNotificationsFetcher(querier, localEventCache)

            // Only the ALL group is walked. Every other tab is a filter over the same events, so
            // fetching per group would ask the relays for the same page several times over.
            var until: Long? = null
            repeat(backfillPages + 1) { page ->
                val result = runCatching {
                    fetcher.fetch(
                        userId = userId,
                        group = NotificationGroup.ALL,
                        limit = SYNC_PAGE_SIZE,
                        until = until,
                    )
                }.getOrNull() ?: return@withContext

                if (result.notifications.isEmpty()) return@withContext
                result.persist(userId = userId, group = NotificationGroup.ALL, database = database)

                // Older than the oldest row of this page, so the next request cannot return it
                // again and stall the walk.
                val oldest = result.notifications.minOf { it.createdAt }
                if (result.relayEventCount < SYNC_PAGE_SIZE) return@withContext
                until = oldest - 1
                Napier.d("Notification backfill page ${page + 1}: ${result.notifications.size} rows")
            }
        }

    override suspend fun receiveNotificationEvent(userId: String, event: NostrEvent) =
        withContext(dispatcherProvider.io()) {
            if (userId !in event.tags.pubkeyTagValues() || !event.hasValidIdAndSignature()) return@withContext
            val querier = relayEventQuerier ?: return@withContext
            val fetcher = RelayNotificationsFetcher(querier, localEventCache)
            val resolved = fetcher.resolveEvents(userId, NotificationGroup.ALL, 1, listOf(event))
            // Store before metadata enrichment: an unavailable profile relay must not delay alerts.
            RelayNotificationsResult(
                notifications = resolved.notifications,
                feedResponse = resolved.contentEvents.toFeedResponse(emptyList()),
            ).persist(userId, NotificationGroup.ALL, database)
            val metadata = fetcher.fetchMetadataFor(resolved)
            RelayNotificationsResult(
                notifications = resolved.notifications,
                feedResponse = (resolved.contentEvents + metadata).toFeedResponse(metadata),
            ).persist(userId, NotificationGroup.ALL, database)
        }

    override fun observeSeenNotifications(
        userId: String,
        group: NotificationGroup,
        showFollows: Boolean,
        utcOffsetSeconds: Long,
    ): Flow<PagingData<NotificationDO>> {
        return createPager(userId = userId, group = group) {
            database.notifications().seenByGroupPaged(
                ownerId = userId,
                groupKey = group.name,
                showFollows = showFollows,
                utcOffsetSeconds = utcOffsetSeconds,
            )
        }.flow.map { it.map { it.asNotificationDO() } }
            .flowOn(dispatcherProvider.io())
    }

    private fun constructRemoteMediator(userId: String, group: NotificationGroup) =
        NotificationsRemoteMediator(
            localEventCache = localEventCache,
            userId = userId,
            group = group,
            dispatcherProvider = dispatcherProvider,
            notificationsApi = notificationsApi,
            database = database,
            mediaCacher = mediaCacher,
            relayEventQuerier = relayEventQuerier,
        )

    private fun createPager(
        userId: String,
        group: NotificationGroup,
        pagingSourceFactory: () -> PagingSource<Int, NotificationPO>,
    ) = Pager(
        config = PagingConfig(
            pageSize = 50,
            prefetchDistance = 100,
            initialLoadSize = 200,
            enablePlaceholders = true,
        ),
        remoteMediator = constructRemoteMediator(userId = userId, group = group),
        pagingSourceFactory = pagingSourceFactory,
    )

    private companion object {
        /** Matches the paging mediator's page, so a sync and a scroll ask for the same shape. */
        const val SYNC_PAGE_SIZE = 200
    }
}
