package com.listshop.bff

import com.listshop.analytics.Analytics
import com.listshop.analytics.initDummyAnalytics
import com.listshop.bff.data.session.UserSession
import com.listshop.bff.data.state.UserSessionState
import com.listshop.bff.services.impl.SessionCoordinatorImpl
import com.listshop.bff.services.*
import com.listshop.bff.ucp.DashboardUCP
import dev.mokkery.mock
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class SessionScopeManagerTest {
    @Test
    fun cancellingWaiterPreservesAcceptedWorkUntilSessionReplacement() = runTest {
        val sessions = SessionScopeManager(backgroundScope)
        val started = CompletableDeferred<Unit>()
        var stopped = false
        val waiter = launch {
            sessions.execute {
                try {
                    started.complete(Unit)
                    awaitCancellation()
                } finally {
                    stopped = true
                }
            }
        }
        started.await()
        waiter.cancelAndJoin()
        assertFalse(stopped)

        sessions.reset()
        runCurrent()
        assertTrue(stopped)
        assertEquals("new", sessions.execute { "new" })
    }

    @Test
    fun closingOwnerCancelsReplacementSessionAndPreventsNewWork() = runTest {
        val owner = CoroutineScope(coroutineContext + SupervisorJob(backgroundScope.coroutineContext.job))
        val sessions = SessionScopeManager(owner)
        sessions.reset()
        val started = CompletableDeferred<Unit>()
        val pending = async {
            sessions.execute {
                started.complete(Unit)
                awaitCancellation()
            }
        }
        started.await()
        owner.cancel()
        owner.cancel()
        pending.join()
        assertTrue(pending.isCancelled)
        assertFailsWith<CancellationException> {
            sessions.execute { fail("Closed owner accepted session work") }
        }
    }

    @Test
    fun acceptedLogoutStillReplacesSessionWhenScreenStopsWaiting() = runTest {
        val sessions = SessionScopeManager(backgroundScope)
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var cleared = false
        val users = object : UserService by mock<UserService>() {
            override suspend fun logoutUser(isOffline: Boolean) {
                started.complete(Unit)
                release.await()
            }
        }
        val sessionService = object : SessionService by mock<SessionService>() {
            override suspend fun updateSessionOnLogout() {
                cleared = true
            }

            override suspend fun currentUserSession() = UserSession(
                null, null, null, null, UserSessionState.UserLoggedOut,
                appVersion = "", appBuild = "", baseUrl = ""
            )
        }
        val tags = object : TagService by mock<TagService>() {
            override suspend fun clearCurrentTagTree() = Unit
            override suspend fun buildTagTree() = TagTree()
        }
        val lists = object : ListService by mock<ListService>() {
            override suspend fun clearCurrentList() = Unit
            override suspend fun retrieveOrCreateLocalList() = null
        }
        var refreshed = false
        val sync = object : SyncService by mock<SyncService>() {
            override suspend fun refreshLookupData() {
                refreshed = true
            }
        }
        val analytics = initDummyAnalytics(object : Analytics {
            override fun sendEvent(eventName: String, eventArgs: Map<String, Any>) = Unit
        })
        val appState = ApplicationStateStore().apply {
            updateConnectivity(ConnectivityState.Online)
            updateAuthenticationState(AuthenticationState.Authenticated)
        }
        val treeStore = TagTreeStore()
        val coordinator = SessionCoordinatorImpl(
            sessions, appState, users, sessionService, sync, tags, treeStore,
            lists, ShoppingListStore(), analytics
        )
        val dashboard = DashboardUCP(
            users, tags, sync, treeStore, sessions, coordinator, backgroundScope, lists, analytics
        )
        val previous = backgroundScope.launch { sessions.execute { awaitCancellation() } }
        runCurrent()
        assertTrue(previous.isActive)
        val screen = launch { dashboard.logout() }
        started.await()
        screen.cancelAndJoin()
        release.complete(Unit)
        runCurrent()

        assertTrue(cleared)
        assertEquals(AuthenticationState.LoggedOut, appState.currentApplicationState.value.authentication)
        assertTrue(previous.isCancelled, "Logout cleared credentials but left the old session active")
        assertTrue(refreshed)
        assertTrue(sessions.execute { isActive })
    }
}
