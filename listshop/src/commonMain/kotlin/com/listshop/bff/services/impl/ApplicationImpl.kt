package com.listshop.bff.services.impl

import com.listshop.analytics.AnalyticsHandle
import com.listshop.analytics.debug
import com.listshop.bff.ApplicationEventStore
import com.listshop.bff.ApplicationStateStore
import com.listshop.bff.CurrentListCoordinator
import com.listshop.bff.PendingList
import com.listshop.bff.SessionScopeManager
import com.listshop.bff.ShoppingListStore
import com.listshop.bff.TagTreeStore
import com.listshop.bff.data.bff.BFFEvent
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.exceptions.HttpClientException
import com.listshop.bff.exceptions.NonProvisionedException
import com.listshop.bff.exceptions.ServerErrorException
import com.listshop.bff.services.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.time.Duration.Companion.milliseconds

internal class ApplicationImpl(
    private val applicationStateStore: ApplicationStateStore,
    private val eventStore: ApplicationEventStore,
    private val tagTreeStore: TagTreeStore,
    private val listStore: ShoppingListStore,
    private val sdkScope: CoroutineScope,
    private val sessionService: SessionService,
    private val sessionScopeManager: SessionScopeManager,
    private val syncService: SyncService,
    private val tagService: TagService,
    private val listService: ListService,
    private val environment: EnvironmentImpl,
    private val analyticsHandle: AnalyticsHandle
) : Application {

    private val coordinator = SynchronizationCoordinator(applicationStateStore, sessionService, listService)

    override fun initialize() {
        if (!sdkScope.isActive || !applicationStateStore.tryStartInitialization()) return

        sdkScope.launch {
            val result = try {
                initializeApplication()
            } catch (e: CancellationException) {
                // A replaced session can cancel startup while the SDK remains active.
                ensureActive()
                InitializationState.NotInitialized
            } catch (e: NonProvisionedException) {
                InitializationState.Failed(InitializationFailure.ReferenceDataUnavailable)
            } catch (e: Exception) {
                InitializationState.Failed(InitializationFailure.UnexpectedError)
            }
            ensureActive()
            applicationStateStore.updateInitializationState(result)
        }
    }

    private suspend fun initializeApplication(): InitializationState {
        val snapshot = listStore.coordinator.committedSnapshot()
        val online = when (checkStartupCompatibility()) {
            CompatibilityCheckResult.Compatible -> true
            CompatibilityCheckResult.Unknown -> false
            CompatibilityCheckResult.Incompatible ->
                return InitializationState.Failed(InitializationFailure.UpgradeRequired)
        }

        return sessionScopeManager.execute {
            initializeSession()
            initializeData(snapshot, online)
            InitializationState.Ready
        }
    }

    private suspend fun checkStartupCompatibility(): CompatibilityCheckResult {
        val result = try {
            withTimeoutOrNull(5_000.milliseconds) {
                if (!environment.checkAtStartup()) return@withTimeoutOrNull CompatibilityCheckResult.Unknown
                syncService.checkClientApiCompatibility()
            }
        } catch (e: HttpClientException) {
            currentCoroutineContext().ensureActive()
            null
        } catch (e: ServerErrorException) {
            null
        }
        if (result == null) environment.reportUnreachable()
        return result.takeIf { state.value.connectivity == ConnectivityState.Online }
            ?: CompatibilityCheckResult.Unknown
    }

    private suspend fun initializeSession() {
        sessionService.setUserLastSeenToNow()
        val userSession = sessionService.currentUserSession()
        val authenticationState = when (userSession.sessionState) {
            UserSessionState.User -> AuthenticationState.Authenticated
            UserSessionState.UserLoggedOut -> AuthenticationState.LoggedOut
            UserSessionState.Anon, UserSessionState.AnonNoList -> AuthenticationState.Anonymous
        }
        currentCoroutineContext().ensureActive()
        applicationStateStore.updateAuthenticationState(authenticationState)
    }

    private suspend fun initializeData(snapshot: CurrentListCoordinator.Snapshot, online: Boolean) = coroutineScope {
        // Fetch in parallel with provisioning, but defer all local writes until setup succeeds.
            val remote = if (online && state.value.authentication == AuthenticationState.Authenticated) {
                async { coordinator.loadOnlineList() }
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
                listService.retrieveOrCreateLocalList()?.let { PendingList(it) }
            }
            if (pending != null) listStore.coordinator.publish(snapshot, pending)

            val readyTree = tree.await()
            ensureActive()
            tagTreeStore.publish(readyTree)
    }

    override val state: StateFlow<ApplicationState>
        get() = applicationStateStore.currentApplicationState
    override val events: SharedFlow<BFFEvent>
        get() = eventStore.events

}
