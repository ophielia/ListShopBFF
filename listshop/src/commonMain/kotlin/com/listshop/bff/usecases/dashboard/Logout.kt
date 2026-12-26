package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.SessionScopeManager
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.TagTree
import com.listshop.bff.services.UserService

class Logout internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val userService: UserService,
    private val syncService: SyncService,
    private val sessionScopeManager: SessionScopeManager,
    private val shoppingListStore: ShoppingListStore,
    private val tagTreeStore: TagTreeStore,
    private val analyticsHandle: AnalyticsHandle
) {
    suspend fun process(): LegacyBFFResult<TagTree> {
        analyticsHandle.debug("Logout - begin use case")
        val isOffline = connectionStatus != ConnectionStatus.Online

        // logout User
        sessionScopeManager.execute { userService.logoutUser(isOffline) }

        // invalidate session
        sessionScopeManager.reset()
        shoppingListStore.publish(null)
        tagTreeStore.publish(null)
        // sync lookup data
        val tagTree = sessionScopeManager.execute {
            syncService.syncLookupData(connectionStatus)
        }
        analyticsHandle.debug("Logout - end use case")
        return LegacyBFFResult.Success(tagTree)
    }

}




