package net.primal.data.local.db

import androidx.room3.AutoMigration
import androidx.room3.ColumnTypeConverters
import androidx.room3.ConstructedBy
import androidx.room3.Database
import androidx.room3.DeleteTable
import androidx.room3.RoomDatabase
import androidx.room3.RoomDatabaseConstructor
import androidx.room3.migration.AutoMigrationSpec
import net.primal.data.local.dao.bookmarks.PublicBookmark
import net.primal.data.local.dao.bookmarks.PublicBookmarkDao
import net.primal.data.local.dao.events.EventRelayHints
import net.primal.data.local.dao.events.EventRelayHintsDao
import net.primal.data.local.dao.events.EventStats
import net.primal.data.local.dao.events.EventStatsDao
import net.primal.data.local.dao.events.EventUri
import net.primal.data.local.dao.events.EventUriDao
import net.primal.data.local.dao.events.EventUriNostr
import net.primal.data.local.dao.events.EventUserStats
import net.primal.data.local.dao.events.EventUserStatsDao
import net.primal.data.local.dao.events.EventZap
import net.primal.data.local.dao.events.EventZapDao
import net.primal.data.local.dao.explore.ExplorePopularUserCrossRef
import net.primal.data.local.dao.explore.ExplorePopularUserDao
import net.primal.data.local.dao.explore.FollowPackDao
import net.primal.data.local.dao.explore.FollowPackData
import net.primal.data.local.dao.explore.FollowPackListCrossRef
import net.primal.data.local.dao.explore.FollowPackListCrossRefDao
import net.primal.data.local.dao.explore.FollowPackProfileCrossRef
import net.primal.data.local.dao.explore.FollowPackRemoteKey
import net.primal.data.local.dao.explore.FollowPackRemoteKeyDao
import net.primal.data.local.dao.explore.TrendingTopic
import net.primal.data.local.dao.explore.TrendingTopicDao
import net.primal.data.local.dao.feeds.DvmFeedDao
import net.primal.data.local.dao.feeds.DvmFeedData
import net.primal.data.local.dao.feeds.DvmFeedFeaturedUserCrossRef
import net.primal.data.local.dao.feeds.Feed
import net.primal.data.local.dao.feeds.FeedDao
import net.primal.data.local.dao.feeds.RecommendedDvmFeedCrossRef
import net.primal.data.local.dao.messages.DirectMessageDao
import net.primal.data.local.dao.messages.DirectMessageData
import net.primal.data.local.dao.messages.MessageConversationDao
import net.primal.data.local.dao.messages.MessageConversationData
import net.primal.data.local.dao.messages.PrivateThreadReplyDao
import net.primal.data.local.dao.messages.PrivateThreadReplyData
import net.primal.data.local.dao.mutes.MutedItemDao
import net.primal.data.local.dao.mutes.MutedItemData
import net.primal.data.local.dao.notes.FeedPostDao
import net.primal.data.local.dao.notes.FeedPostDataCrossRef
import net.primal.data.local.dao.notes.FeedPostDataCrossRefDao
import net.primal.data.local.dao.notes.FeedPostRemoteKey
import net.primal.data.local.dao.notes.FeedPostRemoteKeyDao
import net.primal.data.local.dao.notes.PostDao
import net.primal.data.local.dao.notes.PostData
import net.primal.data.local.dao.notes.RepostDao
import net.primal.data.local.dao.notes.RepostData
import net.primal.data.local.dao.notifications.NotificationDao
import net.primal.data.local.dao.notifications.NotificationData
import net.primal.data.local.dao.notifications.NotificationGroupCrossRef
import net.primal.data.local.dao.notifications.NotificationGroupCrossRefDao
import net.primal.data.local.dao.polls.PollDao
import net.primal.data.local.dao.polls.PollData
import net.primal.data.local.dao.polls.PollVoteDao
import net.primal.data.local.dao.polls.PollVoteData
import net.primal.data.local.dao.polls.PollVoterRemoteKey
import net.primal.data.local.dao.polls.PollVoterRemoteKeyDao
import net.primal.data.local.dao.profiles.Nip05VerificationData
import net.primal.data.local.dao.profiles.Nip05VerificationDataDao
import net.primal.data.local.dao.profiles.ProfileData
import net.primal.data.local.dao.profiles.ProfileDataDao
import net.primal.data.local.dao.profiles.ProfileStats
import net.primal.data.local.dao.profiles.ProfileStatsDao
import net.primal.data.local.dao.reads.ArticleDao
import net.primal.data.local.dao.reads.ArticleData
import net.primal.data.local.dao.reads.ArticleFeedCrossRef
import net.primal.data.local.dao.reads.ArticleFeedCrossRefDao
import net.primal.data.local.dao.reads.HighlightDao
import net.primal.data.local.dao.reads.HighlightData
import net.primal.data.local.dao.streams.StreamChatMessageDao
import net.primal.data.local.dao.streams.StreamChatMessageData
import net.primal.data.local.dao.streams.StreamData
import net.primal.data.local.dao.streams.StreamDataDao
import net.primal.data.local.dao.streams.StreamFollowsCrossRef
import net.primal.data.local.dao.streams.StreamFollowsCrossRefDao
import net.primal.data.local.dao.threads.ArticleCommentCrossRef
import net.primal.data.local.dao.threads.NoteConversationCrossRef
import net.primal.data.local.dao.threads.ThreadConversationDao
import net.primal.data.local.dao.wot.WotDao
import net.primal.data.local.dao.wot.WotNetworkStateData
import net.primal.data.local.dao.wot.WotQualifiedPubkeyData
import net.primal.data.local.serialization.CdnTypeConverters
import net.primal.data.local.serialization.Nip05TypeConverters
import net.primal.data.local.serialization.NostrReferenceTypeConverters
import net.primal.data.local.serialization.PollTypeConverters
import net.primal.data.local.serialization.ProfileTypeConverters
import net.primal.data.local.serialization.StreamTypeConverters
import net.primal.shared.data.local.serialization.AlwaysEncryptedTypeConverters
import net.primal.shared.data.local.serialization.JsonTypeConverters
import net.primal.shared.data.local.serialization.ListsTypeConverters

@Database(
    entities = [
        PostData::class,
        ProfileData::class,
        ProfileStats::class,
        RepostData::class,
        EventStats::class,
        EventZap::class,
        EventUserStats::class,
        EventUri::class,
        EventUriNostr::class,
        EventRelayHints::class,
        Feed::class,
        FeedPostDataCrossRef::class,
        FeedPostRemoteKey::class,
        NoteConversationCrossRef::class,
        TrendingTopic::class,
        NotificationData::class,
        NotificationGroupCrossRef::class,
        MutedItemData::class,
        DirectMessageData::class,
        MessageConversationData::class,
        PrivateThreadReplyData::class,
        PublicBookmark::class,
        ArticleData::class,
        ArticleCommentCrossRef::class,
        ArticleFeedCrossRef::class,
        HighlightData::class,
        FollowPackData::class,
        FollowPackProfileCrossRef::class,
        FollowPackListCrossRef::class,
        FollowPackRemoteKey::class,
        StreamData::class,
        StreamChatMessageData::class,
        StreamFollowsCrossRef::class,
        PollData::class,
        PollVoteData::class,
        PollVoterRemoteKey::class,
        Nip05VerificationData::class,
        ExplorePopularUserCrossRef::class,
        DvmFeedData::class,
        RecommendedDvmFeedCrossRef::class,
        DvmFeedFeaturedUserCrossRef::class,
        WotNetworkStateData::class,
        WotQualifiedPubkeyData::class,
    ],
    version = 11,
    autoMigrations = [
        AutoMigration(from = 1, to = 2),
        AutoMigration(from = 2, to = 3),
        AutoMigration(from = 3, to = 4),
        AutoMigration(from = 4, to = 5, spec = DeckTablesRemoved::class),
        AutoMigration(from = 5, to = 6),
        AutoMigration(from = 6, to = 7),
        AutoMigration(from = 7, to = 8),
        AutoMigration(from = 8, to = 9),
        AutoMigration(from = 9, to = 10, spec = ProfileFollowerTablesRemoved::class),
        AutoMigration(from = 10, to = 11),
    ],
    exportSchema = true,
)
@ConstructedBy(AppDatabaseConstructor::class)
@ColumnTypeConverters(
    ListsTypeConverters::class,
    JsonTypeConverters::class,
    CdnTypeConverters::class,
    ProfileTypeConverters::class,
    NostrReferenceTypeConverters::class,
    StreamTypeConverters::class,
    PollTypeConverters::class,
    Nip05TypeConverters::class,
    // Deliberately AlwaysEncryptedTypeConverters, not EncryptableTypeConverters: the latter's
    // `enableEncryption` is one flag shared with the wallet and account databases, and a debug
    // build turning it off for THEIR convenience silently turned it off here too — see that
    // object's own doc for the DM/private-reply plaintext exposure this was actually causing.
    AlwaysEncryptedTypeConverters::class,
)
// PagingSource return-type converters are registered per-DAO because of
// FeedPostDao's narrowed-observation FeedPagingSourceDaoReturnTypeConverter
abstract class CachingDatabase : RoomDatabase() {

    abstract fun profiles(): ProfileDataDao

    abstract fun profileStats(): ProfileStatsDao

    abstract fun posts(): PostDao

    abstract fun reposts(): RepostDao

    abstract fun feeds(): FeedDao

    abstract fun eventUserStats(): EventUserStatsDao

    abstract fun eventZaps(): EventZapDao

    abstract fun eventStats(): EventStatsDao

    abstract fun eventUris(): EventUriDao

    abstract fun eventHints(): EventRelayHintsDao

    abstract fun feedPosts(): FeedPostDao

    abstract fun feedsConnections(): FeedPostDataCrossRefDao

    abstract fun feedPostsRemoteKeys(): FeedPostRemoteKeyDao

    abstract fun threadConversations(): ThreadConversationDao

    abstract fun trendingTopics(): TrendingTopicDao

    abstract fun followPacks(): FollowPackDao

    abstract fun followPacksConnections(): FollowPackListCrossRefDao

    abstract fun followPackRemoteKeys(): FollowPackRemoteKeyDao

    abstract fun notifications(): NotificationDao

    abstract fun notificationGroupCrossRef(): NotificationGroupCrossRefDao

    abstract fun mutedItems(): MutedItemDao

    abstract fun messages(): DirectMessageDao

    abstract fun messageConversations(): MessageConversationDao

    abstract fun privateThreadReplies(): PrivateThreadReplyDao

    abstract fun publicBookmarks(): PublicBookmarkDao

    abstract fun articles(): ArticleDao

    abstract fun articleFeedsConnections(): ArticleFeedCrossRefDao

    abstract fun highlights(): HighlightDao

    abstract fun streams(): StreamDataDao

    abstract fun streamChats(): StreamChatMessageDao

    abstract fun streamFollows(): StreamFollowsCrossRefDao

    abstract fun polls(): PollDao

    abstract fun pollVotes(): PollVoteDao

    abstract fun pollVoterRemoteKeys(): PollVoterRemoteKeyDao

    abstract fun nip05Verifications(): Nip05VerificationDataDao

    abstract fun explorePopularUsers(): ExplorePopularUserDao

    abstract fun dvmFeeds(): DvmFeedDao

    abstract fun webOfTrust(): WotDao

    companion object {
        /**
         * Legacy caching-database filenames left behind by earlier app versions, deleted on
         * startup during/after the rename to [CachingDatabase] (`caching_database.db`). The
         * lineage is `primal.db` → `primal_v2.db` → `primal_database.db`; add any further stray
         * names here.
         */
        val OBSOLETE_FILE_NAMES = listOf(
            "primal.db",
            "primal_v2.db",
            "primal_database.db",
        )

        /**
         * Caching database file size at which the database is wiped on cold start, before Room
         * opens it. Safe because this database is a pure cache; all data is re-fetchable.
         */
        const val MAX_DATABASE_SIZE_BYTES = 100L * 1024 * 1024
    }
}

// The Room compiler generates the `actual` implementations.
@Suppress("KotlinNoActualForExpect", "EXPECT_ACTUAL_CLASSIFIERS_ARE_IN_BETA_WARNING", "RedundantSuppression")
internal expect object AppDatabaseConstructor : RoomDatabaseConstructor<CachingDatabase> {
    override fun initialize(): CachingDatabase
}

/** DeckData/DeckColumnData moved to their own DeckDatabase — see its own doc for why. */
@DeleteTable.Entries(
    DeleteTable(tableName = "DeckData"),
    DeleteTable(tableName = "DeckColumnData"),
)
class DeckTablesRemoved : AutoMigrationSpec

@DeleteTable.Entries(
    DeleteTable(tableName = "ProfileFollower"),
    DeleteTable(tableName = "ProfileFollowersSync"),
)
class ProfileFollowerTablesRemoved : AutoMigrationSpec
