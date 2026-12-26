package com.listshop.bff.usecases.system

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.PendingList
import com.listshop.bff.data.bff.BFFErrorSubtype
import com.listshop.bff.data.bff.BFFErrorType
import com.listshop.bff.data.bff.LegacyBFFError
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.TagTree
import kotlinx.coroutines.CancellationException

class SystemInitializeClient internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val sessionService: SessionService,
    private val syncService: SyncService,
    private val listService: ListService,
    private val shoppingListStore: ShoppingListStore,
    private val analyticsHandle: AnalyticsHandle
) {

    suspend fun process(): LegacyBFFResult<TagTree> {
        analyticsHandle.debug("SystemInitializeClient - begin use case")
        val compatible = syncService.checkApiCompatibility(connectionStatus)

        if (compatible) {
            return loadForSession()
        }
        // construct result with failure
        val requiredVersion = syncService.getClientRequiredVersion(connectionStatus)
        val message =
            "Current version " + sessionService.currentAppInfo().clientVersion + ", Required Version " + requiredVersion
        analyticsHandle.error(message)
        val bfferror = LegacyBFFError(BFFErrorType.API, BFFErrorSubtype.UPGRADE_REQUIRED, message)
        return LegacyBFFResult.Failure(bfferror)
    }

    private suspend fun loadForSession(): LegacyBFFResult<TagTree> {
        analyticsHandle.debug("SystemInitializeClient - load for session")
        // determine logged in state of user
        val session = sessionService.currentUserSession()
        val isOnline = connectionStatus == ConnectionStatus.Online

        // I see you, user, even if you're not logged in
        sessionService.setUserLastSeenToNow()

        // always sync local data if possible
        var tagTree: TagTree?
        try {
            tagTree = syncLookupData(connectionStatus)
        } catch (e: Exception) {
            return LegacyBFFResult.Failure(LegacyBFFError.rawErrorFromException(e))
        }

        if (session.sessionState == UserSessionState.User && isOnline) {
            try {
                syncService.loadMergedShoppingList(connectionStatus)
            } catch (e: Exception) {
                return LegacyBFFResult.Failure(LegacyBFFError.rawErrorFromException(e))
            }

            publishCurrentListIfAvailable()
        }

        return LegacyBFFResult.Success(tagTree)
    }

    private suspend fun publishCurrentListIfAvailable() {
        try {
            val snapshot = shoppingListStore.coordinator.snapshot() ?: return
            val list = listService.retrieveCurrentList() ?: return
            shoppingListStore.coordinator.publish(snapshot, PendingList(list))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            analyticsHandle.error("Failed to publish current list after initialization: ${e.message}")
        }
    }

    private suspend fun syncLookupData(connectionStatus: ConnectionStatus): TagTree {
        // sync lookup data
        val tagTree = syncService.syncLookupData(connectionStatus)
        return tagTree
    }
}
