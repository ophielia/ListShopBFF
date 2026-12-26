package com.listshop.bff.services

import com.listshop.bff.PendingList
import com.listshop.bff.data.model.ShoppingList

internal interface ListService {
    // Startup defers persistence until provisioning and the selection check succeed.
    suspend fun fetchCurrentList(): PendingList?
    suspend fun fetchMergedList(): PendingList?

    suspend fun mergeLocalWithServerList(): ShoppingList?

    suspend fun retrieveOrCreateLocalList(): ShoppingList?
    suspend fun retrieveCurrentList(): ShoppingList?

    suspend fun retrieveMostRecentList(): ShoppingList
    suspend fun selectCurrentList(listId: String): Boolean
    suspend fun retrieveServerListById(listId: String): ShoppingList?
    suspend fun retrieveLocalList(): ShoppingList?


    suspend fun retrieveListOfLists(): List<ShoppingList>
    suspend fun clearLocalList()
    suspend fun clearPublishedList()
    suspend fun addServerList(): String
    suspend fun deleteList(listIdToDelete: String)
    suspend fun updateListProperties(listId: String, listName: String, starterList: Boolean?)
    suspend fun checkOffItemLocally(listId: String?, itemId: String?, tagId: String, checkedOff: Boolean)
    suspend fun checkOffItemOnServer(listId: String, validatedItemId: String, tagId: String, checkedOff: Boolean) {

    }


}
