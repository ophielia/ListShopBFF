package com.listshop.bff.usecases.list

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.data.bff.BFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator

class SetCurrentList(
    private val listId: String,
    private val sessionService: SessionService,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator {
    suspend fun process(): BFFResult<Unit> {
        analyticsHandle.debug("Set Current List - begin use case")
        try {
            analyticsHandle.debug("Seting current list id to $listId")
            sessionService.setCurrentListId(listId)
            analyticsHandle.debug("Set Current List - end use case")
            return BFFResult.Success(value = Unit)
        } catch (e: Exception) {
            analyticsHandle.error("Error in Set Current List call")
            return BFFResult.Failure(rawErrorFromException(e))
        }
    }

}
