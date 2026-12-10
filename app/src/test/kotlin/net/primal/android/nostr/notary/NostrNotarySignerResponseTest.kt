package net.primal.android.nostr.notary

import android.content.ContentResolver
import android.database.Cursor
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import net.primal.android.user.credentials.CredentialsStore
import net.primal.core.nips.encryption.service.NostrEncryptionService
import net.primal.core.testing.CoroutinesTestRule
import net.primal.core.utils.serialization.encodeToJsonString
import net.primal.domain.nostr.NostrEvent
import net.primal.domain.nostr.NostrUnsignedEvent
import net.primal.domain.nostr.cryptography.SignResult
import net.primal.domain.nostr.cryptography.signOrThrow
import net.primal.domain.nostr.cryptography.utils.CryptoUtils
import net.primal.domain.nostr.cryptography.utils.toHex
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * An external signer is another program: whatever it hands back is only used if it is the event that
 * was asked for, signed by the account that was asked. All keys here are throwaway test values.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class NostrNotarySignerResponseTest {

    @get:Rule
    val coroutinesTestRule = CoroutinesTestRule()

    private val accountKey = ByteArray(32) { 1 }
    private val otherKey = ByteArray(32) { 2 }
    private val accountId = CryptoUtils.publicKeyCreate(accountKey).toHex()
    private val otherId = CryptoUtils.publicKeyCreate(otherKey).toHex()

    private val request = NostrUnsignedEvent(pubKey = accountId, kind = 1, content = "hello")
    private val honestAnswer = request.signOrThrow(hexPrivateKey = accountKey)
    private val differentContent = request.copy(content = "not what was asked").signOrThrow(hexPrivateKey = accountKey)

    @Test
    fun `a signature of exactly the requested event is accepted`() =
        runTest {
            val result = notaryAnsweringWith(honestAnswer).signNostrEvent(request)

            result shouldBe SignResult.Signed(honestAnswer)
        }

    @Test
    fun `the signer is told the timestamp and tags it has to sign`() =
        runTest {
            val json = NostrUnsignedEvent(pubKey = accountId, kind = 1, content = "hello").encodeToJsonString()

            json shouldContain "\"created_at\":"
            json shouldContain "\"tags\":[]"
        }

    @Test
    fun `an answer with different content is rejected`() =
        runTest {
            val result = notaryAnsweringWith(differentContent).signNostrEvent(request)

            result.shouldBeInstanceOf<SignResult.Rejected>()
        }

    @Test
    fun `an answer with a different kind is rejected`() =
        runTest {
            val otherKind = request.copy(kind = 5).signOrThrow(hexPrivateKey = accountKey)

            val result = notaryAnsweringWith(otherKind).signNostrEvent(request)

            result.shouldBeInstanceOf<SignResult.Rejected>()
        }

    @Test
    fun `an answer signed by another account is rejected`() =
        runTest {
            val wrongAccount = request.copy(pubKey = otherId).signOrThrow(hexPrivateKey = otherKey)

            val result = notaryAnsweringWith(wrongAccount).signNostrEvent(request)

            result.shouldBeInstanceOf<SignResult.Rejected>()
        }

    @Test
    fun `an answer whose signature does not verify is rejected`() =
        runTest {
            val forged = honestAnswer.copy(sig = differentContent.sig)

            val result = notaryAnsweringWith(forged).signNostrEvent(request)

            result.shouldBeInstanceOf<SignResult.Rejected>()
        }

    @Test
    fun `the answer from the signer's own screen is checked the same way`() =
        runTest {
            val notary = notaryThatMustAskTheUser()
            val result = async { notary.signNostrEvent(request) }
            runCurrent()

            notary.onSuccess(differentContent)

            result.await().shouldBeInstanceOf<SignResult.Rejected>()
        }

    @Test
    fun `an answer left over from an earlier request is not used for the next one`() =
        runTest {
            val notary = notaryThatMustAskTheUser()
            notary.onSuccess(differentContent)
            runCurrent()

            val result = async { notary.signNostrEvent(request) }
            runCurrent()
            notary.onSuccess(honestAnswer)

            result.await() shouldBe SignResult.Signed(honestAnswer)
        }

    private fun notaryAnsweringWith(answer: NostrEvent): NostrNotary {
        val cursor = mockk<Cursor>(relaxed = true) {
            every { moveToFirst() } returns true
            every { getColumnIndex("rejected") } returns -1
            every { getColumnIndex("event") } returns 0
            every { getString(0) } returns answer.encodeToJsonString()
        }
        return notary(
            mockk<ContentResolver> {
                every { query(any(), any(), any(), any(), any()) } returns cursor
            },
        )
    }

    /** A signer with no standing permission: the content provider has no answer, so a prompt is needed. */
    private fun notaryThatMustAskTheUser() =
        notary(
            mockk<ContentResolver> {
                every { query(any(), any(), any(), any(), any()) } returns null
            },
        )

    private fun notary(contentResolver: ContentResolver) =
        NostrNotary(
            dispatchers = coroutinesTestRule.dispatcherProvider,
            contentResolver = contentResolver,
            credentialsStore = mockk<CredentialsStore>(relaxed = true) {
                every { isExternalSignerCredential(any()) } returns true
                every { isRemoteSignerCredential(any()) } returns false
            },
            nostrEncryptionService = mockk<NostrEncryptionService>(relaxed = true),
            privateReplies = { false },
        )
}
