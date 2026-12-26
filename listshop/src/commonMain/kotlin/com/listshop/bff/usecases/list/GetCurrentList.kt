package com.listshop.bff.usecases.list

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator

class GetCurrentList internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val sessionService: SessionService,
    private val listService: ListService,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator {
    suspend fun process(): LegacyBFFResult<ShoppingList> {
        analyticsHandle.debug("Get Current List - begin use case")
        try {

            val session = sessionService.currentUserSession()
            val isOnline = connectionStatus == ConnectionStatus.Online

            val shoppingList: ShoppingList? = when (session.sessionState) {
                UserSessionState.User ->
                    // server list
                    if (isOnline) {
                        analyticsHandle.debug("getting list from server")
                        listService.retrieveCurrentList()
                    } else {
                        analyticsHandle.debug("getting local list")
                        listService.retrieveOrCreateLocalList()
                    }

                else ->
                    // login
                    listService.retrieveOrCreateLocalList()
            }

            analyticsHandle.debug("Get Current List - end use case")
            return LegacyBFFResult.Success(value = shoppingList ?: ShoppingList.empty())
        } catch (e: Exception) {
            analyticsHandle.error("Error in Get Current List call")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
    }

}
