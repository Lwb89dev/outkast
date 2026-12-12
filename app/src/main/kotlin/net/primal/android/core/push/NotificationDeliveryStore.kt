package net.primal.android.core.push

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A durable receipt per account and event, independent of in-app read state. No message bodies. */
@Singleton
class NotificationDeliveryStore @Inject constructor(@ApplicationContext context: Context) {
    private val preferences = context.getSharedPreferences("system_notification_delivery", Context.MODE_PRIVATE)

    private val mutex = Mutex()

    suspend fun configure(enabledIds: Set<String>) =
        mutex.withLock {
            val known = preferences.getStringSet("enabled", emptySet()).orEmpty()
            val editor = preferences.edit()
            (known - enabledIds).forEach { id -> editor.remove("since:$id").remove("delivered:$id") }
            (enabledIds - known).forEach { id ->
                editor.putLong(
                    "since:$id",
                    TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()),
                )
            }
            editor.putStringSet("enabled", enabledIds).commit()
        }

    fun since(userId: String): Long = preferences.getLong("since:$userId", Long.MAX_VALUE)

    /** The receipt is written only after Android accepted the notification (or a user filter hid it). */
    suspend fun deliver(
        userId: String,
        key: String,
        createdAt: Long,
        post: suspend () -> Boolean,
    ) = mutex.withLock {
        val since = since(userId)
        val newestAllowed = TimeUnit.MILLISECONDS.toSeconds(System.currentTimeMillis()) + MAX_CLOCK_SKEW
        if (createdAt < since || createdAt > newestAllowed) return@withLock
        val delivered = preferences.getStringSet("delivered:$userId", emptySet()).orEmpty()
        val receipt = "$createdAt|$key"
        if (delivered.any { it.substringAfter('|') == key } || !post()) return@withLock
        val updated = (delivered + receipt).sortedBy { it.substringBefore('|').toLong() }
        val editor = preferences.edit()
        if (updated.size > MAX_RECEIPTS) {
            val expiredThrough = updated[updated.size - MAX_RECEIPTS - 1].substringBefore('|').toLong()
            // Advancing the floor prevents evicted receipts from being replayed by a reconnect.
            editor.putLong("since:$userId", expiredThrough + 1)
            editor.putStringSet(
                "delivered:$userId",
                updated.filter {
                    it.substringBefore('|').toLong() > expiredThrough
                }.toSet(),
            )
        } else {
            editor.putStringSet("delivered:$userId", updated.toSet())
        }
        editor.commit()
    }

    private companion object {
        const val MAX_RECEIPTS = 4096
        const val MAX_CLOCK_SKEW = 300
    }
}
