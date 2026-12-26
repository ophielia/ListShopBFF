package com.listshop.bff.services.impl

import com.listshop.analytics.ListShopAnalytics
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.MergeItem
import com.listshop.bff.data.remote.PostListProperties
import com.listshop.bff.data.remote.PostShoppingList
import com.listshop.bff.data.remote.PutMergeRequest
import com.listshop.bff.remote.ShoppingListApi
import com.listshop.bff.repositories.ListRepository
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import io.ktor.utils.io.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class ListServiceImpl internal constructor(
    private val remoteApi: ShoppingListApi,
    private val listRepo: ListRepository,
    private val sessionService: SessionService,
    private val shoppingListStore: ShoppingListStore,
    private val listShopAnalytics: ListShopAnalytics
) : ListService {
    override suspend fun retrieveListOfLists(): List<ShoppingList> = withContext(Dispatchers.Default) {
        remoteApi.getAllShoppingLists()
    }

    override suspend fun retrieveMostRecentList(): ShoppingList = withContext(Dispatchers.Default) {
        // retrieve api list as bff model
        val shoppingList: ShoppingList = remoteApi.retrieveMostRecentList()
        // save server list id in session
        sessionService.setCurrentListId(shoppingList.externalId)
        // deal with legends (later....)
        saveLocallyAndReturnList(shoppingList)
    }

    override suspend fun retrieveCurrentList(): ShoppingList? = withContext(Dispatchers.Default) {
        try {
            val serverList = doRetrieveCurrentList()
            if (serverList != null) {
                return@withContext serverList
            }
        } catch (e: CancellationException) {
            // swallowing this exception for now
            listShopAnalytics.error("CancellationException while retrieving server list - ${e.message}")
            throw e
        } catch (e: Exception) {
            // swallowing this exception for now
            listShopAnalytics.error("Error while retrieving server list - ${e.message}")
        }
        retrieveMostRecentList()
    }

    override suspend fun retrieveServerListById(listId: String): ShoppingList? = withContext(Dispatchers.Default) {
        doRetrieveServerListById(listId)
    }

    override suspend fun addServerList(): String = withContext(Dispatchers.Default) {

        // create payload (empty in this case)
        val payload = PostShoppingList(name = null)

        val newListId = remoteApi.createList(payload)
        newListId

    }

    override suspend fun deleteList(listIdToDelete: String) = withContext(Dispatchers.Default) {
        remoteApi.deleteList(listIdToDelete)
    }

    override suspend fun updateListProperties(listId: String, listName: String, starterList: Boolean?) =
        withContext(Dispatchers.Default) {
            val payload = PostListProperties(listId, listName, starterList)
            remoteApi.updateList(listId, payload)
            // if this is the current list, we should reload the current list to take changes into account
            if (listId.equals(sessionService.currentListSession().serverListId)) {
                doRetrieveCurrentList()
            }
        }

    override suspend fun checkOffItemLocally(listId: String?, itemId: String?, tagId: String, checkedOff: Boolean) =
        withContext(Dispatchers.Default) {
            // validate local list id
            validateLocalListId(listId)
            listRepo.checkOffItemLocally(itemId, tagId, checkedOff)
        }

    private suspend fun validateLocalListId(listId: String?) {
        // ensure that the listId matches the list saved in the database
        val localListId = listRepo.getLocalListId()
        val bothIdsNull = localListId == null && listId == null
        if (!bothIdsNull && localListId != listId) {
            throw IllegalArgumentException("List id does not match persisted list id in session")
        }
    }

    override suspend fun checkOffItemOnServer(listId: String, itemId: String, tagId: String, checkedOff: Boolean) =
        withContext(Dispatchers.Default) {
            remoteApi.crossOffListItem(listId, itemId, checkedOff)
        }

    override suspend fun retrieveLocalList(): ShoppingList? = withContext(Dispatchers.Default) {
        listRepo.retrieveLocalList()
    }

    override suspend fun retrieveOrCreateLocalList(): ShoppingList? = withContext(Dispatchers.Default) {
        val shoppingList = listRepo.retrieveLocalList()
        if (shoppingList == null) {
            return@withContext listRepo.createAndSaveLocalList()
        }
        shoppingList
    }

    override suspend fun mergeLocalWithServerList(): ShoppingList? = withContext(Dispatchers.Default) {
        // pull local list
        val shoppingList = listRepo.retrieveLocalList()
        val listId = shoppingList?.externalId ?: ""
        val lastChange = sessionService.currentListSession().localListUpdated

        if (shoppingList == null || listId.trim().length == 0) {
            return@withContext null
        }
        // convert into PutMergeRequest
        val mergeItemList =
            shoppingList.categories.flatMap { it.items }.map { MergeItem.create(modelItem = it, listId = listId) }
        val listMergeRequest = PutMergeRequest(
            listId = listId,
            lastChanged = lastChange,
            layoutId = shoppingList.layoutId?.toLong() ?: 0,
            mergeItems = mergeItemList
        )

        // make call to merge
        val mergedList = remoteApi.mergeLocalListWithServer(listMergeRequest)

        // update list info
        sessionService.setLocalLastSynced()
        sessionService.setServerListLastSynced()

        // save result locally and return
        saveLocallyAndReturnList(mergedList)
    }

    override suspend fun clearLocalList() = withContext(Dispatchers.Default) {
        // pull local list
        listRepo.deleteLocalList()
    }

    override suspend fun clearPublishedList() = withContext(Dispatchers.Default) {
        shoppingListStore.publish(null)
    }

    private suspend fun doRetrieveCurrentList(): ShoppingList? {
        val serverId = sessionService.currentListSession().serverListId ?: return null
        listShopAnalytics.debug("retrieving list $serverId")
        // retrieve api list
        val shoppingList: ShoppingList = remoteApi.retrieveListById(serverId)
        val currentListId = sessionService.currentListSession().serverListId
        if (shoppingList.externalId != currentListId)
            return null
        // save server list id in session
        sessionService.setCurrentListId(shoppingList.externalId)
        // deal with legends (later....)
        return saveLocallyAndReturnList(shoppingList)
    }

    private suspend fun doRetrieveServerListById(listId: String): ShoppingList? {
        // retrieve api list
        val shoppingList: ShoppingList = remoteApi.retrieveListById(listId)
        if (shoppingList.externalId != listId)
            return null
        // save server list id in session
        sessionService.setCurrentListId(shoppingList.externalId)
        // deal with legends (later....)
        return saveLocallyAndReturnList(shoppingList)
    }

    private suspend fun saveLocallyAndReturnList(shoppingList: ShoppingList): ShoppingList {
        // save as local list
        listRepo.saveListLocally(shoppingList)
        // update session info
        sessionService.setCurrentListId(shoppingList.externalId)
        sessionService.setLocalListUpdated()
        // return list
        return shoppingList
    }


}
