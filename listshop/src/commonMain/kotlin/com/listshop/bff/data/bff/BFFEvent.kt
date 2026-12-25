package com.listshop.bff.data.bff

sealed interface BFFEvent {
    data object ShoppingListRefreshFailed : BFFEvent
}
