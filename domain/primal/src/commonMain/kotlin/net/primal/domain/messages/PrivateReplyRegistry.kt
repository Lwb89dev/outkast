package net.primal.domain.messages

/** Knows which events are private replies: ones that only exist inside gift wraps. */
fun interface PrivateReplyRegistry {
    suspend fun containsAny(eventIds: List<String>): Boolean
}
