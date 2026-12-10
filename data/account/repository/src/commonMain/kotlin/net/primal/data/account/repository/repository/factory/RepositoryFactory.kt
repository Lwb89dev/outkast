package net.primal.data.account.repository.repository.factory

import net.primal.core.networking.primal.PrimalApiClient
import net.primal.core.utils.coroutines.createDispatcherProvider
import net.primal.data.account.local.db.AccountDatabase
import net.primal.data.account.remote.factory.AccountApiServiceFactory
import net.primal.data.account.repository.repository.BlossomRepositoryImpl
import net.primal.data.account.repository.repository.ConnectionRepositoryImpl
import net.primal.data.account.repository.repository.LocalAppRepositoryImpl
import net.primal.data.account.repository.repository.PermissionsRepositoryImpl
import net.primal.data.account.repository.repository.PushNotificationRepositoryImpl
import net.primal.data.account.repository.repository.SessionEventRepositoryImpl
import net.primal.data.account.repository.repository.SessionRepositoryImpl
import net.primal.data.account.repository.repository.SignerConnectionInitializer
import net.primal.data.account.repository.repository.internal.InternalRemoteSessionEventRepository
import net.primal.domain.account.blossom.BlossomRepository
import net.primal.domain.account.handler.Nip46EventsHandler
import net.primal.domain.account.pushnotifications.PushNotificationRepository
import net.primal.domain.account.repository.ConnectionRepository
import net.primal.domain.account.repository.LocalAppRepository
import net.primal.domain.account.repository.PermissionsRepository
import net.primal.domain.account.repository.SessionEventRepository
import net.primal.domain.account.repository.SessionRepository

abstract class RepositoryFactory {
    private val dispatcherProvider = createDispatcherProvider()

    abstract fun resolveAccountDatabase(): AccountDatabase

    fun createConnectionRepository(): ConnectionRepository =
        ConnectionRepositoryImpl(
            database = resolveAccountDatabase(),
            dispatchers = dispatcherProvider,
        )

    fun createLocalAppRepository(): LocalAppRepository =
        LocalAppRepositoryImpl(
            database = resolveAccountDatabase(),
            dispatchers = dispatcherProvider,
        )

    fun createSessionRepository(): SessionRepository =
        SessionRepositoryImpl(
            database = resolveAccountDatabase(),
            dispatchers = dispatcherProvider,
        )

    fun createSessionEventRepository(nip46EventsHandler: Nip46EventsHandler): SessionEventRepository =
        SessionEventRepositoryImpl(
            database = resolveAccountDatabase(),
            dispatchers = dispatcherProvider,
            nip46EventsHandler = nip46EventsHandler,
        )

    fun createSignerConnectionInitializer(
        connectionRepository: ConnectionRepository,
        sessionRepository: SessionRepository,
    ): SignerConnectionInitializer =
        SignerConnectionInitializer(
            connectionRepository = connectionRepository,
            sessionRepository = sessionRepository,
            internalSessionEventRepository = InternalRemoteSessionEventRepository(
                accountDatabase = resolveAccountDatabase(),
                dispatchers = dispatcherProvider,
            ),
        )

    fun createPermissionsRepository(): PermissionsRepository =
        PermissionsRepositoryImpl(
            database = resolveAccountDatabase(),
            dispatchers = dispatcherProvider,
        )

    fun createBlossomRepository(primalApiClient: PrimalApiClient): BlossomRepository =
        BlossomRepositoryImpl(
            dispatchers = dispatcherProvider,
            blossomsApi = AccountApiServiceFactory.createBlossomsApi(primalApiClient = primalApiClient),
        )

    fun createPushNotificationRepository(): PushNotificationRepository =
        PushNotificationRepositoryImpl()
}

internal expect fun provideAccountDatabase(): AccountDatabase
