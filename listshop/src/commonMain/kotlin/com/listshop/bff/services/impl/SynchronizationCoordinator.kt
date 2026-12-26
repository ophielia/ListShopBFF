package com.listshop.bff.services.impl

import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.exceptions.HttpClientException
import com.listshop.bff.services.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal class SynchronizationCoordinator(
    private val stateStore: ApplicationStateStore,
    private val sessionService: SessionService,
    private val listService: ListService
) {
    suspend fun loadOnlineList(): ShoppingList? {
        if (stateStore.currentApplicationState.value.authentication != AuthenticationState.Authenticated) {
            return listService.retrieveOrCreateLocalList()
        }

        // Until pending edits are tracked, try a merge for every matching server-backed list.
        val selectedId = sessionService.currentListSession().serverListId
        val local = listService.retrieveLocalList()
        if (selectedId.isNullOrBlank() || local?.externalId != selectedId) {
            return listService.retrieveCurrentList()
        }

        stateStore.updateSynchronizationState(SynchronizationState.Synchronizing)
        try {
            // A failed request must not trigger a server read that replaces the local list.
            return withTimeoutOrNull(10_000) {
                listService.mergeLocalWithServerList()
            } ?: local
        } catch (e: HttpClientException) {
            currentCoroutineContext().ensureActive()
            return local
        } finally {
            stateStore.updateSynchronizationState(SynchronizationState.Idle)
        }
    }
}
