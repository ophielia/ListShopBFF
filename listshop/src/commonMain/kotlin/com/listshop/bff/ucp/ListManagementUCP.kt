package com.listshop.bff.ucp

import com.listshop.bff.SessionScopeManager
import com.listshop.analytics.AnalyticsHandle
import com.listshop.bff.data.bff.LegacyBFFResult
import com.listshop.bff.data.model.ListShoppingList
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.usecases.listmanagement.*

class ListManagementUCP internal constructor(
    private val sessionScopeManager: SessionScopeManager,
    private val listService: ListService,
    private val sessionService: SessionService,
    private val analyticsHandle: AnalyticsHandle
) {

    @Throws(Exception::class)
    suspend fun addList(connectionStatus: ConnectionStatus): LegacyBFFResult<ListShoppingList> {
        val useCase = AddList(
            connectionStatus = connectionStatus,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }

    @Throws(Exception::class)
    suspend fun deleteList(connectionStatus: ConnectionStatus, listId: String): LegacyBFFResult<ListShoppingList> {
        val useCase = DeleteList(
            connectionStatus = connectionStatus,
            listIdToDelete = listId,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }


    @Throws(Exception::class)
    suspend fun selectListForEdit(connectionStatus: ConnectionStatus, listId: String): LegacyBFFResult<ShoppingList> {
        val useCase = SelectListForEdit(
            connectionStatus = connectionStatus,
            listId = listId,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }


    @Throws(Exception::class)
    suspend fun updateList(
        connectionStatus: ConnectionStatus,
        listId: String,
        listName: String,
        isStarterList: Boolean? = null
    ): LegacyBFFResult<ListShoppingList> {
        val useCase = UpdateList(
            connectionStatus = connectionStatus,
            listId = listId,
            listName = listName,
            isStarterList = isStarterList,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }

    @Throws(Exception::class)
    suspend fun getAllLists(connectionStatus: ConnectionStatus): LegacyBFFResult<ListShoppingList> {
        val useCase = GetAllLists(
            connectionStatus = connectionStatus,
            listService = listService,
            sessionService = sessionService,
            analyticsHandle = analyticsHandle
        )
        return sessionScopeManager.execute { useCase.process() }
    }
}


