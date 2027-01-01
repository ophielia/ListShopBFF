package com.listshop.bff.services.impl

import com.listshop.bff.sessionCommit
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.PendingList
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.model.ShoppingListCategory
import com.listshop.bff.exceptions.HttpClientException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.services.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.ExperimentalTime

internal class SynchronizationCoordinator(
    private val stateStore: ApplicationStateStore,
    private val sessionService: SessionService,
    private val listService: ListService
) {


    private suspend fun publishState(state: SynchronizationState) = sessionCommit {
        stateStore.updateSynchronizationState(state)
    }

    suspend fun loadOnlineListOnStartup(): PendingList? {
        // Until pending edits are tracked, try a merge for every matching server-backed list.
        val selectedId = sessionService.currentListSession().serverListId
        val local = listService.retrieveLocalList() ?: ShoppingList.empty()
        if ((selectedId.isNullOrBlank() || local?.externalId != selectedId)) {
            return retrieveCurrentListWithFallback(local)
        }

        publishState(SynchronizationState.Synchronizing)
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
            publishState(SynchronizationState.Idle)
        }
    }

    suspend fun loadOnlineListOnSignUp(): PendingList? {
        val local = listService.retrieveLocalList() ?: ShoppingList.empty()
        publishState(SynchronizationState.Synchronizing)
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
            publishState(SynchronizationState.Idle)
        }
    }


    @OptIn(ExperimentalTime::class)
    suspend fun loadOnlineListOnSignIn(): PendingList? {
        val local = listService.retrieveLocalList() ?: ShoppingList.empty()
        val changesInLocal = local.categories.any {it.items.isNotEmpty()}


        if (changesInLocal) {
            val resolutionRequest = ResolutionRequest(
                requestId = "requestId",
                reason = ResolutionReason.AnonymousListOnSignIn,
                listName = local.name ?: "",
                lastSynchronized = null,
                availableActions = listOf(ResolutionAction.SaveAsNewList, ResolutionAction.DiscardLocalChanges)
            )
            publishState(
                SynchronizationState.ResolutionRequired(resolutionRequest)
            )
            return null
        }
        return retrieveCurrentListWithFallback(local)
    }

    private suspend fun retrieveCurrentListWithFallback(localList: ShoppingList): PendingList? {
        try {
            return listService.fetchCurrentList()
        } catch (e: HttpClientException) {
            currentCoroutineContext().ensureActive()
        } catch (e: ServerErrorException) {
            currentCoroutineContext().ensureActive()
        }

        return PendingList(localList)
    }
}
