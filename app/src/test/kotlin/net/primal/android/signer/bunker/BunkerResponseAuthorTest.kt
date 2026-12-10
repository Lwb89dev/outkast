package net.primal.android.signer.bunker

import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.slot
import io.mockk.unmockkObject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.primal.core.networking.sockets.NostrIncomingMessage
import net.primal.core.networking.sockets.NostrSocketClient
import net.primal.core.networking.sockets.NostrSocketClientFactory
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.testing.CoroutinesTestRule
import net.primal.core.utils.Result
import net.primal.data.account.signer.remote.BunkerSignerClient
import net.primal.data.account.signer.remote.model.RemoteSignerMethodResponse
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import org.junit.After
import org.junit.Rule
import org.junit.Test

/**
 * The relay carrying a NIP-46 channel is not trusted to send only what the subscription asked for.
 * Encryption is replaced by a pass-through here: what is under test is who the answer comes from.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BunkerResponseAuthorTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private val bunkerPubkey = "b".repeat(64)
    private val strangerPubkey = "c".repeat(64)

    @After
    fun tearDown() = unmockkObject(NostrSocketClientFactory)

    @Test
    fun `an answer from anyone but the bunker is ignored`() =
        runTest {
            val incoming = MutableSharedFlow<NostrIncomingMessage>(extraBufferCapacity = 16)
            val subscriptionId = slot<String>()
            val socket = mockk<NostrSocketClient>(relaxed = true) {
                every { incomingMessages } returns incoming
                every { connectionGeneration } returns MutableStateFlow(0L)
                coEvery { sendREQ(capture(subscriptionId), any()) } just Runs
            }
            mockkObject(NostrSocketClientFactory)
            every {
                NostrSocketClientFactory.create(
                    wssUrl = any(),
                    incomingCompressionEnabled = any(),
                    keepAliveEnabled = any(),
                    onSocketConnectionOpened = any(),
                    onSocketConnectionClosed = any(),
                )
            } returns socket
            val client = BunkerSignerClient(
                relayUrl = "wss://relay.example",
                dispatchers = coroutinesTestRule.dispatcherProvider,
                clientKeyPair = CryptoUtils.generateHexEncodedKeypair(),
                bunkerPubkey = bunkerPubkey,
                nostrEncryptionService = passThroughEncryption(),
            )
            client.connect()
            runCurrent()
            val answer = async { client.awaitResponse(requestId = "request-1", timeout = 5.seconds) }
            runCurrent()

            incoming.emit(answerFrom(strangerPubkey, subscriptionId.captured, result = "forged"))
            incoming.emit(answerFrom(bunkerPubkey, subscriptionId.captured, result = "genuine"))
            runCurrent()

            val response = answer.await().getOrThrow() as RemoteSignerMethodResponse.Success
            response.result shouldBe "genuine"
            client.destroy()
        }

    private fun answerFrom(
        author: String,
        subscriptionId: String,
        result: String,
    ) = NostrIncomingMessage.EventMessage(
        subscriptionId = subscriptionId,
        nostrEvent = NostrEvent(
            id = result,
            pubKey = author,
            createdAt = 0,
            kind = NostrEventKind.NostrConnect.value,
            content = """{"id":"request-1","result":"$result"}""",
            sig = "",
        ),
    )

    private fun passThroughEncryption() =
        mockk<NostrEncryptionService> {
            every { nip44Decrypt(any(), any(), any()) } answers { Result.success(thirdArg<String>()) }
        }
}
