package com.listshop.bff.services.impl

import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.bff.LegacyBFFEvent
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.services.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

internal class ApplicationImpl(
    private val applicationStateStore: ApplicationStateStore,
    private val tagTreeStore: TagTreeStore,
    private val listStore: ShoppingListStore,
    private val observables: Observables,
    private val sessionService: SessionService,
    private val syncService: SyncService,
    private val tagService: TagService,
    private val listService: ListService
) : Application {

    override fun initialize() {
        val currentState = applicationStateStore.currentApplicationState.value
        when (currentState.initialization) {
            InitializationState.Initializing,
            InitializationState.Ready -> return  // Exits initialize()
            else -> Unit                         // Does nothing
        }

        applicationStateStore.updateInitializationState(InitializationState.Initializing)

        // determine authentication state
        val userSession = runBlocking {
            sessionService.setUserLastSeenToNow()
            return@runBlocking sessionService.currentUserSession()
        }

        val authenticationState = when (userSession.sessionState) {
            UserSessionState.User -> AuthenticationState.Authenticated
            UserSessionState.UserLoggedOut -> AuthenticationState.LoggedOut
            UserSessionState.Anon, UserSessionState.AnonNoList -> AuthenticationState.Anonymous
        }
        applicationStateStore.updateAuthenticationState(authenticationState)

        when (currentState.connectivity) {
            ConnectivityState.Online -> doOnlineInitialization()
            else -> doOfflineInitialization()
        }
    }


    private fun doOfflineInitialization() {
        runBlocking {
            // publish tag tree
            try {

                val tagTree = tagService.buildTagTree()
                tagTreeStore.publish(tagTree)

            } catch (e: NonProvisionedException) {
                failInitialization(InitializationFailure.ReferenceDataUnavailable)
            }
            // publish local list
            val shoppingList = listService.retrieveLocalList()
            listStore.publish(shoppingList)
        }
    }

    private fun doOnlineInitialization() {
        // determine compatibility
        if (!clientIsCompatible()) {
            return failInitialization(InitializationFailure.UpgradeRequired)
        }
        // refresh tag data
        CoroutineScope(Dispatchers.Default).launch {
            syncService.refreshLookupData()
            val tagTree = tagService.buildTagTree()
            tagTreeStore.publish(tagTree)
        }

        val currentState = applicationStateStore.currentApplicationState.value
        CoroutineScope(Dispatchers.Default).launch {
            val shoppingList = when (currentState.authentication) {
                AuthenticationState.Authenticated -> listService.retrieveServerList()
                else -> listService.retrieveLocalList()
            }
            if (shoppingList != null) {
                listStore.publish(shoppingList)
            }
        }


    }


    private fun failInitialization(reason: InitializationFailure) {
        applicationStateStore.updateInitializationState(InitializationState.Failed(reason = reason))
    }

    private fun clientIsCompatible(): Boolean {
        return runBlocking { syncService.checkClientApiCompatibility() }
    }

    override val state: StateFlow<ApplicationState>
        get() = applicationStateStore.currentApplicationState
    override val events: SharedFlow<LegacyBFFEvent>
        get() = TODO("Not yet implemented")

}
