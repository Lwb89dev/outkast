package net.primal.data.local.dao.profiles

import androidx.room3.Entity
import androidx.room3.PrimaryKey

@Entity
data class ProfileFollowersSync(
    @PrimaryKey val profileId: String,
    val count: Int = 0,
    val discoveredThrough: Long? = null,
    val backfillUntil: Long? = null,
)
