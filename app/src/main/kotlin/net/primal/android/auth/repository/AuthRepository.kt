package net.primal.android.auth.repository

import javax.inject.Inject
import javax.inject.Singleton
import net.primal.android.user.accounts.UserAccountsStore
import net.primal.android.user.accounts.active.ActiveAccountStore
import net.primal.android.user.credentials.CredentialsStore
import net.primal.android.user.repository.UserRepository
import net.primal.android.wallet.nwc.NwcRepository
import net.primal.domain.account.repository.ConnectionRepository
import net.primal.domain.account.repository.LocalAppRepository
import net.primal.domain.nostr.cryptography.utils.hexToNpubHrp

@Singleton
@Suppress("LongParameterList")
class AuthRepository @Inject constructor(
    private val credentialsStore: CredentialsStore,
    private val activeAccountStore: ActiveAccountStore,
    private val userRepository: UserRepository,
    private val accountsStore: UserAccountsStore,
    private val connectionRepository: ConnectionRepository,
    private val localAppRepository: LocalAppRepository,
    private val nwcRepository: NwcRepository,
) {
    suspend fun loginWithNsec(nostrKey: String): String {
        val userId = credentialsStore.saveNsec(nostrKey)
        activeAccountStore.setActiveUserId(userId)
        return userId
    }

    suspend fun loginWithExternalSignerNpub(npub: String): String {
        val userId = credentialsStore.saveExternalSignerNpub(npub = npub)
        activeAccountStore.setActiveUserId(userId)

        return userId
    }

    suspend fun loginWithNpub(npub: String): String {
        val userId = credentialsStore.saveNpub(npub = npub)
        activeAccountStore.setActiveUserId(userId)
        return userId
    }

    suspend fun loginWithRemoteSigner(
        userPubkeyHex: String,
        remoteSignerPubkey: String,
        relays: List<String>,
        secret: String?,
        clientPrivateKeyHex: String,
    ): String {
        val userId = credentialsStore.saveRemoteSignerConnection(
            userPubkeyHex = userPubkeyHex,
            remoteSignerPubkey = remoteSignerPubkey,
            relays = relays,
            secret = secret,
            clientPrivateKeyHex = clientPrivateKeyHex,
        )
        activeAccountStore.setActiveUserId(userId)
        return userId
    }

    suspend fun logout(pubkey: String) {
        if (pubkey == activeAccountStore.activeUserId()) {
            setNextActiveAccount()
        }

        connectionRepository.removeConnectionsByUserPubKey(userPubKey = pubkey)
        // Signing in again later must not hand other apps back what they were allowed before.
        localAppRepository.deleteAppsByUser(userPubKey = pubkey)
        nwcRepository.disconnect(userId = pubkey)
        userRepository.removeUserAccountById(pubkey = pubkey)
        credentialsStore.removeCredentialByNpub(npub = pubkey.hexToNpubHrp())
        userRepository.clearAllUserRelatedData(userId = pubkey)
    }

    private suspend fun setNextActiveAccount() {
        val nextActive = accountsStore.userAccounts.value
            .sortedByDescending { it.lastAccessedAt }
            .drop(1)
            .firstOrNull()

        if (nextActive == null) {
            activeAccountStore.clearActiveUserAccount()
        } else {
            activeAccountStore.setActiveUserId(pubkey = nextActive.pubkey)
        }
    }
}
