package com.listshop.bff.services.impl

import com.listshop.analytics.ListShopAnalytics
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.sessionCommit
import com.listshop.bff.PendingList
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.remote.MergeItem
import com.listshop.bff.data.remote.PostListProperties
import com.listshop.bff.data.remote.PostShoppingList
import com.listshop.bff.data.remote.PutMergeRequest
import com.listshop.bff.exceptions.NotFoundException
import com.listshop.bff.remote.ShoppingListApi
import com.listshop.bff.repositories.ListRepository
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import io.ktor.utils.io.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ListServiceImpl(
    private val remoteApi: ShoppingListApi,
    private val listRepo: ListRepository,
    private val sessionService: SessionService,
    private val shoppingListStore: ShoppingListStore,
    private val listShopAnalytics: ListShopAnalytics
) : ListService {
    private val coordinator = shoppingListStore.coordinator

    override suspend fun selectCurrentList(listId: String): Boolean = coordinator.select(listId) {
        val list = withContext(Dispatchers.Default) { remoteApi.retrieveListById(listId) }
        pendingSave(list)
    }

    private fun pendingSave(list: ShoppingList) = PendingList(list) { saveLocally(list) }

    private suspend fun refresh(fetch: suspend () -> PendingList?): ShoppingList? {
        val snapshot = coordinator.snapshot() ?: return null
        val pending = fetch() ?: return null
        return if (coordinator.commit(snapshot, pending.persist)) pending.list else null
    }

    override suspend fun retrieveListOfLists(): List<ShoppingList> = withContext(Dispatchers.Default) {
        remoteApi.getAllShoppingLists()
    }

    override suspend fun refreshMostRecentList() {
        val snapshot = coordinator.snapshot() ?: return

        val list = withContext(Dispatchers.Default) {
            remoteApi.retrieveMostRecentList()
        }

        coordinator.publish(snapshot,pendingSave(list) )
    }

    override suspend fun retrieveCurrentList(): ShoppingList? = refresh { fetchCurrentList() }

    override suspend fun fetchCurrentList(): PendingList? = withContext(Dispatchers.Default) {
        val id = sessionService.currentListSession().serverListId
        if (!id.isNullOrBlank()) {
            try {
                val list = remoteApi.retrieveListById(id)
                return@withContext if (list.externalId == id) pendingSave(list) else null
            } catch (e: NotFoundException) {
                listShopAnalytics.error("Server list - ${e.message} is not found")
            }
        }
        pendingSave(remoteApi.retrieveMostRecentList())
    }

    override suspend fun retrieveServerListById(listId: String): ShoppingList? = refresh {
        val list = withContext(Dispatchers.Default) { remoteApi.retrieveListById(listId) }
        if (list.externalId == listId) pendingSave(list) else null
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
            val snapshot = coordinator.snapshot()
            val payload = PostListProperties(listId, listName, starterList)
            remoteApi.updateList(listId, payload)
            // if this is the current list, we should reload the current list to take changes into account
            if (listId.equals(sessionService.currentListSession().serverListId)) {
                val list = remoteApi.retrieveListById(listId)
                if (list.externalId == listId) coordinator.commit(snapshot) { saveLocally(list) }
            }
        }

    override suspend fun checkOffItemLocally(listId: String?, itemId: String?, tagId: String, checkedOff: Boolean) =
        withContext(Dispatchers.Default) {
            // validate local list id
            sessionCommit {
                validateLocalListId(listId)
                listRepo.checkOffItemLocally(itemId, tagId, checkedOff)
            }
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
        var local: ShoppingList? = null
        val snapshot = coordinator.committedSnapshot()
        coordinator.commit(snapshot) {
            local = listRepo.retrieveLocalList() ?: listRepo.createAndSaveLocalList()
        }
        local
    }

    override suspend fun mergeLocalWithServerList(): ShoppingList? = refresh { fetchMergedList() }

    override suspend fun fetchMergedList(): PendingList? = withContext(Dispatchers.Default) {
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

        if (mergedList.externalId != listId) return@withContext null
        PendingList(mergedList) {
            saveLocally(mergedList)
            sessionService.setLocalLastSynced()
            sessionService.setServerListLastSynced()
        }
    }

    override suspend fun clearLocalList() = withContext(Dispatchers.Default) {
        listRepo.deleteLocalList()
    }

    override suspend fun clearCurrentList() = withContext(Dispatchers.Default) {
        coordinator.clear { listRepo.deleteLocalList() }
    }

    private suspend fun saveLocally(list: ShoppingList) = withContext(Dispatchers.Default) {
        listRepo.saveListLocally(list)
        sessionService.setCurrentListId(list.externalId)
        sessionService.setLocalListUpdated()
    }
}
