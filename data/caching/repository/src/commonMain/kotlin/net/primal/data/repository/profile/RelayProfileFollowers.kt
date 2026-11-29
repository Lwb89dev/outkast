package net.primal.data.repository.profile

import kotlin.time.Clock
import kotlinx.serialization.json.JsonPrimitive
import net.primal.data.local.dao.profiles.ProfileFollower
import net.primal.data.local.dao.profiles.ProfileFollowersSync
import net.primal.data.local.db.CachingDatabase
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.relay.RelayEventQuerier
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.nostr.utils.isValidHex
import net.primal.shared.data.local.db.withTransaction

internal class RelayProfileFollowers(
    private val database: CachingDatabase,
    private val querier: RelayEventQuerier,
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) {
    private val dao = database.profileFollowers()
    private val followListKind = NostrEventKind.FollowList.value

    suspend fun refresh(profileId: String) {
        val now = nowSeconds()
        val discoveredThrough = dao.findSync(profileId)?.discoveredThrough
        if (discoveredThrough == null) {
            val page = discover(profileId, until = now)
            applyChanges(profileId, page.events) { sync ->
                if (page.canAdvance && sync.discoveredThrough == null) {
                    sync.copy(discoveredThrough = now, backfillUntil = page.nextUntil)
                } else {
                    sync
                }
            }
        } else if (now > discoveredThrough) {
            refreshRecentFollowers(profileId, now, since = withOverlap(discoveredThrough))
        }

        backfillFollowers(profileId)
        checkKnownFollowers(profileId, now)
    }

    private suspend fun refreshRecentFollowers(profileId: String, now: Long, since: Long) {
        var until = now
        while (until >= since) {
            val page = discover(profileId, until, since)
            val next = page.nextUntil?.takeIf { it >= since }
            applyChanges(profileId, page.events) { sync ->
                if (page.canAdvance && next == null && now > (sync.discoveredThrough ?: 0)) {
                    sync.copy(discoveredThrough = now)
                } else {
                    sync
                }
            }
            until = next ?: return
        }
    }

    private suspend fun backfillFollowers(profileId: String) {
        var until = dao.findSync(profileId)?.backfillUntil
        while (until != null) {
            val page = discover(profileId, until)
            applyChanges(profileId, page.events) { sync ->
                if (page.canAdvance && sync.backfillUntil == until) sync.copy(backfillUntil = page.nextUntil) else sync
            }
            until = page.nextUntil
        }
    }

    private suspend fun discover(profileId: String, until: Long, since: Long? = null): DiscoveryPage {
        val outcome = querier.queryWithOutcome(
            RelayFilter(
                kinds = listOf(followListKind),
                pubkeyTags = listOf(profileId),
                limit = PAGE_SIZE,
                since = since,
                until = until,
            ),
        )
        val events = outcome.events.filter { event ->
            event.isFollowListFor(profileId) && event.follows(profileId) && event.createdAt in (since ?: 0)..until
        }
        val isFull = events.size >= PAGE_SIZE
        val oldest = events.minOfOrNull { it.createdAt }
        val nextUntil = when {
            oldest == null -> null
            // `until` is inclusive. Revisit the boundary second of a full page once.
            isFull -> minOf(oldest, until - 1)
            // A relay may impose its own limit, so a short page can still have older results.
            outcome.reachedEose -> oldest - 1
            else -> null
        }
        return DiscoveryPage(events, nextUntil?.takeIf { it >= 0 }, canAdvance = isFull || outcome.reachedEose)
    }

    private suspend fun checkKnownFollowers(profileId: String, now: Long) {
        while (true) {
            val batch = dao.findFollowersToCheck(profileId, before = now, limit = AUTHOR_BATCH_SIZE)
            if (batch.isEmpty()) return

            val authors = batch.map { it.authorId }
            val authorSet = authors.toHashSet()
            // A replacement without the profile's p tag is the evidence for an unfollow.
            val since = batch.minOf { follower ->
                if (follower.checkedAt == 0L) follower.eventCreatedAt else withOverlap(follower.checkedAt)
            }
            val outcome = querier.queryWithOutcome(
                RelayFilter(
                    kinds = listOf(followListKind),
                    authors = authors,
                    limit = PAGE_SIZE,
                    since = since,
                    until = now,
                ),
            )
            val events = outcome.events.filter { event ->
                event.isFollowListFor(profileId) && event.pubKey in authorSet && event.createdAt in since..now
            }
            val completed = outcome.reachedEose && outcome.events.size < PAGE_SIZE
            applyChanges(profileId, events, checkedAuthors = authors.takeIf { completed }.orEmpty(), checkedAt = now)
            if (!completed) return
        }
    }

    private suspend fun applyChanges(
        profileId: String,
        events: List<NostrEvent>,
        checkedAuthors: List<String> = emptyList(),
        checkedAt: Long = 0,
        checkpoint: (ProfileFollowersSync) -> ProfileFollowersSync = { it },
    ) {
        val latest = mutableMapOf<String, NostrEvent>()
        events.forEach { event ->
            val previous = latest[event.pubKey]
            if (previous == null || event.isNewerThan(previous.createdAt, previous.id)) latest[event.pubKey] = event
        }

        database.withTransaction {
            val sync = dao.findSync(profileId) ?: ProfileFollowersSync(profileId)
            var countChange = 0
            val changes = latest.keys.chunked(PAGE_SIZE).flatMap { authors ->
                val previousByAuthor = dao.findFollowers(profileId, authors).associateBy { it.authorId }
                authors.mapNotNull { author ->
                    val event = latest.getValue(author)
                    val previous = previousByAuthor[author]
                    if (previous != null && !event.isNewerThan(previous.eventCreatedAt, previous.eventId)) {
                        return@mapNotNull null
                    }

                    val follows = event.follows(profileId)
                    if (follows != (previous?.isFollowing == true)) countChange += if (follows) 1 else -1
                    // Keep the unfollow's version so an older list from another relay cannot resurrect it.
                    ProfileFollower(
                        profileId = profileId,
                        authorId = author,
                        eventId = event.id,
                        eventCreatedAt = event.createdAt,
                        isFollowing = follows,
                        checkedAt = minOf(previous?.checkedAt ?: 0, event.createdAt),
                    )
                }
            }
            if (changes.isNotEmpty()) dao.upsertFollowers(changes)
            if (checkedAuthors.isNotEmpty()) dao.markChecked(profileId, checkedAuthors, checkedAt)
            val updatedSync = checkpoint(sync.copy(count = sync.count + countChange))
            if (updatedSync != sync) dao.upsertSync(updatedSync)
        }
    }

    private fun NostrEvent.isNewerThan(timestamp: Long, eventId: String): Boolean =
        createdAt > timestamp || createdAt == timestamp && id < eventId

    private fun NostrEvent.isFollowListFor(profileId: String): Boolean =
        kind == followListKind && pubKey != profileId && pubKey.isValidHex()

    private fun NostrEvent.follows(profileId: String): Boolean = tags.any { tag ->
        (tag.getOrNull(0) as? JsonPrimitive)?.content == "p" &&
            (tag.getOrNull(1) as? JsonPrimitive)?.content == profileId
    }

    private data class DiscoveryPage(val events: List<NostrEvent>, val nextUntil: Long?, val canAdvance: Boolean)

    private companion object {
        const val PAGE_SIZE = 200
        const val AUTHOR_BATCH_SIZE = 100
        const val OVERLAP_SECONDS = 300L

        fun withOverlap(timestamp: Long): Long = (timestamp - OVERLAP_SECONDS).coerceAtLeast(0)
    }
}
