package com.listshop.bff.usecases.dashboard

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.UserService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator

class DeleteUser internal constructor(
    private val userService: UserService,
    private val listService: ListService,
    private val connectionStatus: ConnectionStatus,
    private val syncService: SyncService,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator {
    suspend fun process(): LegacyBFFResult<Unit> {
        analyticsHandle.debug("DeleteUser - begin use case")
        try {
            checkOnlineStatus(connectionStatus)
            userService.deleteUser()
            listService.clearLocalList()
            syncService.syncLookupData(connectionStatus)
            analyticsHandle.debug("DeleteUser - end use case")
            return LegacyBFFResult.Success(Unit)
        } catch (e: Exception) {
            analyticsHandle.listShopAnalytics.error("Error in Delete User call")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
    }


}
