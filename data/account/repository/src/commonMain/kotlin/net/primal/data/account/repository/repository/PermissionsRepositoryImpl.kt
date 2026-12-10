package net.primal.data.account.repository.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import net.primal.core.utils.Result
import net.primal.core.utils.asSuccess
import net.primal.core.utils.coroutines.DispatcherProvider
import net.primal.core.utils.runCatching
import net.primal.data.account.local.dao.apps.AppPermissionData
import net.primal.data.account.local.dao.apps.PermissionAction as PermissionActionPO
import net.primal.data.account.local.db.AccountDatabase
import net.primal.data.account.repository.mappers.asDomain
import net.primal.data.account.repository.mappers.asPO
import net.primal.data.account.repository.repository.internal.BundledPermissions
import net.primal.domain.account.model.AppPermissionAction
import net.primal.domain.account.model.AppPermissionGroup
import net.primal.domain.account.repository.PermissionsRepository
import net.primal.shared.data.local.db.withTransaction

class PermissionsRepositoryImpl(
    private val database: AccountDatabase,
    private val dispatchers: DispatcherProvider,
) : PermissionsRepository {

    override suspend fun upsertPermissionsAction(
        permissionId: String,
        appIdentifier: String,
        action: AppPermissionAction,
    ) = withContext(dispatchers.io()) {
        database.appPermissions().upsert(
            data = AppPermissionData(
                permissionId = permissionId,
                appIdentifier = appIdentifier,
                action = action.asPO(),
            ),
        )
    }

    override suspend fun updatePermissionsAction(
        permissionIds: List<String>,
        appIdentifier: String,
        action: AppPermissionAction,
    ): Result<Unit> =
        withContext(dispatchers.io()) {
            runCatching {
                database.appPermissions().upsertAll(
                    data = permissionIds.map {
                        AppPermissionData(
                            permissionId = it,
                            appIdentifier = appIdentifier,
                            action = action.asPO(),
                        )
                    },
                )
            }
        }

    override suspend fun updatePermissionsActionByAppIdentifier(
        appIdentifier: String,
        action: AppPermissionAction,
    ): Result<Unit> =
        withContext(dispatchers.io()) {
            runCatching {
                database.appPermissions().updateAllActionsByAppIdentifier(
                    appIdentifier = appIdentifier,
                    action = action.asPO(),
                )
            }
        }

    override fun observePermissions(appIdentifier: String): Flow<List<AppPermissionGroup>> =
        database.appPermissions().observePermissions(appIdentifier = appIdentifier)
            .map { permissions ->
                permissions.map { it.asDomain() }.map { permission ->
                    AppPermissionGroup(
                        groupId = permission.permissionId,
                        title = BundledPermissions.titles[permission.permissionId] ?: permission.permissionId,
                        action = permission.action,
                        permissionIds = listOf(permission.permissionId),
                    )
                }
            }

    override suspend fun getNamingMap(): Result<Map<String, String>> = BundledPermissions.titles.asSuccess()

    override suspend fun resetPermissionsToDefault(identifier: String): Result<Unit> =
        withContext(dispatchers.io()) {
            runCatching {
                database.withTransaction {
                    database.appPermissions().deletePermissions(identifier)
                    database.appPermissions().upsertAll(
                        data = BundledPermissions.mediumTrust.map { permissionId ->
                            AppPermissionData(
                                permissionId = permissionId,
                                appIdentifier = identifier,
                                action = PermissionActionPO.Approve,
                            )
                        },
                    )
                }
            }
        }

    override suspend fun deletePermissions(identifier: String) =
        withContext(dispatchers.io()) {
            database.appPermissions().deletePermissions(appIdentifier = identifier)
        }
}
