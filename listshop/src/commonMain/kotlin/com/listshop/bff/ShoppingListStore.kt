package com.listshop.bff

import com.listshop.bff.data.model.ShoppingList
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal class ShoppingListStore {
    val coordinator = CurrentListCoordinator(this)
    private val currentList = MutableStateFlow<ShoppingList?>(null)
    val currentShoppingList = currentList.asStateFlow()

    fun publish(list: ShoppingList?) {
        currentList.value = list
    }
}
