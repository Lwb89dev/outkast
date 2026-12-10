package net.primal.domain.nostr.utils

import io.kotest.matchers.booleans.shouldBeTrue
import kotlin.test.Test
import kotlin.time.Duration.Companion.seconds
import kotlin.time.measureTime
import net.primal.core.utils.detectUrls

/**
 * Every note's text goes through these as it arrives. A pattern that backtracks badly would let one
 * note freeze the app. Link detection is the slowest, at a few seconds for the worst text of the
 * largest size; this is here so that it does not become minutes.
 */
class HostileContentTest {

    /** The most text an event may carry. */
    private val length = 256 * 1024

    // One of each kind of trouble: a would-be address that never ends, markers with nothing after
    // them, and half references.
    private val hostile = listOf(
        "a.",
        "#",
        "http://",
        "nostr:npub1",
    ).map { piece -> piece.repeat(length / piece.length) }

    @Test
    fun readingTheWorstCaseTextTakesAMomentNotMinutes() {
        hostile.forEach { text ->
            val took = measureTime {
                text.detectUrls()
                text.parseHashtags()
                text.parseNostrUris()
            }

            // Generous, so a slow build machine does not fail it: catastrophic backtracking takes
            // far longer than this.
            (took < 20.seconds).shouldBeTrue()
        }
    }
}
