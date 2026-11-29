package net.primal.data.local.dao.profiles

import androidx.room3.Entity
import androidx.room3.Index

@Entity(
    primaryKeys = ["profileId", "authorId"],
    indices = [Index(value = ["profileId", "isFollowing", "checkedAt"])],
)
data class ProfileFollower(
    val profileId: String,
    val authorId: String,
    val eventId: String,
    val eventCreatedAt: Long,
    val isFollowing: Boolean,
    val checkedAt: Long,
)
