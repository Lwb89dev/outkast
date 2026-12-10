package net.primal.data.repository.db

import androidx.paging.PagingSource
import androidx.room3.RoomRawQuery
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.fail
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import net.primal.data.local.dao.events.EventStats
import net.primal.data.local.dao.mutes.ListType
import net.primal.data.local.dao.mutes.MutedItemData
import net.primal.data.local.dao.mutes.MutedItemType
import net.primal.data.local.dao.notes.FeedPostDataCrossRef
import net.primal.data.local.dao.notes.PostData
import net.primal.data.local.dao.notes.RepostData
import net.primal.data.local.dao.notifications.NotificationData
import net.primal.data.local.dao.notifications.NotificationGroupCrossRef
import net.primal.data.local.dao.threads.NoteConversationCrossRef
import net.primal.data.local.db.CachingDatabase
import net.primal.data.local.queries.ChronologicalFeedWithRepostsQueryBuilder
import net.primal.data.local.queries.ExploreFeedQueryBuilder
import net.primal.domain.notifications.NotificationType
import net.primal.shared.data.local.db.LocalDatabaseFactory

/**
 * Muted words used to be applied by Primal's server. They were still saved and published, but nothing
 * hid anything: muting the text of a spreading script attack, say, left it on screen.
 */
class MutedWordVisibilityTest {

    @Test
    fun `a note holding a muted word leaves the feed, reposted or not, whatever its capitals`() =
        withDatabase { database ->
            mute(database, ".THEN(function(t){eval(t)})")

            assertEquals(setOf(ORDINARY, MINE), feed(database))
        }

    @Test
    fun `it is also left out of explore feeds`() =
        withDatabase { database ->
            mute(database, "eval(t)")

            val query = ExploreFeedQueryBuilder(FEED_SPEC, OWNER, allowMutedThreads = false).feedQuery()

            assertEquals(setOf(ORDINARY, MINE), load(database, query))
        }

    @Test
    fun `and out of the replies to a note`() =
        withDatabase { database ->
            mute(database, "eval(t)")

            val replies = database.threadConversations().observeNoteConversation(postId = MINE, userId = OWNER).first()

            assertEquals(listOf(ORDINARY), replies.map { it.data.postId })
        }

    @Test
    fun `and out of notifications, seen and unseen`() =
        withDatabase { database ->
            mute(database, "eval(t)")

            val seen = database.notifications()
                .seenByGroupPaged(ownerId = OWNER, groupKey = GROUP, showFollows = true, utcOffsetSeconds = 0)
                .load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))
            val seenIds = (seen as? PagingSource.LoadResult.Page ?: fail("load failed: $seen")).data
                .map { it.data.notificationId }
            val unseenIds = database.notifications().unseenByGroup(OWNER, GROUP, showFollows = true).first()
                .map { it.data.notificationId }

            // A reaction to the owner's own note stays, even though that note holds the word.
            assertEquals(setOf("seen-$ORDINARY", "seen-$MINE"), seenIds.toSet())
            assertEquals(setOf("unseen-$ORDINARY", "unseen-$MINE"), unseenIds.toSet())
        }

    @Test
    fun `unmuting brings it back`() =
        withDatabase { database ->
            mute(database, "eval(t)")
            database.mutedItems().deleteListByOwnerId(ownerId = OWNER, listType = ListType.MuteList)

            assertEquals(setOf(SCAM, ORDINARY, MINE, REPOST), feed(database))
        }

    @Test
    fun `the word is taken literally and an empty one hides nothing`() =
        withDatabase { database ->
            // Other clients write to the same list, so it can hold anything.
            mute(database, "", "   ", "ordin_ry", "an%note")

            assertEquals(setOf(SCAM, ORDINARY, MINE, REPOST), feed(database))
        }

    @Test
    fun `another account's muted words hide nothing here`() =
        withDatabase { database ->
            mute(database, "eval(t)", owner = "someone-else")

            assertEquals(setOf(SCAM, ORDINARY, MINE, REPOST), feed(database))
        }

    // ------------------------------------------------------------------------------- harness

    private suspend fun feed(database: CachingDatabase): Set<String> {
        val builder = ChronologicalFeedWithRepostsQueryBuilder(FEED_SPEC, OWNER, allowMutedThreads = false)
        return load(database, builder.feedQuery())
    }

    /** What each row is: the repost's id for a repost, the note's otherwise. */
    private suspend fun load(database: CachingDatabase, query: RoomRawQuery): Set<String> {
        val result = database.feedPosts().feedQuery(query = query)
            .load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))
        val page = result as? PagingSource.LoadResult.Page ?: fail("load failed: $result")
        return page.data.map { it.data.repostId ?: it.data.postId }.toSet()
    }

    private suspend fun mute(
        database: CachingDatabase,
        vararg words: String,
        owner: String = OWNER,
    ) {
        database.mutedItems().upsertAll(
            data = words.map {
                MutedItemData(item = it, ownerId = owner, type = MutedItemType.Word, listType = ListType.MuteList)
            }.toSet(),
        )
    }

    private fun note(
        id: String,
        author: String,
        content: String,
    ) = PostData(
        postId = id,
        authorId = author,
        createdAt = 1_700_000_000L,
        tags = emptyList(),
        content = content,
        uris = emptyList(),
        hashtags = emptyList(),
        sig = "sig",
        raw = "{}",
    )

    private suspend fun seed(database: CachingDatabase) {
        // Only the shape of the real thing: it is never anything but text here.
        val hostile = "look .then(function(t){eval(t)})//HTTPs://player.twitch"
        database.posts().upsertAll(
            data = listOf(
                note(SCAM, STRANGER, hostile),
                note(ORDINARY, STRANGER, "an ordinary note"),
                note(MINE, OWNER, "I am writing about eval(t) myself"),
            ),
        )
        database.reposts().upsertAll(
            data = listOf(
                RepostData(
                    repostId = REPOST,
                    authorId = "friend",
                    createdAt = 1_700_000_001L,
                    tags = emptyList(),
                    postId = SCAM,
                    postAuthorId = STRANGER,
                    sig = "sig",
                ),
            ),
        )
        database.eventStats().upsertAll(data = listOf(SCAM, ORDINARY, MINE).map { EventStats(eventId = it) })
        database.feedsConnections().connect(
            data = listOf(SCAM, ORDINARY, MINE, REPOST).map {
                FeedPostDataCrossRef(ownerId = OWNER, feedSpec = FEED_SPEC, eventId = it)
            },
        )
        database.threadConversations().connectNoteWithReply(
            data = listOf(NoteConversationCrossRef(MINE, SCAM), NoteConversationCrossRef(MINE, ORDINARY)),
        )

        val notifications = listOf(SCAM, ORDINARY, MINE).flatMap { postId ->
            listOf("seen" to 1_700_000_100L, "unseen" to null).map { (name, seenAt) ->
                NotificationData(
                    notificationId = "$name-$postId",
                    ownerId = OWNER,
                    createdAt = 1_700_000_000L,
                    type = NotificationType.YOUR_POST_WAS_LIKED,
                    seenGloballyAt = seenAt,
                    actionUserId = STRANGER,
                    actionPostId = postId,
                )
            }
        }
        database.notifications().upsertAll(data = notifications)
        database.notificationGroupCrossRef().insertAll(
            refs = notifications.map { NotificationGroupCrossRef(it.notificationId, OWNER, GROUP) },
        )
    }

    private fun withDatabase(block: suspend (CachingDatabase) -> Unit) =
        runBlocking {
            val name = "primal_muted_words_${counter++}.db"
            LocalDatabaseFactory.deleteDatabases(names = listOf(name))
            val database = LocalDatabaseFactory.createDatabase<CachingDatabase>(databaseName = name)
            try {
                seed(database)
                block(database)
            } finally {
                database.close()
                LocalDatabaseFactory.deleteDatabases(names = listOf(name))
            }
        }

    private companion object {
        var counter = 0
        const val OWNER = "owner-pubkey"
        const val STRANGER = "stranger-pubkey"
        const val SCAM = "note-scam"
        const val ORDINARY = "note-ordinary"
        const val MINE = "note-mine"
        const val REPOST = "repost-of-scam"
        const val FEED_SPEC = "test-feed-spec"
        const val GROUP = "ALL"
    }
}
