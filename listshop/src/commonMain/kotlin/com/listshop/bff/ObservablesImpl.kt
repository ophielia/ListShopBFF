package com.listshop.bff

internal class ObservablesImpl(
    shoppingListStore: ShoppingListStore
) : Observables {
    override val currentShoppingList = shoppingListStore.currentShoppingList
}
