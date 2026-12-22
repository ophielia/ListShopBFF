package com.listshop.bff.data.bff

sealed interface LegacyBFFEvent {
    data object ShoppingListRefreshFailed : LegacyBFFEvent
}
