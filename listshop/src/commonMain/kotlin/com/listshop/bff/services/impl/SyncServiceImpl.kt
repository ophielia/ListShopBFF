package com.listshop.bff.services.impl

import com.listshop.analytics.*
import com.listshop.bff.sessionCommit
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.data.model.SemanticVersion
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.ApiRequiredClientVersion
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.remote.UserApi
import com.listshop.bff.services.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SyncServiceImpl internal constructor(
    private val sessionService: SessionService,
    private val applicationStateStore: ApplicationStateStore,
    private val userApi: UserApi,
    private val tagService: TagService,
    private val listService: ListService,
    private val layoutService: LayoutService,
    val appInfo: AppInfo,
    val listShopAnalytics: ListShopAnalytics,
    private val analyticsHandle: AnalyticsHandle
) : SyncService {


    override suspend fun checkClientApiCompatibility(): CompatibilityCheckResult = withContext(Dispatchers.Default) {
        val currentVersionString = appInfo.clientVersion ?: "0"

        // get the required version
        val requiredApi: ApiRequiredClientVersion = userApi.retrieveRequiredClientVersion()
        val requiredVersionString = requiredVersionForApp(requiredApi, appInfo.clientType)
        val required = SemanticVersion.create(requiredVersionString)
        val actual = SemanticVersion.create(currentVersionString)
        val compatible = SemanticVersion.isGreaterThanOrEquals(actual, required)
        if (!compatible) {
            val message = "Current version $currentVersionString, Required Version $requiredVersionString"
            analyticsHandle.error(message)
            return@withContext CompatibilityCheckResult.Incompatible
        }
        return@withContext CompatibilityCheckResult.Compatible

    }

    override suspend fun checkApiCompatibility(connectionStatus: ConnectionStatus): Boolean =
        withContext(Dispatchers.Default) {
            val currentVersionString = appInfo.clientVersion ?: "0"
            if (connectionStatus == ConnectionStatus.Online) {
                // get the required version
                val requiredApi: ApiRequiredClientVersion = userApi.retrieveRequiredClientVersion()
                val requiredVersionString = requiredVersionForApp(requiredApi, appInfo.clientType)
                val required = SemanticVersion.create(requiredVersionString)
                val actual = SemanticVersion.create(currentVersionString)
                return@withContext SemanticVersion.isGreaterThanOrEquals(actual, required)
            }
            true
        }

    override suspend fun getClientRequiredVersion(connectionStatus: ConnectionStatus): String =
        withContext(Dispatchers.Default) {
            val currentVersionString = appInfo.clientVersion ?: "0"
            if (connectionStatus == ConnectionStatus.Online) {
                // get the required version
                val requiredApi: ApiRequiredClientVersion = userApi.retrieveRequiredClientVersion()
                val requiredVersionString = requiredVersionForApp(requiredApi, appInfo.clientType)
                return@withContext requiredVersionString
            }
            "unknown"
        }

    private fun requiredVersionForApp(
        requiredApi: ApiRequiredClientVersion,
        clientType: ClientType
    ): String {
        return when (clientType) {
            ClientType.IOS -> requiredApi.iosMinVersion ?: "0"
            ClientType.Android -> requiredApi.androidMinVersion ?: "0"
        }
    }

    override suspend fun refreshLookupData() {
        val connectionStatus = applicationStateStore.currentApplicationState.value.connectivity
        if (connectionStatus != ConnectivityState.Online) {
            return
        }
        withContext(Dispatchers.Default) {
            listShopAnalytics.debug("SyncServiceImpl - Begin retrieve Mapping Information sync lookup data")

            // remote call to retrieve tag lookup data (array of ApiTagLookup objects)
            tagService.retrieveTagsAndSaveLocally()

            // remote call to retrieve layout data (array of ApiMappingLayouts objects)
            // process and save layouts
            layoutService.retrieveLayoutsAndSaveLocally()

            // set last local data synced
            sessionCommit { sessionService.setLookupDataLastSyncedToNow() }

        }
    }

    override suspend fun syncLookupData(connectionStatus: ConnectionStatus): TagTree =
        withContext(Dispatchers.Default) {
            listShopAnalytics.debug("SyncServiceImpl - Begin retrieve Mapping Information sync lookup data")
            // error if offline
            if (connectionStatus == ConnectionStatus.Online) {
                // only refreshes data if we're online

                // remote call to retrieve tag lookup data (array of ApiTagLookup objects)
                tagService.retrieveTagsAndSaveLocally()

                // remote call to retrieve layout data (array of ApiMappingLayouts objects)
                // process and save layouts
                layoutService.retrieveLayoutsAndSaveLocally()

                // set last local data synced
                sessionCommit { sessionService.setLookupDataLastSyncedToNow() }
            }

            // use tag service to build tag tree and return
            // as long as tags are present locally, tag tree can be built
            tagService.buildTagTree()
        }

    override suspend fun loadMergedShoppingList(connectionStatus: ConnectionStatus): ShoppingList? =
        withContext(Dispatchers.Default) {
            listService.mergeLocalWithServerList()

        }

    override suspend fun mergeLocalListWithServer() = withContext(Dispatchers.Default) {
        val hasLocalList = sessionService.currentListSession().localListUpdated != null
        if (hasLocalList) {
            listService.mergeLocalWithServerList()
        }
    }

    override suspend fun isProvisioned(): Boolean = withContext(Dispatchers.Default) {
        tagService.isProvisioned() && layoutService.isProvisioned()
    }
}
