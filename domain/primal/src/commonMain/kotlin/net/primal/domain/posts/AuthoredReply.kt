package net.primal.domain.posts

import kotlinx.serialization.json.JsonArray

/** The part of somebody's reply that says how they write. */
data class AuthoredReply(
    val postId: String,
    val content: String,
    val tags: List<JsonArray>,
    val createdAt: Long,
)
