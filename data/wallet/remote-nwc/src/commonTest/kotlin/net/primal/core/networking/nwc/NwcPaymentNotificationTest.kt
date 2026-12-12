package net.primal.core.networking.nwc

import fr.acinq.secp256k1.Hex
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import net.primal.core.nips.encryption.service.NostrEncryptionServiceImpl
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.hasValidIdAndSignature
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.utils.CryptoUtils

class NwcPaymentNotificationTest {
    private val wallet = CryptoUtils.generateHexEncodedKeypair()
    private val app = CryptoUtils.generateHexEncodedKeypair()
    private val stranger = CryptoUtils.generateHexEncodedKeypair()
    private val encryption = NostrEncryptionServiceImpl()
    private val connection = NwcUri.parse(
        "nostr+walletconnect://${wallet.pubKey}?relay=wss%3A%2F%2Fwallet.example&secret=${app.privateKey}",
    )
    private val client = NwcClient(connection, encryption)
    private val body = """{"notification_type":"payment_received","notification":{"amount":21000,"payment_hash":"hash"}}"""

    private fun notification(
        kind: Int = 23197,
        senderIsWallet: Boolean = true,
        recipient: String = app.pubKey,
        at: Long = 1234,
        content: String = body,
    ) = run {
        val sender = if (senderIsWallet) wallet else stranger
        val walletEncryption = NostrEncryptionServiceImpl()
        val encrypted = if (kind == 23197) {
            walletEncryption.nip44Encrypt(sender.privateKey, app.pubKey, content).getOrThrow()
        } else {
            walletEncryption.nip04Encrypt(sender.privateKey, app.pubKey, content).getOrThrow()
        }
        NostrUnsignedEvent(
            pubKey = sender.pubKey,
            kind = kind,
            createdAt = at,
            content = encrypted,
            tags = listOf(
                buildJsonArray {
                    add(JsonPrimitive("p"))
                    add(JsonPrimitive(recipient))
                },
            ),
        )
            .signOrThrow(hexPrivateKey = Hex.decode(sender.privateKey))
    }

    @Test
    fun nip04AndNip44CopiesHaveTheSamePaymentIdentityAndAmount() {
        val event = notification()
        assertTrue(event.hasValidIdAndSignature(), "signed notification")
        assertEquals(connection.pubkey, event.pubKey)
        assertEquals(connection.keypair.pubkey, app.pubKey)
        val modern = client.parsePaymentNotification(event, 1200)
        val legacy = client.parsePaymentNotification(notification(kind = 23196), 1200)
        assertEquals(NwcPaymentNotification("payment_received:hash", 1234, true, 21), modern)
        assertEquals(modern, legacy)
    }

    @Test
    fun impersonationWrongRecipientBadSignatureAndHistoryCannotRaiseAnAlert() {
        assertNull(client.parsePaymentNotification(notification(senderIsWallet = false), 0))
        assertNull(client.parsePaymentNotification(notification(recipient = stranger.pubKey), 0))
        assertNull(client.parsePaymentNotification(notification().copy(sig = "0".repeat(128)), 0))
        assertNull(client.parsePaymentNotification(notification(at = 100), 1200))
    }

    @Test
    fun malformedOrUnrelatedPayloadsCannotRaiseAnAlert() {
        assertNull(client.parsePaymentNotification(notification(content = "garbage"), 0))
        assertNull(client.parsePaymentNotification(notification(content = body.replace("21000", "-1")), 0))
        assertNull(
            client.parsePaymentNotification(notification(content = body.replace("payment_received", "balance")), 0),
        )
    }
}
