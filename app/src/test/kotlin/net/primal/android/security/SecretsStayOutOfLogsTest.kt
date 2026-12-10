package net.primal.android.security

import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import net.primal.android.signer.bunker.BunkerConnection
import net.primal.android.signer.bunker.BunkerUrl
import net.primal.android.user.domain.Credential
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.utils.Result
import net.primal.data.account.signer.local.model.LocalSignerMethod
import net.primal.data.account.signer.remote.model.RemoteSignerMethod
import net.primal.data.account.signer.remote.parser.RemoteSignerMethodParser
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.cryptography.NostrKeyPair
import net.primal.domain.wallet.NostrWalletConnect
import net.primal.domain.wallet.NostrWalletKeypair
import org.junit.Test

/**
 * Anything that ends up in a log line can end up in a log file the user shares to report a bug. A
 * `data class` prints every field by default, so those that carry a secret have to say otherwise.
 */
class SecretsStayOutOfLogsTest {

    @Test
    fun `printing a credential or a key pair shows no key`() {
        val keyPair = NostrKeyPair(privateKey = SECRET, pubKey = "pub")
        val printed = listOf(
            Credential(nsec = SECRET, npub = "npub"),
            Credential(
                nsec = null,
                npub = "npub",
                remoteSignerSecret = SECRET,
                remoteSignerClientPrivateKey = SECRET,
            ),
            keyPair,
            BunkerUrl(pubkey = "pub", relays = emptyList(), secret = SECRET),
            BunkerConnection(
                userPubkeyHex = "pub",
                bunkerPubkey = "bunker",
                relays = emptyList(),
                secret = SECRET,
                clientKeyPair = keyPair,
            ),
            NostrWalletKeypair(privateKey = SECRET, pubkey = "pub"),
            NostrWalletConnect(
                lightningAddress = null,
                relays = emptyList(),
                pubkey = "pub",
                keypair = NostrWalletKeypair(privateKey = SECRET, pubkey = "pub"),
            ),
        )

        printed.forEach { "$it" shouldNotContain SECRET }
    }

    @Test
    fun `printing a signer request shows neither its secret nor what it encrypts`() {
        val printed = listOf(
            RemoteSignerMethod.Connect(
                id = "1",
                clientPubKey = "client",
                requestedAt = 0,
                remoteSignerPubkey = "signer",
                secret = SECRET,
                requestedPermissions = emptyList(),
            ),
            RemoteSignerMethod.Nip44Encrypt(
                id = "2",
                clientPubKey = "client",
                requestedAt = 0,
                thirdPartyPubKey = "other",
                plaintext = SECRET,
            ),
            LocalSignerMethod.Nip44Encrypt(
                eventId = "3",
                packageName = "app",
                requestedAt = 0,
                userPubKey = "user",
                otherPubKey = "other",
                plaintext = SECRET,
            ),
        )

        printed.forEach { "$it" shouldNotContain SECRET }
    }

    @Test
    fun `a signer request that cannot be read is refused without quoting it`() {
        val unreadable = listOf(
            "not json $SECRET",
            """{"id":"1","method":"sign_event","params":["not an event $SECRET"]}""",
            // Too few parameters.
            """{"id":"2","method":"nip44_encrypt","params":[]}""",
        )

        unreadable.forEach { content ->
            val encryption = mockk<NostrEncryptionService> {
                every { nip44Decrypt(any(), any(), any()) } returns Result.success(content)
            }

            val result = RemoteSignerMethodParser(encryption).parseNostrEvent(
                event = mockk<NostrEvent>(relaxed = true),
                signerKeyPair = NostrKeyPair(privateKey = "key", pubKey = "pub"),
            )

            // Returned rather than thrown, so whoever is listening keeps listening.
            result.isFailure shouldBe true
            generateSequence(result.exceptionOrNull()) { it.cause }.forEach {
                it.message.orEmpty() shouldNotContain SECRET
            }
        }
    }

    private companion object {
        const val SECRET = "not-a-real-secret"
    }
}
