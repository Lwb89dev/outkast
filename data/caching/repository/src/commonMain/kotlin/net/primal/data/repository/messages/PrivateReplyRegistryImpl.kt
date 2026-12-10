package net.primal.data.repository.messages

import kotlinx.coroutines.withContext
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.data.local.db.CachingDatabase
import net.primal.domain.messages.PrivateReplyRegistry

/** Below SQLite's limit on the number of values one query can be given. */
private const val IDS_PER_QUERY = 500

internal class PrivateReplyRegistryImpl(
    private val dispatcherProvider: DispatcherProvider,
    private val database: CachingDatabase,
) : PrivateReplyRegistry {

    override suspend fun containsAny(eventIds: List<String>): Boolean =
        withContext(dispatcherProvider.io()) {
            eventIds.chunked(IDS_PER_QUERY).any { database.privateThreadReplies().containsAny(it) }
        }
}
