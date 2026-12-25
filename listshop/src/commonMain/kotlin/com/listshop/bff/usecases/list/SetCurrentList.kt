package com.listshop.bff.usecases.list

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.analytics.error
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.data.bff.LegacyBFFError.Companion.rawErrorFromException
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.validators.ConnectionStatusValidator
import kotlinx.coroutines.CancellationException

class SetCurrentList internal constructor (
    private val listId: String,
    private val sessionService: SessionService,
    private val listService: ListService,
    private val shoppingListStore: ShoppingListStore,
    private val analyticsHandle: AnalyticsHandle
) : ConnectionStatusValidator {
    suspend fun process(): LegacyBFFResult<Unit> {
        analyticsHandle.debug("Set Current List - begin use case")
        try {
            analyticsHandle.debug("Seting current list id to $listId")
            sessionService.setCurrentListId(listId)

        } catch (e: Exception) {
            analyticsHandle.error("Error in Set Current List call")
            return LegacyBFFResult.Failure(rawErrorFromException(e))
        }
        analyticsHandle.debug("Set Current List - end use case")
        publishListForId(listId)
        return LegacyBFFResult.Success(value = Unit)
    }

    suspend private fun publishListForId(listId: String) {
        try {
            val retrievedList = listService.retrieveServerListById(listId)
            if (retrievedList?.externalId == listId) {
                shoppingListStore.publish(retrievedList)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            analyticsHandle.error("Failed to publish current list when id is set: ${e.message}")
        }
    }

}
