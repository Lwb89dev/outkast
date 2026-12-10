package net.primal.android.messages.security

import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import net.primal.android.networking.relays.RelaysSocketManager
import net.primal.core.testing.CoroutinesTestRule
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import net.primal.domain.nostr.cryptography.utils.toHex
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class Nip17RemoteInboxTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private val someoneKey = ByteArray(32) { 3 }
    private val someoneId = CryptoUtils.publicKeyCreate(someoneKey).toHex()

    private fun inboxList(vararg relays: String) =
        NostrUnsignedEvent(
            pubKey = someoneId,
            kind = NostrEventKind.PrivateDirectMessageRelayList.value,
            tags = relays.map { url ->
                buildJsonArray {
                    add(JsonPrimitive("relay"))
                    add(JsonPrimitive(url))
                }
            },
            content = "",
        ).signOrThrow(hexPrivateKey = someoneKey)

    @Test
    fun `someone else's inbox list cannot send messages into the local network`() =
        runTest {
            val relays = mockk<RelaysSocketManager> {
                coEvery { query(any()) } returns listOf(
                    inboxList("ws://127.0.0.1:4869", "wss://192.168.1.1", "wss://inbox.example.com"),
                )
                every { configuredUserRelays(any()) } returns emptyList()
            }
            val transport = Nip17TransportImpl(
                relays = relays,
                notary = mockk(),
                dispatcherProvider = coroutinesTestRule.dispatcherProvider,
                powSettingsStore = mockk(),
                proofOfWork = mockk(),
            )

            transport.resolveInboxRelays(someoneId) shouldBe listOf("wss://inbox.example.com")
        }
}
