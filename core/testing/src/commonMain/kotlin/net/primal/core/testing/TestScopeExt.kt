package net.primal.core.testing

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.withContext

/**
 * Runs what is scheduled, waits a moment of real time, then runs what arrived meanwhile.
 *
 * Stores backed by DataStore work on their own threads, which virtual time does not wait for: a plain
 * `delay` in a test returns at once, and on a slow machine the value is not there yet.
 *
 * Use only where [advanceUntilIdle][TestCoroutineScheduler.advanceUntilIdle] is not enough.
 */
@ExperimentalCoroutinesApi
suspend fun TestScope.advanceUntilIdleAndDelay() {
    advanceUntilIdle()
    withContext(Dispatchers.Default) { delay(250.milliseconds) }
    advanceUntilIdle()
}
