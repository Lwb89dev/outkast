package net.primal.android.core.push

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = Application::class)
class NotificationDeliveryStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var store: NotificationDeliveryStore
    private var posts = 0

    @Before
    fun setup() =
        runBlocking {
            context.getSharedPreferences("system_notification_delivery", Context.MODE_PRIVATE).edit().clear().commit()
            store = NotificationDeliveryStore(context)
            store.configure(setOf("alice", "bob"))
            posts = 0
        }

    @Test
    fun duplicatesStayDeliveredAfterProcessRestartAndAcrossStreams() =
        runBlocking {
            val at = store.since("alice")
            store.deliver("alice", "event", at) {
                posts++
                true
            }
            store = NotificationDeliveryStore(context)
            store.configure(setOf("alice", "bob"))
            store.deliver("alice", "event", at) {
                posts++
                true
            }
            store.deliver("alice", "event", at + 1) {
                posts++
                true
            }
            assertEquals(1, posts)
            store.deliver("bob", "event", at) {
                posts++
                true
            }
            assertEquals(2, posts)
        }

    @Test
    fun androidRejectionIsRetriedButHistoryAndDisabledAccountsAreIgnored() =
        runBlocking {
            val at = store.since("alice")
            store.deliver("alice", "event", at) {
                posts++
                false
            }
            store.deliver("alice", "event", at) {
                posts++
                true
            }
            store.deliver("alice", "historical", at - 1) {
                posts++
                true
            }
            store.configure(setOf("bob"))
            store.deliver("alice", "racing-with-disable", at) {
                posts++
                true
            }
            assertEquals(2, posts)
        }

    @Test
    fun distinctEventsWithTheSameTimestampAreNotLost() =
        runBlocking {
            repeat(10) { index ->
                store.deliver("alice", "event-$index", store.since("alice")) {
                    posts++
                    true
                }
            }
            assertEquals(10, posts)
        }
}
