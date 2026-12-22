package com.listshop.bff.services.impl

import com.listshop.bff.Observables
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.services.Observables

internal class ObservablesImpl(
    shoppingListStore: ShoppingListStore
) : Observables {
    override val currentShoppingList = shoppingListStore.currentShoppingList
}
