package net.primal.android.nostr.notary

import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import net.primal.android.user.credentials.CredentialsStore
import net.primal.android.user.domain.Credential
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.testing.CoroutinesTestRule
import net.primal.core.testing.FakeDataStore
import net.primal.domain.nostr.NostrEventKind
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.SignResult
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import net.primal.domain.nostr.cryptography.utils.assureValidNsec
import net.primal.domain.nostr.cryptography.utils.hexToNpubHrp
import org.junit.Rule
import org.junit.Test

/**
 * A private reply exists only inside gift wraps. A public reply, quote, repost, reaction or zap that
 * names it would put the answer in the open, or at least announce that the exchange happened. Screens
 * hide those actions, but one that forgets to must still get no signature.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PrivateReplyStaysPrivateTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private val keyPair = CryptoUtils.generateHexEncodedKeypair()

    private val notary by lazy {
        NostrNotary(
            dispatchers = coroutinesTestRule.dispatcherProvider,
            contentResolver = mockk(relaxed = true),
            credentialsStore = CredentialsStore(
                FakeDataStore(
                    setOf(
                        Credential(
                            nsec = keyPair.privateKey.assureValidNsec(),
                            npub = keyPair.pubKey.hexToNpubHrp(),
                        ),
                    ),
                ),
            ),
            nostrEncryptionService = mockk<NostrEncryptionService>(relaxed = true),
            privateReplies = { ids -> PRIVATE_REPLY in ids },
        )
    }

    private fun event(kind: NostrEventKind, tag: String, id: String) =
        NostrUnsignedEvent(
            pubKey = keyPair.pubKey,
            kind = kind.value,
            tags = listOf(
                buildJsonArray {
                    add(JsonPrimitive(tag))
                    add(JsonPrimitive(id))
                },
            ),
            content = "",
        )

    private val publicActions = listOf(
        NostrEventKind.ShortTextNote to "e",
        NostrEventKind.ShortTextNote to "q",
        NostrEventKind.Comment to "E",
        NostrEventKind.ShortTextNoteRepost to "e",
        NostrEventKind.GenericRepost to "e",
        NostrEventKind.Reaction to "e",
        NostrEventKind.ZapRequest to "e",
        NostrEventKind.Highlight to "e",
        NostrEventKind.Reporting to "e",
    )

    @Test
    fun `nothing public that names a private reply is signed`() =
        runTest {
            publicActions.forEach { (kind, tag) ->
                notary.signNostrEvent(event(kind, tag, PRIVATE_REPLY)).shouldBeInstanceOf<SignResult.Rejected>()
            }
        }

    @Test
    fun `the same actions on a public note are signed as usual`() =
        runTest {
            publicActions.forEach { (kind, tag) ->
                notary.signNostrEvent(event(kind, tag, "a-public-note")).shouldBeInstanceOf<SignResult.Signed>()
            }
        }

    @Test
    fun `a list that already holds such an id can still be saved`() =
        runTest {
            // Refusing here would leave someone unable to change their bookmarks ever again.
            val result = notary.signNostrEvent(event(NostrEventKind.BookmarksList, "e", PRIVATE_REPLY))

            (result is SignResult.Signed) shouldBe true
        }

    private companion object {
        const val PRIVATE_REPLY = "id-of-a-private-reply"
    }
}
