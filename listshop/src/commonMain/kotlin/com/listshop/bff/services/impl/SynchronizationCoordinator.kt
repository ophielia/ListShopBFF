package com.listshop.bff.services.impl

import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.PendingList
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.exceptions.HttpClientException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.SynchronizationState
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal class SynchronizationCoordinator(
    private val stateStore: ApplicationStateStore,
    private val sessionService: SessionService,
    private val listService: ListService
) {
    suspend fun loadOnlineList(): PendingList? {
        // Until pending edits are tracked, try a merge for every matching server-backed list.
        val selectedId = sessionService.currentListSession().serverListId
        val local = listService.retrieveLocalList()
        if (selectedId.isNullOrBlank() || local?.externalId != selectedId) {

            try {
                return listService.fetchCurrentList()
            } catch (e: HttpClientException) {
                currentCoroutineContext().ensureActive()
            } catch (e: ServerErrorException) {
                currentCoroutineContext().ensureActive()
            }

            val fallback = local
                ?: listService.retrieveOrCreateLocalList()
                ?: ShoppingList.empty()
            return PendingList(fallback)
        }

        stateStore.updateSynchronizationState(SynchronizationState.Synchronizing)
        try {
            // A failed request must not trigger a server read that replaces the local list.
            return withTimeoutOrNull(10_000) {
                listService.fetchMergedList()
            } ?: PendingList(local)
        } catch (e: HttpClientException) {
            currentCoroutineContext().ensureActive()
            return PendingList(local)
        } catch (e: ServerErrorException) {
            currentCoroutineContext().ensureActive()
            return PendingList(local)
        } finally {
            stateStore.updateSynchronizationState(SynchronizationState.Idle)
        }
    }
}
