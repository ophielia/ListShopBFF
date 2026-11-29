package com.listshop.bff.repositories

import com.listshop.bff.data.model.ShoppingList

interface ListRepository {
    suspend fun saveListLocally(shoppingList: ShoppingList)
    suspend fun retrieveLocalList(): ShoppingList?
    suspend fun createAndSaveLocalList(): ShoppingList?
    suspend fun deleteLocalList()
    suspend fun setIdInLocalList(listId: String)
    suspend fun retrieveOrCreateLocalList(): ShoppingList
    suspend fun checkOffItemLocally( itemId: String?, tagId: String, checkedOff: Boolean)
    suspend fun getLocalListId(): String?
}
