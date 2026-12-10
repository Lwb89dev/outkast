package net.primal.core.networking

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import kotlin.test.Test
import net.primal.core.networking.sockets.parseIncomingMessage

/** A relay can send anything at all. None of it may take the app down. */
class HostileRelayMessageTest {

    private val depth = 100_000
    private val nestedArrays = "[".repeat(depth) + "]".repeat(depth)
    private val nestedObjects = "{\"a\":".repeat(depth) + "1" + "}".repeat(depth)

    @Test
    fun aMessageNestedThousandsDeepIsDropped() {
        listOf(
            nestedArrays,
            """["EVENT","sub",$nestedArrays]""",
            """["EVENT","sub",{"kind":1,"tags":$nestedArrays}]""",
            """["EVENT","sub",$nestedObjects]""",
            """["NOTICE",$nestedObjects]""",
            // Never closed.
            "[".repeat(depth),
        ).forEach { it.parseIncomingMessage().shouldBeNull() }
    }

    @Test
    fun anOversizedMessageIsDropped() {
        """["NOTICE","${"a".repeat(2_000_000)}"]""".parseIncomingMessage().shouldBeNull()
    }

    @Test
    fun nestingOrdinaryEventsHaveIsStillRead() {
        """["NOTICE","hello"]""".parseIncomingMessage().shouldNotBeNull()
        // Brackets inside text are not nesting.
        """["NOTICE","${"[".repeat(1_000)}"]""".parseIncomingMessage().shouldNotBeNull()
        """["NOTICE","\"${"{".repeat(1_000)}"]""".parseIncomingMessage().shouldNotBeNull()
    }
}
