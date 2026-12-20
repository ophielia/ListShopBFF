package com.listshop.bff

import com.listshop.bff.data.bff.BFFResult
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.ConnectionStatus
import com.listshop.bff.services.TagTree
import kotlinx.coroutines.flow.StateFlow

interface ListShopBFF {
    val application: Application
    val observables: Observables
}

interface Application {
    // The observation PoC keeps the existing initialization result.
    @Throws(Exception::class)
    suspend fun initialize(connectionStatus: ConnectionStatus): BFFResult<TagTree>
}

interface Observables {
    /** Null until the first list is published. An empty list is a valid value. */
    val currentShoppingList: StateFlow<ShoppingList?>
}
