package net.primal.android.auth.repository

import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import net.primal.android.user.credentials.CredentialsStore
import net.primal.android.user.domain.Credential
import net.primal.android.user.repository.UserRepository
import net.primal.android.wallet.nwc.NwcRepository
import net.primal.core.testing.FakeDataStore
import net.primal.core.utils.Result
import net.primal.domain.account.repository.ConnectionRepository
import net.primal.domain.account.repository.LocalAppRepository
import net.primal.domain.nostr.cryptography.utils.hexToNpubHrp
import org.junit.Test

class AuthRepositoryLogoutTest {

    private val leaving = "88cc134b1a65f54ef48acc1df3665063d3ea45f04eab8af4646e561c5ae99079"
    private val staying = "4de1b3a4c1b0b2a2f8e9d05f0a6b5c7d8e9f00112233445566778899aabbccdd"

    @Test
    fun `logging out revokes everything that could act for that account and nothing else`() =
        runTest {
            val credentials = CredentialsStore(
                FakeDataStore(
                    setOf(
                        Credential(nsec = "nsec-leaving", npub = leaving.hexToNpubHrp()),
                        Credential(nsec = "nsec-staying", npub = staying.hexToNpubHrp()),
                    ),
                ),
            )
            val signerConnections = mockk<ConnectionRepository>(relaxed = true)
            val localApps = mockk<LocalAppRepository> {
                coEvery { deleteAppsByUser(any()) } returns Result.success(Unit)
            }
            val wallet = mockk<NwcRepository>(relaxed = true)
            val users = mockk<UserRepository>(relaxed = true)

            AuthRepository(
                credentialsStore = credentials,
                activeAccountStore = mockk(relaxed = true),
                userRepository = users,
                accountsStore = mockk(relaxed = true),
                connectionRepository = signerConnections,
                localAppRepository = localApps,
                nwcRepository = wallet,
            ).logout(leaving)

            coVerify(exactly = 1) { signerConnections.removeConnectionsByUserPubKey(leaving) }
            coVerify(exactly = 1) { localApps.deleteAppsByUser(leaving) }
            coVerify(exactly = 1) { wallet.disconnect(leaving) }
            coVerify(exactly = 1) { users.clearAllUserRelatedData(leaving) }
            credentials.snapshot().map { it.nsec } shouldBe listOf("nsec-staying")
        }
}
