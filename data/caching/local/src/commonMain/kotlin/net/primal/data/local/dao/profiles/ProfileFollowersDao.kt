package net.primal.data.local.dao.profiles

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface ProfileFollowersDao {
    @Query("SELECT count FROM ProfileFollowersSync WHERE profileId = :profileId")
    fun observeCount(profileId: String): Flow<Int?>

    @Query("SELECT * FROM ProfileFollowersSync WHERE profileId = :profileId")
    suspend fun findSync(profileId: String): ProfileFollowersSync?

    @Query("SELECT * FROM ProfileFollower WHERE profileId = :profileId AND authorId IN (:authorIds)")
    suspend fun findFollowers(profileId: String, authorIds: List<String>): List<ProfileFollower>

    @Query(
        """
        SELECT * FROM ProfileFollower
        WHERE profileId = :profileId AND isFollowing = 1 AND checkedAt < :before
        ORDER BY checkedAt, authorId LIMIT :limit
        """,
    )
    suspend fun findFollowersToCheck(profileId: String, before: Long, limit: Int): List<ProfileFollower>

    @Query(
        """
        UPDATE ProfileFollower SET checkedAt = :checkedAt
        WHERE profileId = :profileId AND authorId IN (:authorIds) AND checkedAt < :checkedAt
        """,
    )
    suspend fun markChecked(profileId: String, authorIds: List<String>, checkedAt: Long)

    @Upsert
    suspend fun upsertFollowers(followers: List<ProfileFollower>)

    @Upsert
    suspend fun upsertSync(sync: ProfileFollowersSync)
}
