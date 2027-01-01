package com.listshop.bff.services.impl

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.*
import com.listshop.bff.data.model.ShoppingList
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.*
import com.listshop.bff.services.*
import io.ktor.utils.io.*
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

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
            sessionCommit {
                sessionService.setUserLastSeenToNow()
                publishAuthenticationState()
            }

            restoreDataForKnownUser(
                snapshot, online,
                { syncCoordinator.loadOnlineListOnStartup() },
                { listService.retrieveOrCreateLocalList()?.let { PendingList(it) } })
        }
    }


    override suspend fun signIn(userName: String, password: String) {
        sessionScopeManager.replace(
            prepare = { authenticate(userName, password) },
            install = { token ->
                try {
                    sessionService.updateSessionOnLogin(token, userName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw SessionInitializationException("Failed to update session on login", e)
                }
                listStore.coordinator.invalidateRequests()
                appStateStore.updateAuthenticationState(AuthenticationState.Authenticated)
                appStateStore.updateSynchronizationState(SynchronizationState.Idle)
            }
        ) {
            // load data for user
            try {
                val snapshot = listStore.coordinator.committedSnapshot()
                restoreDataForKnownUser(
                    snapshot, true,
                    { syncCoordinator.loadOnlineListOnSignIn() },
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

    private suspend fun authenticate(userName: String, password: String): String {
        // check online - login can only be done when online
        if (appStateStore.currentApplicationState.value.connectivity != ConnectivityState.Online) {
            throw RequiresOnlineException("Must be online to login")
        }
        // login on  server
        return try {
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
    }

    private suspend fun createAuthentication(userName: String, password: String): String {
        // check online - signup can only be done when online
        if (appStateStore.currentApplicationState.value.connectivity != ConnectivityState.Online) {
            throw RequiresOnlineException("Must be online to login")
        }
        // login on  server
        return try {
            userService.signUp(userName, password)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw SignUpException("Failed to create user", e)
        }
    }

    override suspend fun signUp(userName: String, password: String) {
        sessionScopeManager.replace(
            prepare = { createAuthentication(userName, password) },
            install = { token ->
                try {
                    sessionService.updateSessionOnLogin(token, userName)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    throw SessionInitializationException("Failed to update session on login", e)
                }
                listStore.coordinator.invalidateRequests()
                appStateStore.updateAuthenticationState(AuthenticationState.Authenticated)
                appStateStore.updateSynchronizationState(SynchronizationState.Idle)
            }
        ) {
            // load data for user
            try {
                val snapshot = listStore.coordinator.committedSnapshot()
                restoreDataForKnownUser(
                    snapshot, true,
                    { syncCoordinator.loadOnlineListOnStartup() },
                    { listService.retrieveOrCreateLocalList()?.let { PendingList(it) } })
                // refresh user properties
                userService.refreshUserProperties()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw SessionLoadDataException("Failed to restore user data", e)
            }
        }
    }

    override suspend fun logout() {
        val isOnline = appStateStore.currentApplicationState.value.connectivity == ConnectivityState.Online

        sessionScopeManager.replace(
            prepare = {
                try {
                    if (isOnline) userService.logoutOnServer()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // we swallow other exceptions, since a server login isn't
                    // necessary for logging out a user on this device
                    analyticsHandle.debug("Failed to logout user on server with ${e}")
                }
            },
            install = {
                // logout on device
                try {
                    sessionService.updateSessionOnLogout()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    analyticsHandle.debug("Failed to invalidate session with ${e}")
                    throw SessionInvalidationException("Failed to update session on login", e)
                }
                publishAuthenticationState()
                appStateStore.updateSynchronizationState(SynchronizationState.Idle)
                appStateStore.updateAuthenticationState(AuthenticationState.LoggedOut)
                appStateStore.updateSynchronizationState(SynchronizationState.Idle)

                listService.clearCurrentList()
                tagService.clearCurrentTagTree()
            }
        ) { restoreDataForUnknownUser(isOnline) }
    }

    override suspend fun deleteUser() {
        if (appStateStore.currentApplicationState.value.connectivity != ConnectivityState.Online) {
            throw RequiresOnlineException("Must be online to delete account")
        }



        sessionScopeManager.replace(
            prepare = {
                try {
                    userService.deleteUser()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: LoggedOutException) {
                    throw e
                } catch (e: Exception) {
                    analyticsHandle.debug("Failed to delete user on server with ${e}")
                    throw UserDeletionException("Failed to delete user on server", e)
                }
            },
            install = {
                // logout on device
                try {
                    sessionService.updateSessionOnUserDeletion()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    analyticsHandle.debug("Failed to invalidate session with ${e}")
                    throw SessionInvalidationException("Failed to update session on login", e)
                }
                publishAuthenticationState()
                appStateStore.updateSynchronizationState(SynchronizationState.Idle)
                appStateStore.updateAuthenticationState(AuthenticationState.Anonymous)

                listService.clearCurrentList()
                tagService.clearCurrentTagTree()
            }
        ) { restoreDataForUnknownUser(true) }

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

    private suspend fun restoreDataForUnknownUser(
        online: Boolean,
    ): Unit = coroutineScope {

        // reprovision with new empty list and standard tags
        // refresh data if possible
        try {
            if (online) syncService.refreshLookupData()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            analyticsHandle.debug("Exception while refreshing lookup data ${e}")
        }
        val tree = async { tagService.buildTagTree() }
        val list = listService.retrieveOrCreateLocalList() ?: ShoppingList.empty()
        listStore.coordinator.publish(
            listStore.coordinator.committedSnapshot(),
            PendingList(list)
        )

        val readyTree = tree.await()
        sessionCommit { tagTreeStore.publish(readyTree) }
    }

    private suspend fun restoreDataForKnownUser(
        snapshot: CurrentListCoordinator.Snapshot,
        online: Boolean,
        loadList: suspend () -> PendingList? = { null },
        loadFallback: suspend () -> PendingList? = { null }
    ): Unit = coroutineScope {
        // Fetch in parallel with provisioning, but defer all local writes until setup succeeds.
        val remote =
            if (online && appStateStore.currentApplicationState.value.authentication == AuthenticationState.Authenticated) {
                async { loadList() }
            } else null

        try {
            if (online) syncService.refreshLookupData()
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            analyticsHandle.debug("Exception while refreshing lookup data ${e}")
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
        sessionCommit { tagTreeStore.publish(readyTree) }

    }

}
