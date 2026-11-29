package net.primal.data.repository.profile

import io.mockk.every
import io.mockk.mockk
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.data.local.dao.profiles.ProfileStats
import net.primal.data.local.db.CachingDatabase
import net.primal.data.repository.fetch.FetchCoordinator
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.asPubkeyTag
import net.primal.domain.nostr.relay.RelayEventQuerier
import net.primal.domain.nostr.relay.RelayFilter
import net.primal.domain.nostr.relay.RelayQueryOutcome
import net.primal.shared.data.local.db.LocalDatabaseFactory

class RelayProfileFollowersTest {

    @Test
    fun `the profile observes the relay count alongside its other cached stats`() = withDatabase { database ->
        database.profileStats().upsert(ProfileStats(profileId = PROFILE, followers = 99, notesCount = 42))
        val relay = RecordingRelay(listOf(followList(1, 1_000)))
        val dispatcher = mockk<DispatcherProvider> { every { io() } returns Dispatchers.IO }
        val repository = ProfileRepositoryImpl(
            dispatcherProvider = dispatcher,
            database = database,
            primalPublisher = mockk(),
            relayEventQuerier = relay,
            fetchCoordinator = FetchCoordinator(dispatcherProvider = dispatcher),
        )

        assertNull(repository.observeProfileStats(PROFILE).first()?.followers)
        repository.fetchAndCacheProfileStats(PROFILE)

        val stats = assertNotNull(repository.observeProfileStats(PROFILE).first())
        assertEquals(1, stats.followers)
        assertEquals(42, stats.notesCount)
    }

    @Test
    fun `the next visit applies follows and unfollows and rejects stale replays`() = withDatabase { database ->
        val original = followList(1, 1_000)
        val relay = RecordingRelay(listOf(original, original, followList(2, 2_000)))
        val dao = database.profileFollowers()
        RelayProfileFollowers(database, relay) { 10_000 }.refresh(PROFILE)
        assertEquals(2, dao.observeCount(PROFILE).first())

        relay.events += listOf(
            followList(1, 10_001),
            followList(1, 10_001, follows = false),
            followList(3, 10_002),
            followList(4, 10_003),
        )
        relay.filters.clear()
        RelayProfileFollowers(database, relay) { 10_500 }.refresh(PROFILE)

        assertEquals(3, dao.observeCount(PROFILE).first())
        assertEquals(false, dao.findFollowers(PROFILE, listOf(key(1))).single().isFollowing)
        assertTrue(relay.filters.all { it.since != null })
        assertTrue(relay.filters.any { it.authors?.contains(key(1)) == true && it.pubkeyTags == null })

        relay.events = listOf(followList(1, 10_001), followList(2, 2_000))
        RelayProfileFollowers(database, relay) { 10_600 }.refresh(PROFILE)
        assertEquals(3, dao.observeCount(PROFILE).first())
    }

    @Test
    fun `a timeout preserves the checkpoint and a confirmed empty result can be cached`() = withDatabase { database ->
        val relay = RecordingRelay(emptyList()).apply { available = { false } }
        val dao = database.profileFollowers()
        RelayProfileFollowers(database, relay) { 10_000 }.refresh(PROFILE)
        assertNull(dao.observeCount(PROFILE).first())

        relay.available = { true }
        RelayProfileFollowers(database, relay) { 10_500 }.refresh(PROFILE)
        assertEquals(0, dao.observeCount(PROFILE).first())
        assertEquals(10_500L, dao.findSync(PROFILE)?.discoveredThrough)

        relay.available = { false }
        RelayProfileFollowers(database, relay) { 11_000 }.refresh(PROFILE)
        assertEquals(0, dao.observeCount(PROFILE).first())
        assertEquals(10_500L, dao.findSync(PROFILE)?.discoveredThrough)
    }

    @Test
    fun `a saturated initial query resumes its history after an interruption`() = withDatabase { database ->
        val relay = RecordingRelay((1..205).map { followList(it, it.toLong()) })
        relay.available = { filter -> filter.pubkeyTags == null || filter.until == 10_000L }
        val dao = database.profileFollowers()
        RelayProfileFollowers(database, relay) { 10_000 }.refresh(PROFILE)
        assertEquals(200, dao.observeCount(PROFILE).first())
        val resumeAt = assertNotNull(dao.findSync(PROFILE)?.backfillUntil)

        relay.available = { true }
        relay.filters.clear()
        RelayProfileFollowers(database, relay) { 10_500 }.refresh(PROFILE)

        assertEquals(205, dao.observeCount(PROFILE).first())
        assertNull(dao.findSync(PROFILE)?.backfillUntil)
        assertEquals(resumeAt, relay.filters.first { it.pubkeyTags != null && it.since == null }.until)
    }

    private fun withDatabase(block: suspend (CachingDatabase) -> Unit) = runBlocking {
        val name = "profile_followers_${UUID.randomUUID()}.db"
        val database = LocalDatabaseFactory.createDatabase<CachingDatabase>(databaseName = name)
        try {
            block(database)
        } finally {
            database.close()
            LocalDatabaseFactory.deleteDatabases(names = listOf(name))
        }
    }

    private class RecordingRelay(var events: List<NostrEvent>) : RelayEventQuerier {
        val filters = mutableListOf<RelayFilter>()
        var available: (RelayFilter) -> Boolean = { true }

        override suspend fun query(filter: RelayFilter): List<NostrEvent> = queryWithOutcome(filter).events

        override suspend fun queryWithOutcome(filter: RelayFilter): RelayQueryOutcome {
            filters += filter
            if (!available(filter)) return RelayQueryOutcome(emptyList(), answered = false)

            val matches = events.filter { event ->
                event.createdAt in (filter.since ?: 0)..(filter.until ?: Long.MAX_VALUE) &&
                    (filter.authors == null || event.pubKey in filter.authors.orEmpty()) &&
                    (filter.pubkeyTags == null || PROFILE.asPubkeyTag() in event.tags)
            }.sortedByDescending { it.createdAt }.take(filter.limit ?: Int.MAX_VALUE)
            return RelayQueryOutcome(matches, answered = true)
        }
    }

    private companion object {
        val PROFILE = "f".repeat(64)

        fun key(n: Int) = n.toString(16).padStart(64, '0')

        fun followList(author: Int, createdAt: Long, follows: Boolean = true) = NostrEvent(
            id = "$author-$createdAt-$follows",
            pubKey = key(author),
            createdAt = createdAt,
            kind = NostrEventKind.FollowList.value,
            tags = if (follows) listOf(PROFILE.asPubkeyTag()) else emptyList(),
            content = "",
            sig = "sig",
        )
    }
}
