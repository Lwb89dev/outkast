package net.primal.data.local.dao.notes

import kotlinx.serialization.json.JsonArray

data class RecentReply(
    val postId: String,
    val content: String,
    val tags: List<JsonArray>,
    val createdAt: Long,
)
