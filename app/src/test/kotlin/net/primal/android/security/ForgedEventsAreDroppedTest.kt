package net.primal.android.security

import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import net.primal.core.networking.sockets.NostrIncomingMessage
import net.primal.core.networking.sockets.parseIncomingMessage
import net.primal.core.utils.serialization.encodeToJsonString
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.utils.bech32ToHexOrThrow
import net.primal.domain.nostr.cryptography.utils.extractKeyPairFromPrivateKeyOrThrow
import org.junit.Test

/** A relay can hand over anything under anyone's name. Only what its author signed gets through. */
class ForgedEventsAreDroppedTest {

    // Made up for tests.
    private val keys = "nsec1p64ty2pgcj6k2c6v7u9dwu7aesle8v9qelnpgx4zrfa37av8f24qyftvle"
        .extractKeyPairFromPrivateKeyOrThrow()

    private val signed = NostrUnsignedEvent(
        pubKey = keys.second.bech32ToHexOrThrow(),
        kind = 1,
        tags = emptyList(),
        content = "hello",
    ).signOrThrow(keys.first)

    @Test
    fun `an event is passed on only when its signature covers what it says`() {
        asReceived(signed).shouldNotBeNull()
        asReceived(signed.copy(content = "something else")).shouldBeNull()
        asReceived(signed.copy(pubKey = "b".repeat(64))).shouldBeNull()
        asReceived(signed.copy(createdAt = signed.createdAt + 1)).shouldBeNull()
        asReceived(signed.copy(sig = "c".repeat(128))).shouldBeNull()
    }

    private fun asReceived(event: NostrEvent): NostrEvent? {
        val message = """["EVENT","sub",${event.encodeToJsonString()}]""".parseIncomingMessage()
        return (message as? NostrIncomingMessage.EventMessage)?.nostrEvent
    }
}
