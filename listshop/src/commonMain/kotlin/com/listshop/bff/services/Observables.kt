package com.listshop.bff.services

import com.listshop.bff.data.model.ShoppingList
import kotlinx.coroutines.flow.StateFlow

interface Observables {
    val tagTree: StateFlow<TagTree?>
    val currentShoppingList: StateFlow<ShoppingList?>
}
