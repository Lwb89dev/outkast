package net.primal.data.local.dao.messages

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Transaction
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import kotlinx.coroutines.flow.Flow

@Dao
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
interface DirectMessageDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(data: List<DirectMessageData>)

    @Query("SELECT * FROM DirectMessageData WHERE ownerId = :ownerId ORDER BY createdAt DESC LIMIT 1")
    suspend fun firstByOwnerId(ownerId: String): DirectMessageData?

    @Query(
        """
        SELECT * FROM DirectMessageData 
        WHERE ownerId = :ownerId AND participantId = :participantId
        ORDER BY createdAt DESC LIMIT 1
        """,
    )
    suspend fun firstByOwnerId(ownerId: String, participantId: String): DirectMessageData?

    @Query("SELECT * FROM DirectMessageData WHERE ownerId = :ownerId ORDER BY createdAt ASC LIMIT 1")
    suspend fun lastByOwnerId(ownerId: String): DirectMessageData?

    @Transaction
    @Query(
        """
        SELECT * FROM DirectMessageData
        WHERE ownerId = :ownerId AND participantId = :participantId
        ORDER BY createdAt DESC
    """,
    )
    fun newestMessagesPagedByOwnerId(ownerId: String, participantId: String): PagingSource<Int, DirectMessage>

    /**
     * Everyone this user has written to.
     *
     * Answering a stranger is how you accept them: it is the difference between a conversation you
     * chose to be in and one somebody started at you.
     */
    @Query(
        """
        SELECT DISTINCT participantId FROM DirectMessageData
        WHERE ownerId = :ownerId AND senderId = :ownerId
        """,
    )
    suspend fun participantsWrittenTo(ownerId: String): List<String>

    @Query(
        """
        SELECT d.* FROM DirectMessageData d
        WHERE d.ownerId = :ownerId AND d.receiverId = :ownerId AND d.senderId != :ownerId
          AND d.createdAt >= :since
          AND NOT EXISTS (
              SELECT 1 FROM MutedItemData m
              WHERE m.ownerId = d.ownerId AND m.type = 'User' AND m.item = d.senderId
          )
        ORDER BY d.createdAt ASC, d.messageId ASC
        """,
    )
    fun observeIncomingMessages(ownerId: String, since: Long): Flow<List<DirectMessageData>>

    @Query("DELETE FROM DirectMessageData WHERE ownerId = :ownerId")
    suspend fun deleteAllByOwnerId(ownerId: String)
}
