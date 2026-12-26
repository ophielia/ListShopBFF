package com.listshop.bff.usecases.listmanagement

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
/*
// should load list for edit
 - retrieve from api
 - replace list locally in db
 - set id as current id
 - return list
*/
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator
import com.listshop.bff.usecases.validators.UserLoggedInValidator

class SelectListForEdit internal constructor(
    private val connectionStatus: ConnectionStatus,
    private val listId: String,
    private val listService: ListService,
    private val sessionService: SessionService,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator, UserLoggedInValidator {
    suspend fun process(): LegacyBFFResult<ShoppingList> {
        analyticsHandle.debug("Select List - begin use case")
        try {
            checkOnlineStatus(connectionStatus)
            checkUserLoggedIn(sessionService.currentUserSession())
            val shoppingList = listService.retrieveServerListById(listId)
            analyticsHandle.debug("Select List - end use case")
            // exception should be thrown if list wasn't found, or there was an issue saving it
            // so we're just going to swallow the null and return an empty list
            return LegacyBFFResult.Success(value = shoppingList ?: ShoppingList.empty())

        } catch (e: Exception) {
            analyticsHandle.error("Error in Select List for Edit call")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
    }

}

