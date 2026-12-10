package net.primal.data.account.repository.service

import net.primal.core.utils.coroutines.createDispatcherProvider
import net.primal.data.account.repository.builders.LocalSignerMethodResponseBuilder
import net.primal.data.account.repository.repository.InternalLocalSessionEventRepository
import net.primal.data.account.repository.repository.factory.provideAccountDatabase
import net.primal.data.account.repository.repository.internal.InternalSessionRepository
import net.primal.domain.account.repository.LocalAppRepository
import net.primal.domain.account.repository.PermissionsRepository
import net.primal.domain.nostr.cryptography.NostrEncryptionHandler
import net.primal.domain.nostr.cryptography.NostrEventSignatureHandler

object AndroidAccountServiceFactory {

    fun createLocalSignerService(
        localAppRepository: LocalAppRepository,
        permissionsRepository: PermissionsRepository,
        nostrEncryptionHandler: NostrEncryptionHandler,
        eventSignatureHandler: NostrEventSignatureHandler,
    ): LocalSignerService {
        val dispatchers = createDispatcherProvider()
        val accountDatabase = provideAccountDatabase()
        return LocalSignerServiceImpl(
            localAppRepository = localAppRepository,
            permissionsRepository = permissionsRepository,
            localSignerMethodResponseBuilder = LocalSignerMethodResponseBuilder(
                nostrEncryptionHandler = nostrEncryptionHandler,
                nostrEventSignatureHandler = eventSignatureHandler,
            ),
            internalSessionRepository = InternalSessionRepository(
                dispatchers = dispatchers,
                database = accountDatabase,
            ),
            internalSessionEventRepository = InternalLocalSessionEventRepository(
                dispatchers = dispatchers,
                accountDatabase = accountDatabase,
            ),
        )
    }
}
