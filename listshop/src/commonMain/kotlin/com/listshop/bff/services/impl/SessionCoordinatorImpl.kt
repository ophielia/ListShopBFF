package com.listshop.bff.services.impl

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.CurrentListCoordinator
import com.listshop.bff.PendingList
import com.listshop.bff.SessionScopeManager
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.AuthenticationException
import com.listshop.bff.exceptions.AuthorizationException
import com.listshop.bff.exceptions.LoginBadCredentialsException
import com.listshop.bff.exceptions.LoginException
import com.listshop.bff.exceptions.LoginServerException
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.exceptions.RequiresOnlineException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.exceptions.SessionInitializationException
import com.listshop.bff.exceptions.SessionLoadDataException
import com.listshop.bff.services.AuthenticationState
import com.listshop.bff.services.ConnectivityState
import com.listshop.bff.services.ListService
import com.listshop.bff.services.SessionCoordinator
import com.listshop.bff.services.SessionService
import com.listshop.bff.services.SyncService
import com.listshop.bff.services.TagService
import com.listshop.bff.services.UserService
import io.ktor.utils.io.CancellationException
import kotlinx.coroutines.*

internal class SessionCoordinatorImpl(
    private val sessionScopeManager: SessionScopeManager,
    private val appStateStore: ApplicationStateStore,
    private val userService: UserService,
    private val sessionService: SessionService,
    private val syncService: SyncService,
    private val tagService: TagService,
    private val tagTreeStore: TagTreeStore,
    private val listService: ListService,
    private val listStore: ShoppingListStore,
    private val analyticsHandle: AnalyticsHandle

) : SessionCoordinator {

    private val syncCoordinator = SynchronizationCoordinator(appStateStore, sessionService, listService)

    override suspend fun restoreSession(snapshot: CurrentListCoordinator.Snapshot, online: Boolean) {
        sessionScopeManager.execute {
            sessionService.setUserLastSeenToNow()
            publishAuthenticationState()

            restoreDataForUser(snapshot, online,
                {syncCoordinator.loadOnlineListOnStartup()},
                { listService.retrieveOrCreateLocalList()?.let { PendingList(it) } })
        }
    }

    private suspend fun publishAuthenticationState() {

        val userSession = sessionService.currentUserSession()
        val authenticationState = when (userSession.sessionState) {
            UserSessionState.User -> AuthenticationState.Authenticated
            UserSessionState.UserLoggedOut -> AuthenticationState.LoggedOut
            UserSessionState.Anon, UserSessionState.AnonNoList -> AuthenticationState.Anonymous
        }
        currentCoroutineContext().ensureActive()
        appStateStore.updateAuthenticationState(authenticationState)
    }

    override suspend fun signIn(userName: String, password: String) {
        // check online - login can only be done when online
        if (appStateStore.currentApplicationState.value.connectivity != ConnectivityState.Online) {
            throw RequiresOnlineException("Must be online to login")
        }
        // login on  server
        val token = try {
            userService.signIn(userName, password)
        } catch (e: AuthorizationException) {
            // 403 from server - bad credentials
            throw LoginBadCredentialsException("Remote server didn't accept credentials", e)
        } catch (e: ServerErrorException) {
            // server error - nothing with credentials, but something went wrong
            throw LoginServerException("Remote server unable to process", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw LoginException("Failed to login user", e)
        }

        // if successful, invalidate old session, and create a new session
        sessionScopeManager.reset()

        // write credentials to session
        sessionScopeManager.execute {
            try {
                sessionService.updateSessionOnLogin(token, userName)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw SessionInitializationException("Failed to update session on login",e)
            }
            appStateStore.updateAuthenticationState(AuthenticationState.Authenticated)
            // load data for user
            try {
                val snapshot = listStore.coordinator.committedSnapshot()
                restoreDataForUser(snapshot, true,
                    {syncCoordinator.loadOnlineListOnSignIn()},
                    { null })
                // refresh user properties
                userService.refreshUserProperties()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw SessionLoadDataException("Failed to restore user data", e)
            }
        }



    }

    private suspend fun restoreDataForUser(snapshot: CurrentListCoordinator.Snapshot,
                                           online: Boolean,
                                           loadList: suspend () -> PendingList? = { null},
                                           loadFallback: suspend () -> PendingList? = { null }
    ):Unit = coroutineScope {
        // Fetch in parallel with provisioning, but defer all local writes until setup succeeds.
        val remote = if (online && appStateStore.currentApplicationState.value.authentication == AuthenticationState.Authenticated) {
            async { loadList() }  //syncCoordinator.loadOnlineListOnLogin()
        } else null

        try {
            if (online) syncService.refreshLookupData()
        } catch (e: Exception) {
            analyticsHandle.debug("Error while refreshing lookup data")
        }
        if (!syncService.isProvisioned()) throw NonProvisionedException("Application is not yet provisioned.")

        val tree = async { tagService.buildTagTree() }
        val pending = if (remote != null) {
            remote.await()
        } else {
            loadFallback()
        }
        if (pending != null) listStore.coordinator.publish(snapshot, pending)

        val readyTree = tree.await()
        ensureActive()
        tagTreeStore.publish(readyTree)

    }

    override suspend fun signUp(userName: String, password: String) {}
    override suspend fun logout() {}
    override suspend fun deleteAccount() {}
}
