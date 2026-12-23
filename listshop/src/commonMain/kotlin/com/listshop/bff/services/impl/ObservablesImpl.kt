package com.listshop.bff.services.impl

import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.services.Observables

internal class ObservablesImpl(
    shoppingListStore: ShoppingListStore,
    tagTreeStore: TagTreeStore
) : Observables {
    override val currentShoppingList = shoppingListStore.currentShoppingList
    override val tagTree = tagTreeStore.currentTagTree
}
