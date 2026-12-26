package com.listshop.bff.usecases.listmanagement

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ListShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator
import com.listshop.bff.usecases.validators.UserLoggedInValidator

class UpdateList internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val listId: String,
    private val listName: String,
    private val isStarterList: Boolean?,
    private val listService: ListService,
    private val sessionService: SessionService,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator, UserLoggedInValidator {
    suspend fun process(): LegacyBFFResult<ListShoppingList> {
        analyticsHandle.debug("Update List Properties - begin use case")
        try {
            checkOnlineStatus(connectionStatus)
            checkUserLoggedIn(sessionService.currentUserSession())
            listService.updateListProperties(listId, listName, isStarterList)
            val lists = listService.retrieveListOfLists()
            val listOfLists = ListShoppingList(lists)
            analyticsHandle.debug("Update List Properties - end use case")
            return LegacyBFFResult.Success(value = listOfLists)
        } catch (e: Exception) {
            analyticsHandle.error("Error in Update List Properties call")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
    }

}

